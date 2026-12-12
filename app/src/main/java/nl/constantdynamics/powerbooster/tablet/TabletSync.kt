package nl.constantdynamics.powerbooster.tablet

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import nl.constantdynamics.powerbooster.AppClock
import nl.constantdynamics.powerbooster.data.Repository
import nl.constantdynamics.powerbooster.data.TabletLink
import nl.constantdynamics.powerbooster.planner.ExerciseLibrary
import nl.constantdynamics.powerbooster.ui.common.Texts
import nl.constantdynamics.powerbooster.ui.exercise.Films

enum class TabletResult { OK, NOT_LINKED, NOT_FOUND, UNKNOWN_ROOM, FAILED }

data class TabletStatus(val busy: Boolean = false, val result: TabletResult? = null, val at: Long = 0)

/**
 * Keeps Tep up to date: sends the day after every change (and now and then), and applies what was tapped on the
 * tablet. The phone always starts the conversation; Tep only answers. When Tep cannot be reached nothing happens:
 * the app works the same without it.
 */
class TabletSync(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repo: () -> Repository,
    private val library: () -> ExerciseLibrary,
    private val post: (String, String) -> TabletClient.Answer = { a, b -> TabletClient.post(a, b) },
    private val discover: suspend () -> List<String> = { Discovery(context).find() },
) {
    private val mutex = Mutex()
    private var pending: Job? = null
    @Volatile private var again = false
    private val _status = MutableStateFlow(TabletStatus())
    val status: StateFlow<TabletStatus> = _status

    /** Sync shortly; a burst of changes becomes one sync (plus one more if a change came in during it). */
    fun requestSoon() {
        if (pending?.isActive == true) {
            again = true
            return
        }
        pending = scope.launch {
            delay(800)
            do {
                again = false
                runCatching { sync() }
            } while (again)
        }
    }

    /** A new link: the QR code holds the key. Replaces an old link. */
    suspend fun newLink(): TabletLink {
        val master = PbLan.newMaster()
        val link = TabletLink(key = master, room = PbLan.keys(master).room)
        repo().updatePrefs { it.copy(tablet = link) }
        _status.value = TabletStatus()
        return link
    }

    suspend fun unlink() {
        repo().updatePrefs { it.copy(tablet = null) }
        _status.value = TabletStatus()
    }

    suspend fun setManualAddress(text: String?) {
        repo().updatePrefs { p -> p.copy(tablet = p.tablet?.copy(manualAddress = text?.trim()?.takeIf { it.isNotEmpty() })) }
    }

    suspend fun sync(allowDiscovery: Boolean = true): TabletResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            val r = repo()
            val link = r.prefsNow().tablet
            if (link == null) {
                _status.value = TabletStatus(result = TabletResult.NOT_LINKED)
                return@withContext TabletResult.NOT_LINKED
            }
            _status.update { it.copy(busy = true) }
            val result = try {
                exchange(r, link, allowDiscovery)
            } catch (e: Exception) {
                TabletResult.FAILED
            }
            _status.value = TabletStatus(result = result, at = if (result == TabletResult.OK) System.currentTimeMillis() else _status.value.at)
            result
        }
    }

    private suspend fun exchange(r: Repository, link: TabletLink, allowDiscovery: Boolean): TabletResult {
        val keys = PbLan.keys(link.key)
        val lib = library()
        val plan = r.ensureToday()
        val settings = r.settingsNow()
        val ex = r.exercisePrefsNow()
        val day = Snapshot.of(plan, Texts(context.resources, lib), lib, ex, AppClock.now(), settings.notifyLeadMin, r.weekPercent(plan), Films.ids(context))

        val tried = LinkedHashSet<String>()
        var unknownRoom = false
        suspend fun tryAll(addresses: Collection<String>): Boolean {
            for (address in addresses) {
                if (!tried.add(address)) continue
                when (val o = talk(r, keys, link, address, day)) {
                    Outcome.Unknown -> unknownRoom = true
                    Outcome.Unreachable -> {}
                    is Outcome.Ok -> {
                        apply(r, link, address, o.response)
                        return true
                    }
                }
            }
            return false
        }
        if (tryAll(listOfNotNull(link.lastAddress, TabletClient.normalize(link.manualAddress)))) return TabletResult.OK
        if (allowDiscovery && tryAll(discover())) return TabletResult.OK
        return if (unknownRoom) TabletResult.UNKNOWN_ROOM else TabletResult.NOT_FOUND
    }

    private sealed interface Outcome {
        data object Unreachable : Outcome
        data object Unknown : Outcome
        data class Ok(val response: SyncResponse) : Outcome
    }

    private suspend fun talk(r: Repository, keys: PbLan.Keys, link: TabletLink, address: String, day: TabletDay): Outcome {
        repeat(2) {
            val seq = nextSeq(r)
            val req = SyncRequest(sentAt = System.currentTimeMillis(), acked = currentApplied(r, link), day = day)
            val blob = PbLan.seal(keys, "req", seq, WireJson.encodeToString(SyncRequest.serializer(), req))
            val body = WireJson.encodeToString(Envelope.serializer(), Envelope(room = keys.room, seq = seq, blob = blob))
            val answer = runCatching { post(address, body) }.getOrNull() ?: return Outcome.Unreachable
            val env = runCatching { WireJson.decodeFromString(Envelope.serializer(), answer.body) }.getOrNull() ?: return Outcome.Unreachable
            when (env.error) {
                null -> {}
                "unknown-room" -> return Outcome.Unknown
                "replay" -> {
                    // Tep saw a higher number (for example after restoring this phone): continue above it once.
                    val last = env.last ?: return Outcome.Unreachable
                    r.updatePrefs { p -> p.copy(tablet = p.tablet?.let { t -> if (t.key == link.key) t.copy(seq = maxOf(t.seq, last)) else t }) }
                    return@repeat
                }
                else -> return Outcome.Unreachable
            }
            val plain = env.blob?.let { PbLan.open(keys, "res", seq, it) } ?: return Outcome.Unreachable
            val res = runCatching { WireJson.decodeFromString(SyncResponse.serializer(), plain) }.getOrNull() ?: return Outcome.Unreachable
            return Outcome.Ok(res)
        }
        return Outcome.Unreachable
    }

    private suspend fun nextSeq(r: Repository): Long {
        var seq = 0L
        r.updatePrefs { p ->
            val t = p.tablet ?: return@updatePrefs p
            seq = t.seq + 1
            p.copy(tablet = t.copy(seq = seq))
        }
        return seq
    }

    private suspend fun currentApplied(r: Repository, link: TabletLink) = r.prefsNow().tablet?.takeIf { it.key == link.key }?.applied.orEmpty()

    private suspend fun apply(r: Repository, link: TabletLink, address: String, res: SyncResponse) {
        val done = currentApplied(r, link).toSet()
        val fresh = res.actions.filter { it.id !in done }.sortedBy { it.at }
        if (fresh.isNotEmpty()) {
            val lib = library()
            val ex = r.exercisePrefsNow()
            val settings = r.settingsNow()
            r.update { plan, now -> fresh.fold(plan) { p, a -> TabletActions.apply(p, a, now, lib, ex) { pl, t -> r.wakeDraft(pl, t, now, settings) } } }
        }
        r.updatePrefs { p ->
            val t = p.tablet?.takeIf { it.key == link.key } ?: return@updatePrefs p
            p.copy(tablet = t.copy(lastSeen = System.currentTimeMillis(), lastAddress = address, applied = (t.applied + fresh.map { it.id }).distinct().takeLast(100)))
        }
    }
}
