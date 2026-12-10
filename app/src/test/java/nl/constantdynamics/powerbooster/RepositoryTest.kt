package nl.constantdynamics.powerbooster

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import nl.constantdynamics.powerbooster.data.AppDb
import nl.constantdynamics.powerbooster.data.AppPrefs
import nl.constantdynamics.powerbooster.data.Repository
import nl.constantdynamics.powerbooster.data.Store
import nl.constantdynamics.powerbooster.planner.ExerciseLibrary
import nl.constantdynamics.powerbooster.planner.Planner
import nl.constantdynamics.powerbooster.planner.Settings
import nl.constantdynamics.powerbooster.planner.Status
import nl.constantdynamics.powerbooster.ui.common.Texts
import nl.constantdynamics.powerbooster.ui.common.hm
import nl.constantdynamics.powerbooster.ui.common.liters
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

val LIB: ExerciseLibrary by lazy { ExerciseLibrary.bundled() }

/** Tuesday 8 December 2026: a home-working day in the default week. */
fun at(h: Int, m: Int = 0, day: Int = 8): LocalDateTime = LocalDateTime.of(2026, 12, day, h, m)

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RepositoryTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: AppDb
    private lateinit var store: Store
    private lateinit var repo: Repository
    private var now = at(7, 30)

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ctx, AppDb::class.java).build()
        store = Store(ctx)
        runBlocking {
            store.saveSettings(Settings())
            store.updatePrefs { AppPrefs(onboardingDone = true) }
        }
        repo = Repository(store, db, LIB, clock = { now })
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun aDayIsPlannedOnceAndThenOnlyChanged() = runBlocking {
        val a = repo.ensureToday()
        val b = repo.ensureToday()
        assertEquals(a.moments, b.moments, "opening the app again must not make a new plan")
        assertEquals(at(0).toLocalDate(), a.date)
        // A fresh repository (app restarted) reads the stored plan, it does not generate again.
        val again = Repository(store, db, LIB, clock = { now }).ensureToday()
        assertEquals(a.moments.map { it.id to it.time }, again.moments.map { it.id to it.time })
    }

    @Test
    fun wednesdayBecomesAPapadagOnce() = runBlocking {
        // An install from before 1.2.0: Wednesday was a home-working day.
        store.saveSettings(Settings().let { it.copy(schedule = it.schedule + (3 to nl.constantdynamics.powerbooster.planner.DayType.HOME)) })
        repo.ensureToday()
        assertEquals(nl.constantdynamics.powerbooster.planner.DayType.PAPA, store.settingsNow().schedule[3])
        assertEquals(1, store.prefsNow().settingsVersion)
        // Changed back by the user afterwards: stays that way.
        store.saveSettings(store.settingsNow().let { it.copy(schedule = it.schedule + (3 to nl.constantdynamics.powerbooster.planner.DayType.HOME)) })
        Repository(store, db, LIB, clock = { now }).ensureToday()
        assertEquals(nl.constantdynamics.powerbooster.planner.DayType.HOME, store.settingsNow().schedule[3])
    }

    @Test
    fun wakeTimeChangedAfterwards() = runBlocking {
        repo.ensureToday()
        now = at(8, 20)
        repo.update { p, t -> Planner.markDone(p, "water-wake", at(8, 15)) }
        val before = repo.today.value!!.plan
        val coffee = before.moment("coffee-1")!!.at!!
        val changed = repo.changeWake(LocalTime.of(8, 0))
        assertEquals(at(8, 0), changed.anchors.wake)
        assertEquals(Status.DONE, changed.moment("water-wake")!!.status)
        assertEquals(coffee.plusHours(1), changed.moment("coffee-1")!!.at)
        // Undo brings the old day back.
        repo.undo()
        assertEquals(at(7, 0), repo.today.value!!.plan.anchors.wake)
        // The live preview gives the same as the real change.
        val preview = repo.wakeDraft(repo.today.value!!.plan, LocalTime.of(8, 0), now, store.settingsNow())
        assertEquals(changed.moments.map { it.id to it.at }, preview.moments.map { it.id to it.at })
    }

    @Test
    fun checkInAgainKeepsWhatWasDoneAndMoved() = runBlocking {
        repo.ensureToday()
        val inputs = repo.draftInputs()
        val first = repo.draft(repo.today.value!!.plan, nl.constantdynamics.powerbooster.planner.DayType.HOME, LocalTime.of(7, 0), null, now, inputs)
        repo.startDay(first.copy(lastBed = at(23, 15, day = 7)), nl.constantdynamics.powerbooster.planner.SleepQuality.GOOD)
        now = at(10, 30)
        repo.update { p, t -> Planner.markDone(p, "coffee-1", at(9, 0), now = t) }
        repo.update { p, t -> Planner.move(p, "tea-2", at(16, 0), t) }
        val plan = repo.today.value!!.plan
        assertEquals(465L, plan.sleepMinutes)
        val again = repo.draft(plan, plan.dayType, LocalTime.of(6, 30), plan.sleep, now, inputs)
        assertEquals(Status.DONE, again.moment("coffee-1")!!.status)
        assertEquals(at(16, 0), again.moment("tea-2")!!.at)
        assertEquals(plan.lastBed, again.lastBed)
        // What passed between 6:30 and now counts as missed or moved on, not as gone.
        assertTrue(again.moments.none { it.isOpen && it.time != null && it.time!! < at(10, 10) && !it.pinned })
        assertTrue(again.moment("water-wake")!!.let { it.status == Status.MISSED || it.status == Status.DONE }, "${again.moment("water-wake")}")
    }

    @Test
    fun oneTapIsTheTimeYouGotUpAndHowYouSlept() = runBlocking {
        now = at(6, 42)
        repo.ensureToday()
        val p = repo.quickCheckIn(4)
        assertTrue(p.checkedIn)
        assertEquals(at(6, 40), p.anchors.wake)
        assertEquals(4, p.sleepScore)
        assertEquals(nl.constantdynamics.powerbooster.planner.SleepQuality.GOOD, p.sleep)
        assertEquals(at(6, 45), p.moment("water-wake")!!.time, "the plan follows the time you got up")
        // Already started: a late tap changes nothing.
        now = at(7, 30)
        val late = repo.quickCheckIn(1)
        assertEquals(4, late.sleepScore)
        assertEquals(at(6, 40), late.anchors.wake)
    }

    @Test
    fun withoutAnAnswerTheDayStartsByItselfAtThePlannedTime() = runBlocking {
        now = at(9, 59)
        assertFalse(repo.ensureToday().checkedIn)
        now = at(10, 0)
        val p = repo.ensureToday()
        assertTrue(p.checkedIn)
        assertEquals(at(7, 0), p.anchors.wake)
        assertEquals(null, p.sleepScore)
        // Also when the app is first opened late in the day.
        now = at(14, 0, day = 9)
        assertTrue(repo.ensureToday().checkedIn)
    }

    @Test
    fun undoAndRedo() = runBlocking {
        repo.ensureToday()
        repo.update { p, t -> Planner.markDone(p, "water-wake", t) }
        assertEquals(Status.DONE, repo.today.value!!.plan.moment("water-wake")!!.status)
        assertTrue(repo.today.value!!.canUndo)
        repo.undo()
        assertEquals(Status.PLANNED, repo.today.value!!.plan.moment("water-wake")!!.status)
        assertTrue(repo.today.value!!.canRedo)
        repo.redo()
        assertEquals(Status.DONE, repo.today.value!!.plan.moment("water-wake")!!.status)
    }

    @Test
    fun aNewProposalKeepsWhatIsDone() = runBlocking {
        repo.ensureToday()
        repo.update { p, t -> Planner.markDone(p, "water-wake", t) }
        val p = repo.regenerate(wake = LocalTime.of(8, 0), checkIn = true)
        assertEquals(Status.DONE, p.moment("water-wake")!!.status)
        assertEquals(at(9, 30), p.moment("coffee-1")!!.time, "90 minutes after the confirmed wake time")
        assertTrue(p.checkedIn)
    }

    @Test
    fun backupRoundTrip() = runBlocking {
        repo.ensureToday()
        repo.update { p, t -> Planner.markDone(p, "water-wake", t) }
        repo.setFavorite(LIB.all.first().id, true)
        val json = repo.exportBackup()
        store.saveSettings(Settings(glassMl = 300))
        db.plans().deleteAll()
        repo.importBackup(json)
        assertEquals(250, store.settingsNow().glassMl)
        assertEquals(Status.DONE, repo.ensureToday().moment("water-wake")!!.status)
        assertTrue(LIB.all.first().id in repo.exercisePrefsNow().favorites)
    }

    @Test
    fun finishedDaysFeedTheLearning() = runBlocking {
        now = at(9, 0, day = 1)
        repo.ensureToday()
        repo.update { p, t -> Planner.markDone(p, "water-wake", t) }
        now = at(7, 30, day = 8)
        val today = repo.ensureToday()
        assertEquals(8, today.date.dayOfMonth)
        val log = repo.log()
        assertTrue(log.any { it.date.dayOfMonth == 1 && it.slot == "WATER_WAKE" && it.outcome == Status.DONE })
        assertEquals("2026-12-07", store.prefsNow().closedThrough)
    }

    @Test
    fun missedMomentsMoveOnWithTheClock() = runBlocking {
        val p = repo.ensureToday()
        val coffee = p.moment("coffee-1")!!.time!!
        now = coffee.plusMinutes(40)
        val later = repo.ensureToday()
        val c = later.moment("coffee-1")!!
        assertTrue(c.time!! >= now, "a missed coffee moves on rather than staying in the past")
        assertEquals(coffee, c.originalTime)
    }

    @Test
    fun timesAreNeverMadeFromText() {
        assertEquals("08:05", hm(at(8, 5)))
        assertEquals("00:30", hm(LocalTime.of(0, 30)))
        assertEquals("1,5", liters(1500))
        assertEquals("0,3", liters(250))
        val t = Texts(ctx.resources, LIB)
        val p = runBlocking { repo.ensureToday() }
        assertEquals("Koffie 1", t.title(p.moment("coffee-1")!!, p))
        assertFalse(t.why(p.moment("coffee-1")!!, p).contains("%"))
        assertNotNull(t.subtitle(p.moment("water-wake")!!))
    }
}
