package nl.constantdynamics.powerbooster.planner

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Changing times afterwards: the wake-up time, when something was really done, moments ticked off later. */
class RetroactiveTest {

    private val s = settings()

    private fun anchorsFor(h: Int, m: Int = 0) = DayResolver.anchors(s, TUESDAY, DayType.HOME, ZONE, t(h, m))

    @Test
    fun wokeUpLaterEverythingMovesAlong() {
        val p = plan(s, type = DayType.HOME)
        val coffeeBefore = p.m("coffee-1").at!!
        val now = TUESDAY.at(8, 5)
        val later = Planner.changeWake(p, anchorsFor(8), now)
        assertEquals(TUESDAY.at(8), later.anchors.wake)
        // The first coffee keeps its distance to waking up.
        assertEquals(coffeeBefore.plusHours(1), later.m("coffee-1").at)
        // Nothing open lies before the new wake-up time.
        later.moments.filter { it.isOpen && it.time != null }.forEach { assertTrue(it.time!! >= TUESDAY.at(8), "${it.id} at ${it.time}") }
        assertHealthy(later)
        assertMinGap(later)
    }

    @Test
    fun wokeUpEarlierWhatIsDoneAndMovedStays() {
        var p = plan(s, type = DayType.HOME)
        val now = TUESDAY.at(9, 30)
        p = Planner.markDone(p, "water-wake", TUESDAY.at(7, 5))
        val pinnedAt = TUESDAY.at(16, 0)
        p = Planner.move(p, "tea-2", pinnedAt, TUESDAY.at(7, 10))
        val earlier = Planner.changeWake(p, anchorsFor(6), now)
        assertEquals(Status.DONE, earlier.m("water-wake").status)
        assertEquals(TUESDAY.at(7, 5), earlier.m("water-wake").at)
        assertEquals(pinnedAt, earlier.m("tea-2").at, "moved by the user: stays")
        assertTrue(earlier.m("tea-2").pinned)
        // Everything still open is from now on, or counts as missed.
        earlier.moments.filter { it.isOpen && it.time != null }.forEach {
            assertTrue(it.pinned || it.time!! >= now.minusMinutes(p.rules.missGraceMin.toLong()), "${it.id} at ${it.time}")
        }
        assertHealthy(earlier)
    }

    @Test
    fun wakeTimeBackAndForthGivesTheSameDay() {
        val p = plan(s, type = DayType.HOME)
        val now = TUESDAY.at(6, 30)
        val there = Planner.changeWake(p, anchorsFor(6), now)
        val back = Planner.changeWake(there, anchorsFor(7), now)
        assertEquals(p.moments.map { it.id to it.time }, back.moments.map { it.id to it.time })
    }

    @Test
    fun missedMomentsComeBackWhenTheDayStartedLater() {
        // Woke at 9 but the plan still thought 7: by 9:10 the morning looks missed.
        val p = Planner.rebalance(plan(s, type = DayType.HOME), TUESDAY.at(9, 10))
        assertTrue(p.moments.any { it.status == Status.MISSED }, "something missed")
        val fixed = Planner.changeWake(p, anchorsFor(9), TUESDAY.at(9, 10))
        val wakeWater = fixed.m("water-wake")
        assertEquals(Status.PLANNED, wakeWater.status)
        assertTrue(wakeWater.time!! >= TUESDAY.at(9), "${wakeWater.time}")
    }

    @Test
    fun doneAtAnEarlierTime() {
        val p = plan(s, type = DayType.HOME)
        val now = TUESDAY.at(10, 0)
        val coffee = p.m("coffee-1")
        val done = Planner.markDone(p, coffee.id, TUESDAY.at(9, 10), now = now)
        assertEquals(TUESDAY.at(9, 10), done.m(coffee.id).doneAt)
        assertEquals(Status.DONE, done.m(coffee.id).status)
        // The rest is placed from now on, not from 9:10.
        done.moments.filter { it.isOpen && it.time != null && !it.pinned && it.shiftCount > 0 }
            .forEach { assertTrue(it.time!! >= now, "${it.id} at ${it.time}") }
        // The next coffee keeps its distance to the real time of the first.
        val second = done.m("coffee-2").at!!
        assertTrue(minutesBetween(TUESDAY.at(9, 10), second) >= p.rules.coffeeGapMin)
    }

    @Test
    fun correctTheTimeOfSomethingDone() {
        var p = plan(s, type = DayType.HOME)
        p = Planner.markDone(p, "coffee-1", TUESDAY.at(9, 45))
        val fixed = Planner.setDoneTime(p, "coffee-1", TUESDAY.at(9, 10), TUESDAY.at(9, 50))
        assertEquals(TUESDAY.at(9, 10), fixed.m("coffee-1").at)
        // Only done moments can be corrected.
        assertEquals(p.moments, Planner.setDoneTime(p, "coffee-2", TUESDAY.at(9, 10), null).moments)
    }

    @Test
    fun sleepFromTheHoursOfSleep() {
        assertEquals(SleepQuality.BAD, Planner.sleepFromMinutes(5 * 60 + 50))
        assertEquals(SleepQuality.OKAY, Planner.sleepFromMinutes(6 * 60 + 30))
        assertEquals(SleepQuality.GOOD, Planner.sleepFromMinutes(7 * 60))
        val p = plan(s, type = DayType.HOME).copy(lastBed = TUESDAY.minusDays(1).at(23, 30))
        assertEquals(450L, p.sleepMinutes)
        assertNotNull(p.sleepMinutes)
    }
}
