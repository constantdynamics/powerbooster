package nl.constantdynamics.powerbooster.tablet

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import nl.constantdynamics.powerbooster.AppClock
import nl.constantdynamics.powerbooster.LIB
import nl.constantdynamics.powerbooster.at
import nl.constantdynamics.powerbooster.data.AppDb
import nl.constantdynamics.powerbooster.data.AppPrefs
import nl.constantdynamics.powerbooster.data.Repository
import nl.constantdynamics.powerbooster.data.Store
import nl.constantdynamics.powerbooster.planner.Settings
import nl.constantdynamics.powerbooster.planner.Status
import nl.constantdynamics.powerbooster.ui.exercise.Films
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A stand-in for Tep: answers like `PbHost` in the Tep app does. */
private class FakeTep(var master: String?) {
    var lastSeq = 0L
    var day: TabletDay? = null
    val outbox = LinkedHashMap<String, TabletAction>()
    var calls = 0

    fun answer(body: String): TabletClient.Answer {
        calls++
        val env = WireJson.decodeFromString(Envelope.serializer(), body)
        val m = master
        val keys = m?.let { PbLan.keys(it) }
        if (keys == null || env.room != keys.room) return reply(404, Envelope(error = "unknown-room"))
        if (env.seq <= lastSeq) return reply(409, Envelope(error = "replay", last = lastSeq))
        val plain = PbLan.open(keys, "req", env.seq, env.blob!!) ?: return reply(400, Envelope(error = "bad"))
        lastSeq = env.seq
        val req = WireJson.decodeFromString(SyncRequest.serializer(), plain)
        req.day?.let { day = it }
        req.acked.forEach { outbox.remove(it) }
        val res = SyncResponse(outbox.values.toList(), "1.4.0")
        return reply(200, Envelope(blob = PbLan.seal(keys, "res", env.seq, WireJson.encodeToString(SyncResponse.serializer(), res))))
    }

    private fun reply(code: Int, e: Envelope) = TabletClient.Answer(code, WireJson.encodeToString(Envelope.serializer(), e))
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TabletSyncTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: AppDb
    private lateinit var repo: Repository
    private var now: LocalDateTime = at(8, 0)
    private val tep = FakeTep(null)
    private var reachable = true
    private lateinit var sync: TabletSync

    @Before
    fun setUp() {
        AppClock.source = { now }
        db = Room.inMemoryDatabaseBuilder(ctx, AppDb::class.java).build()
        val store = Store(ctx)
        runBlocking {
            store.saveSettings(Settings())
            store.updatePrefs { AppPrefs(onboardingDone = true) }
        }
        repo = Repository(store, db, LIB, clock = { now })
        sync = TabletSync(
            ctx, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), { repo }, { LIB },
            post = { address, body ->
                if (!reachable || address != "192.168.1.20:47474") throw java.net.ConnectException("weg")
                tep.answer(body)
            },
            discover = { if (reachable) listOf("192.168.1.20:47474") else emptyList() },
        )
    }

    @After
    fun tearDown() {
        db.close()
        AppClock.source = { LocalDateTime.now() }
    }

    @Test
    fun pairingThenTheDayGoesToTheTabletAndTapsComeBack() = runBlocking {
        assertEquals(TabletResult.NOT_LINKED, sync.sync())
        val link = sync.newLink()
        // The QR code is not scanned yet: Tep does not know the room.
        assertEquals(TabletResult.UNKNOWN_ROOM, sync.sync())
        tep.master = link.key
        assertEquals(TabletResult.OK, sync.sync())
        val day = assertNotNull(tep.day)
        assertEquals("2026-12-08", day.date)
        val coffee = day.moments.first { it.id == "coffee-1" }
        assertEquals("open", coffee.status)
        assertTrue(coffee.title.isNotBlank() && coffee.why.isNotBlank())
        assertTrue(day.moments.first { it.status == "open" }.choices.isNotEmpty() || day.moments.none { it.kind == "movement" })
        assertEquals("192.168.1.20:47474", repo.prefsNow().tablet!!.lastAddress)
        // An open movement moment whose exercise has a film tells Tep where to fetch it; the rest have none.
        val films = Films.ids(ctx)
        val plan0 = repo.ensureToday()
        day.moments.forEach { m ->
            val ex = plan0.moment(m.id)?.exerciseId
            val expected = ex?.takeIf { m.kind == "movement" && m.status == "open" && it in films }?.let { Films.tepUrl(it) }
            assertEquals(expected, m.film, m.id)
        }

        // Ticked off on the tablet: the phone applies it once, and tells Tep it did.
        tep.outbox["t1"] = TabletAction("t1", "done", "coffee-1", "2026-12-08", at = 1)
        tep.outbox["t2"] = TabletAction("t2", "later", "water-wake", "2026-12-08", minutes = 15, at = 2)
        val before = repo.ensureToday().moment("water-wake")!!.time!!
        now = at(8, 5)
        assertEquals(TabletResult.OK, sync.sync())
        val plan = repo.ensureToday()
        assertEquals(Status.DONE, plan.moment("coffee-1")!!.status)
        assertTrue(plan.moment("water-wake")!!.time!! > before)
        assertEquals(listOf("t1", "t2"), repo.prefsNow().tablet!!.applied)
        // Next time Tep forgets them, and applying again changes nothing.
        assertEquals(TabletResult.OK, sync.sync())
        assertTrue(tep.outbox.isEmpty())
        assertEquals("done", tep.day!!.moments.first { it.id == "coffee-1" }.status)
    }

    @Test
    fun theWakeUpTimeCanBeChangedOnTheTablet() = runBlocking {
        val link = sync.newLink()
        tep.master = link.key
        sync.sync()
        val coffee = repo.ensureToday().moment("coffee-1")!!.at!!
        now = at(8, 40)
        tep.outbox["w1"] = TabletAction("w1", "wake", "wake", "2026-12-08", time = "08:00", at = 1)
        // A time in the future is ignored.
        tep.outbox["w2"] = TabletAction("w2", "wake", "wake", "2026-12-08", time = "09:30", at = 2)
        assertEquals(TabletResult.OK, sync.sync())
        val plan = repo.ensureToday()
        assertEquals(at(8, 0), plan.anchors.wake)
        assertEquals(coffee.plusHours(1), plan.moment("coffee-1")!!.at)
        // The next exchange shows the new wake-up time on the tablet.
        sync.sync()
        assertEquals("2026-12-08T08:00", tep.day!!.wake)
    }

    @Test
    fun staleTapsAndAnotherDayChangeNothing() = runBlocking {
        val link = sync.newLink()
        tep.master = link.key
        sync.sync()
        val plan = repo.ensureToday()
        tep.outbox["old"] = TabletAction("old", "done", "coffee-1", "2026-12-07")
        tep.outbox["gone"] = TabletAction("gone", "done", "no-such-moment", "2026-12-08")
        sync.sync()
        assertEquals(plan.moments, repo.ensureToday().moments)
    }

    @Test
    fun replayedNumbersAreSkippedAndAnUnreachableTabletIsHarmless() = runBlocking {
        val link = sync.newLink()
        tep.master = link.key
        tep.lastSeq = 40 // For example after restoring the phone.
        assertEquals(TabletResult.OK, sync.sync())
        assertTrue(repo.prefsNow().tablet!!.seq > 40)
        reachable = false
        assertEquals(TabletResult.NOT_FOUND, sync.sync())
        assertEquals(Status.PLANNED, repo.ensureToday().moment("coffee-1")!!.status)
        reachable = true
        sync.unlink()
        assertEquals(TabletResult.NOT_LINKED, sync.sync())
    }
}
