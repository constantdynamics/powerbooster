package nl.constantdynamics.powerbooster.planner

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MorningTest {
    private val tomorrowWake = TUESDAY.plusDays(1).at(7)

    @Test
    fun theScaleMapsOntoWhatThePlannerKnows() {
        assertEquals(listOf(SleepQuality.BAD, SleepQuality.BAD, SleepQuality.OKAY, SleepQuality.GOOD, SleepQuality.GOOD),
            Morning.SCORES.map { Morning.quality(it) })
        // A guess from the hours of sleep agrees with the old three-step guess.
        for (minutes in listOf(240L, 330L, 390L, 450L, 540L)) {
            assertEquals(Planner.sleepFromMinutes(minutes), Morning.quality(Morning.scoreFromMinutes(minutes)), "$minutes")
        }
    }

    @Test
    fun theTapIsTheTimeYouGotUpRoundedToFiveMinutes() {
        val p = plan()
        assertEquals(t(6, 15), Morning.wakeAt(p, TUESDAY.at(6, 13)))
        assertEquals(t(6, 10), Morning.wakeAt(p, TUESDAY.at(6, 12)))
        assertEquals(t(7, 40), Morning.wakeAt(p, TUESDAY.at(7, 40)))
        // Not on the plan's day (a stale notification): the planned time.
        assertEquals(t(7), Morning.wakeAt(p, TUESDAY.plusDays(1).at(6, 30)))
    }

    @Test
    fun quietAnHourBeforeThenAPopUpThenTomorrow() {
        val p = plan()
        assertEquals(TUESDAY.at(6) to Morning.Stage.QUIET, Morning.next(p, tomorrowWake, TUESDAY.at(0, 30)))
        assertEquals(TUESDAY.at(7) to Morning.Stage.POPUP, Morning.next(p, tomorrowWake, TUESDAY.at(6)))
        assertEquals(TUESDAY.at(7) to Morning.Stage.POPUP, Morning.next(p, tomorrowWake, TUESDAY.at(6, 40)))
        assertEquals(tomorrowWake.minusHours(1) to Morning.Stage.QUIET, Morning.next(p, tomorrowWake, TUESDAY.at(7)))
        // Answered early: nothing more today.
        val answered = Planner.checkIn(p, SleepQuality.GOOD, 4)
        assertEquals(tomorrowWake.minusHours(1) to Morning.Stage.QUIET, Morning.next(answered, tomorrowWake, TUESDAY.at(5, 30)))
    }

    @Test
    fun withoutAnAnswerTheDayStartsByItselfAfterThreeHours() {
        val p = plan()
        assertTrue(Morning.asking(p, TUESDAY.at(9, 59)))
        assertEquals(p, Morning.autoStart(p, TUESDAY.at(9, 59)))
        val started = Morning.autoStart(p, TUESDAY.at(10))
        assertTrue(started.checkedIn)
        assertNull(started.sleep)
        assertNull(started.sleepScore)
        assertEquals(TUESDAY.at(7), started.anchors.wake, "the planned wake time")
        assertEquals(p.moments, started.moments)
        assertFalse(Morning.asking(started, TUESDAY.at(10)))
    }

    @Test
    fun aBadNightStillGivesTheDaylightWalk() {
        val p = plan(sleep = Morning.quality(2))
        assertTrue(p.moments.any { it.role == Role.WALK_MORNING || it.role == Role.WALK_DAYLIGHT }, "${p.moments.map { it.role }}")
    }
}
