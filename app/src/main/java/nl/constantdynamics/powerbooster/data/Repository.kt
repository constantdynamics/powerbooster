package nl.constantdynamics.powerbooster.data

import nl.constantdynamics.powerbooster.AppClock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import nl.constantdynamics.powerbooster.planner.DayPlan
import nl.constantdynamics.powerbooster.planner.DayResolver
import nl.constantdynamics.powerbooster.planner.DayType
import nl.constantdynamics.powerbooster.planner.ExerciseLibrary
import nl.constantdynamics.powerbooster.planner.ExercisePrefs
import nl.constantdynamics.powerbooster.planner.Learner
import nl.constantdynamics.powerbooster.planner.LogEntry
import nl.constantdynamics.powerbooster.planner.Morning
import nl.constantdynamics.powerbooster.planner.PlanRequest
import nl.constantdynamics.powerbooster.planner.Planner
import nl.constantdynamics.powerbooster.planner.Progress
import nl.constantdynamics.powerbooster.planner.Proposal
import nl.constantdynamics.powerbooster.planner.Role
import nl.constantdynamics.powerbooster.planner.Settings
import nl.constantdynamics.powerbooster.planner.SleepQuality
import nl.constantdynamics.powerbooster.planner.Status
import nl.constantdynamics.powerbooster.planner.WeekHistory
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** Today's plan plus whether undo and redo are possible. */
data class Today(val plan: DayPlan, val canUndo: Boolean, val canRedo: Boolean)

/** Everything in one file, for export and import. */
@Serializable
data class Backup(
    val format: Int = 1,
    val app: String = "powerbooster",
    val settings: Settings,
    val prefs: AppPrefs,
    val plans: List<DayPlan>,
    val log: List<LogEntry>,
    val exercisePrefs: ExercisePrefs,
)

/**
 * The single place where plans change. Every change goes through [update]: it is applied to the stored plan,
 * saved at once, put on the undo stack and passed on (reminders, widget, tablet). Screens never regenerate a plan
 * on their own; a day's plan is made once and from then on only changed.
 */
class Repository(
    private val store: Store,
    private val db: AppDb,
    val library: ExerciseLibrary,
    private val clock: () -> LocalDateTime = { AppClock.now() },
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    private val mutex = Mutex()
    private val _today = MutableStateFlow<Today?>(null)
    val today: StateFlow<Today?> = _today.asStateFlow()

    private val undo = ArrayDeque<DayPlan>()
    private val redo = ArrayDeque<DayPlan>()

    /** Called after every change of today's plan (reminders, widget, tablet). */
    var afterChange: suspend (DayPlan) -> Unit = {}

    val settings: Flow<Settings> get() = store.settings
    val prefs: Flow<AppPrefs> get() = store.prefs
    val exercisePrefs: Flow<ExercisePrefs> = db.prefs().observe().map { list ->
        ExercisePrefs(list.filter { it.favorite }.map { it.id }.toSet(), list.filter { it.excluded }.map { it.id }.toSet())
    }

    fun now(): LocalDateTime = clock()

    suspend fun settingsNow() = store.settingsNow()
    suspend fun prefsNow() = store.prefsNow()
    suspend fun updatePrefs(change: (AppPrefs) -> AppPrefs) = store.updatePrefs(change)

    suspend fun exercisePrefsNow(): ExercisePrefs = db.prefs().all().let { list ->
        ExercisePrefs(list.filter { it.favorite }.map { it.id }.toSet(), list.filter { it.excluded }.map { it.id }.toSet())
    }

    // ---- Today ----

    /**
     * Makes sure the plan of the current plan day exists and is up to date with the clock (missed moments move on).
     * Also closes earlier days for learning. Safe to call often.
     */
    suspend fun ensureToday(): DayPlan = mutex.withLock { ensureLocked() }

    @Volatile private var migrated = false

    private suspend fun ensureLocked(): DayPlan {
        if (!migrated) { store.migrate(); migrated = true }
        val now = clock()
        val settings = store.settingsNow()
        val date = DayResolver.planDateFor(now, settings)
        val current = _today.value?.plan
        if (current != null && current.date == date) {
            val moved = Morning.autoStart(Planner.rebalance(current, now), now)
            if (moved.moments != current.moments || moved.checkedIn != current.checkedIn) {
                save(moved)
                _today.value = Today(moved, undo.isNotEmpty(), redo.isNotEmpty())
                afterChange(moved)
                return moved
            }
            return current
        }
        // Another day: start fresh stacks, close the days before.
        undo.clear(); redo.clear()
        closeEarlierDays(date)
        val stored = db.plans().get(date.toString())?.let { decode(it.json) }
        val plan = if (stored != null) {
            Morning.autoStart(Planner.rebalance(stored, now), now).also { if (it != stored) save(it) }
        } else {
            Morning.autoStart(Planner.generate(request(date, settings, store.prefsNow(), now = now)), now).also { save(it) }
        }
        _today.value = Today(plan, false, false)
        afterChange(plan)
        return plan
    }

    /** Applies a change to today's plan. [undoable] changes can be undone with [undo]. */
    suspend fun update(undoable: Boolean = true, change: (DayPlan, LocalDateTime) -> DayPlan): DayPlan = mutex.withLock {
        val before = ensureLocked()
        val after = change(before, clock())
        if (after == before) return@withLock before
        if (undoable) {
            undo.addLast(before)
            while (undo.size > 50) undo.removeFirst()
            redo.clear()
        }
        save(after)
        _today.value = Today(after, undo.isNotEmpty(), redo.isNotEmpty())
        afterChange(after)
        after
    }

    suspend fun undo() = mutex.withLock {
        val current = _today.value?.plan ?: return@withLock
        val previous = undo.removeLastOrNull() ?: return@withLock
        redo.addLast(current)
        val restored = Planner.rebalance(previous.copy(revision = current.revision), clock())
        save(restored)
        _today.value = Today(restored, undo.isNotEmpty(), redo.isNotEmpty())
        afterChange(restored)
    }

    suspend fun redo() = mutex.withLock {
        val current = _today.value?.plan ?: return@withLock
        val next = redo.removeLastOrNull() ?: return@withLock
        undo.addLast(current)
        val restored = Planner.rebalance(next.copy(revision = current.revision), clock())
        save(restored)
        _today.value = Today(restored, undo.isNotEmpty(), redo.isNotEmpty())
        afterChange(restored)
    }

    /** What a fresh proposal needs besides the plan itself; read once, so previews stay pure and fast. */
    data class DraftInputs(val settings: Settings, val prefs: AppPrefs, val ex: ExercisePrefs, val history: WeekHistory)

    suspend fun draftInputs(): DraftInputs {
        val settings = store.settingsNow()
        val date = _today.value?.plan?.date ?: DayResolver.planDateFor(clock(), settings)
        return DraftInputs(settings, store.prefsNow(), exercisePrefsNow(), weekHistory(date))
    }

    /**
     * A fresh proposal for today with other starting points (check-in, or new settings), keeping what is already
     * done and the busy periods.
     */
    suspend fun regenerate(
        dayType: DayType? = null,
        wake: LocalTime? = null,
        sleep: SleepQuality? = null,
        checkIn: Boolean = false,
    ): DayPlan {
        val inputs = draftInputs()
        return update { old, now ->
            val fresh = draft(old, dayType ?: old.dayType, wake ?: old.anchors.wake.toLocalTime(), sleep ?: old.sleep, now, inputs)
            if (checkIn) Planner.checkIn(fresh, sleep ?: old.sleep) else fresh
        }
    }

    /**
     * Today started at [wake] instead of the planned time (afterwards, from the home screen, the plan or the tablet).
     * Done and pinned moments stay; the rest moves along.
     */
    suspend fun changeWake(wake: LocalTime): DayPlan {
        val settings = store.settingsNow()
        return update { old, now -> wakeDraft(old, wake, now, settings) }
    }

    /** [old] as if the day had started at [wake]. Pure, for previews while dragging. */
    fun wakeDraft(old: DayPlan, wake: LocalTime, now: LocalDateTime, settings: Settings): DayPlan {
        if (wake == old.anchors.wake.toLocalTime()) return old
        val anchors = DayResolver.anchors(settings, old.date, old.dayType, zone(), wake)
        return Planner.changeWake(old, anchors, now)
    }

    /** Saves a plan the user arranged during the check-in, as the start of the day. */
    suspend fun startDay(arranged: DayPlan, sleep: SleepQuality?, score: Int? = null): DayPlan = update { old, now ->
        if (arranged.date != old.date) old
        else Planner.checkIn(Planner.rebalance(arranged.copy(revision = old.revision), now), sleep, score)
    }

    /**
     * The morning question in one tap, from the notification or the card on Vandaag: how you slept, and the moment
     * of the tap (rounded to 5 minutes) as the time you got up. The kind of day follows the settings. Does nothing
     * when the day has already started.
     */
    suspend fun quickCheckIn(score: Int): DayPlan {
        val inputs = draftInputs()
        return update { old, now ->
            if (old.checkedIn) old
            else {
                val sleep = Morning.quality(score)
                Planner.checkIn(draft(old, old.dayType, Morning.wakeAt(old, now), sleep, now, inputs), sleep, score)
            }
        }
    }

    /** A proposal for [old]'s date with these starting points, with what is done carried over. Pure, for previews. */
    fun draft(old: DayPlan, dayType: DayType, wake: LocalTime, sleep: SleepQuality?, now: LocalDateTime, inputs: DraftInputs): DayPlan {
        // The first check-in plans from now on. A check-in done again later in the day plans the whole day, so what
        // has passed in the meantime counts as missed and can still be ticked off with its real time.
        val again = old.checkedIn
        val req = PlanRequest(
            date = old.date, settings = inputs.settings, zone = zone(), library = library, dayType = dayType,
            actualWake = wake, sleep = sleep, exercisePrefs = inputs.ex, history = inputs.history,
            offsets = Learner.offsetsFor(old.date, dayType, inputs.prefs.learned), now = if (again) null else now,
        )
        val fresh = Planner.generate(req)
        val done = old.moments.filter { it.status == Status.DONE }
        // What the user moved stays where they put it.
        val pinned = old.moments.filter { it.pinned && it.status == Status.PLANNED && it.role != Role.EXTRA }.associateBy { it.id }
        val doneIds = done.map { it.id }.toSet()
        return Planner.rebalance(
            fresh.copy(
                moments = fresh.moments.filter { it.id !in doneIds }.map { pinned[it.id] ?: it } + done,
                busy = old.busy, sleep = sleep, sleepScore = old.sleepScore, lastBed = old.lastBed, checkedIn = old.checkedIn,
                revision = old.revision,
            ),
            now,
        )
    }

    // ---- Settings ----

    suspend fun saveSettings(s: Settings) = store.saveSettings(s)

    // ---- Exercises ----

    suspend fun setFavorite(id: String, favorite: Boolean) {
        val current = db.prefs().all().firstOrNull { it.id == id }
        db.prefs().upsert(ExercisePrefEntity(id, favorite, if (favorite) false else current?.excluded ?: false))
    }

    suspend fun setExcluded(id: String, excluded: Boolean) {
        val current = db.prefs().all().firstOrNull { it.id == id }
        db.prefs().upsert(ExercisePrefEntity(id, if (excluded) false else current?.favorite ?: false, excluded))
    }

    // ---- History, learning ----

    /** Exercises and body parts used on the earlier days of the same ISO week. */
    suspend fun weekHistory(date: LocalDate): WeekHistory {
        val monday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        if (monday == date) return WeekHistory()
        val plans = db.plans().between(monday.toString(), date.minusDays(1).toString()).mapNotNull { decode(it.json) }
        val used = plans.flatMap { p -> p.moments.mapNotNull { it.exerciseId } }.toSet()
        val cats = plans.associate { p -> p.date to p.moments.mapNotNull { library[it.exerciseId]?.category } }
        return WeekHistory(used, cats)
    }

    /** Share of moments done this week so far, 0–100; null on the first day without anything done. */
    suspend fun weekPercent(today: DayPlan): Int? {
        val monday = today.date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val plans = db.plans().between(monday.toString(), today.date.minusDays(1).toString()).mapNotNull { decode(it.json) } + today
        val progress = plans.map { Progress.of(it) }
        val total = progress.sumOf { it.momentsTotal }
        if (total == 0) return null
        return (progress.sumOf { it.momentsDone } * 100 / total)
    }

    private suspend fun closeEarlierDays(today: LocalDate) {
        val prefs = store.prefsNow()
        val from = prefs.closedThrough?.let { LocalDate.parse(it).plusDays(1) } ?: today.minusDays(14)
        if (from < today) {
            val plans = db.plans().between(from.toString(), today.minusDays(1).toString()).mapNotNull { decode(it.json) }
            // Only days on which the app was used count; a day without anything checked tells nothing.
            val entries = plans.filter { p -> p.moments.any { it.status == Status.DONE && it.role != Role.EXTRA } }
                .flatMap { Learner.entries(it) }
            if (entries.isNotEmpty()) {
                db.log().upsertAll(entries.map { LogEntity(it.date.toString(), it.slot, AppJson.encodeToString(LogEntry.serializer(), it)) })
            }
        }
        val log = db.log().since(today.minusWeeks(8).toString()).mapNotNull { runCatching { AppJson.decodeFromString(LogEntry.serializer(), it.json) }.getOrNull() }
        val proposals = Learner.proposals(log, today, prefs.learned, prefs.declined)
        store.updatePrefs { p ->
            p.copy(closedThrough = today.minusDays(1).toString(), openProposals = proposals.filter { n -> p.learned[n.key] != n.shiftMin })
        }
        db.plans().deleteBefore(today.minusDays(400).toString())
    }

    suspend fun log(): List<LogEntry> =
        db.log().since(clock().toLocalDate().minusWeeks(8).toString()).mapNotNull { runCatching { AppJson.decodeFromString(LogEntry.serializer(), it.json) }.getOrNull() }

    suspend fun answerProposal(p: Proposal, accept: Boolean) {
        store.updatePrefs { prefs ->
            prefs.copy(
                learned = if (accept) prefs.learned + (p.key to p.shiftMin) else prefs.learned,
                declined = if (accept) prefs.declined else prefs.declined + p.key,
                openProposals = prefs.openProposals.filterNot { it.key == p.key },
            )
        }
    }

    suspend fun resetLearned(key: String) {
        store.updatePrefs { it.copy(learned = it.learned - key, declined = it.declined + key) }
    }

    // ---- Backup ----

    suspend fun exportBackup(): String {
        val backup = Backup(
            settings = store.settingsNow(),
            prefs = store.prefsNow().copy(tablet = null),
            plans = db.plans().all().mapNotNull { decode(it.json) },
            log = db.log().all().mapNotNull { runCatching { AppJson.decodeFromString(LogEntry.serializer(), it.json) }.getOrNull() },
            exercisePrefs = exercisePrefsNow(),
        )
        return AppJson.encodeToString(Backup.serializer(), backup)
    }

    /** Replaces everything with the backup. Throws when the file is not a Power Booster backup. */
    suspend fun importBackup(text: String) = mutex.withLock {
        val b = AppJson.decodeFromString(Backup.serializer(), text)
        require(b.app == "powerbooster") { "geen Power Booster back-up" }
        store.saveSettings(b.settings)
        val keepTablet = store.prefsNow().tablet
        store.updatePrefs { b.prefs.copy(tablet = keepTablet, onboardingDone = true) }
        db.plans().deleteAll()
        db.plans().upsertAll(b.plans.map { DayPlanEntity(it.date.toString(), encode(it), System.currentTimeMillis()) })
        db.log().deleteAll()
        db.log().upsertAll(b.log.map { LogEntity(it.date.toString(), it.slot, AppJson.encodeToString(LogEntry.serializer(), it)) })
        db.prefs().deleteAll()
        val ids = b.exercisePrefs.favorites + b.exercisePrefs.excluded
        db.prefs().upsertAll(ids.map { ExercisePrefEntity(it, it in b.exercisePrefs.favorites, it in b.exercisePrefs.excluded) })
        undo.clear(); redo.clear()
        _today.value = null
        ensureLocked()
    }

    // ---- Storage ----

    private suspend fun save(plan: DayPlan) {
        db.plans().upsert(DayPlanEntity(plan.date.toString(), encode(plan), System.currentTimeMillis()))
    }

    private fun encode(plan: DayPlan) = AppJson.encodeToString(DayPlan.serializer(), plan)
    private fun decode(json: String): DayPlan? = runCatching { AppJson.decodeFromString(DayPlan.serializer(), json) }.getOrNull()

    private suspend fun request(date: LocalDate, settings: Settings, prefs: AppPrefs, now: LocalDateTime?): PlanRequest {
        val type = settings.dayTypeOn(date)
        return PlanRequest(
            date = date, settings = settings, zone = zone(), library = library, dayType = type,
            exercisePrefs = exercisePrefsNow(), history = weekHistory(date),
            offsets = Learner.offsetsFor(date, type, prefs.learned),
            now = now?.takeIf { it.toLocalDate() == date || it.toLocalDate().isAfter(date) },
        )
    }
}
