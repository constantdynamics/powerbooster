package nl.constantdynamics.powerbooster.planner

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GenerateTest {

    @Test
    fun officeDayFollowsTheRules() {
        val p = plan()
        assertHealthy(p)
        assertMinGap(p)
        assertEquals(TUESDAY.at(7, 5), p.m("water-wake").time)
        assertEquals(TUESDAY.at(8, 30), p.m("coffee-1").time, "first coffee 90 minutes after waking")
        val c2 = p.m("coffee-2").time!!
        assertTrue(c2 in TUESDAY.at(12, 30)..TUESDAY.at(13, 30), "second coffee after lunch, was $c2")
        val walk = p.m("walk-1").time!!
        assertTrue(walk in TUESDAY.at(12, 45)..TUESDAY.at(13, 15), "walk 15–45 min after lunch, was $walk")
        assertEquals(p.m("walk-1").end, p.m("water-walk-1").time, "a glass of water right after the walk")
        assertEquals(2, p.moments.count { it.kind == Kind.MOVEMENT && it.role != Role.MICRO_STANDUP })
        assertEquals(1, p.moments.count { it.kind == Kind.TEA })
    }

    @Test
    fun caffeineLimitExampleFromTheBriefing() {
        // Bedtime 22:30 and a limit of 8 hours: the last coffee is at 14:30.
        val p = plan(settings(bed = t(22, 30)))
        assertEquals(TUESDAY.at(14, 30), p.anchors.caffeineLimit)
        assertHealthy(p)
    }

    @Test
    fun thirdCoffeeOnlyWhenItFits() {
        // Bed 23:00 → limit 15:00; a third coffee would need 2.5 h after the second (13:00) = 15:30: does not fit.
        val p = plan()
        assertNull(p.m("coffee-3").time)
        assertEquals(Unplaced.AFTER_CAFFEINE_LIMIT, p.m("coffee-3").unplaced)
        // Bed 23:30 → limit 15:30: now it fits, never 30 minutes after the second.
        val q = plan(settings(bed = t(23, 30)))
        val c2 = q.m("coffee-2").time!!
        val c3 = q.m("coffee-3").time!!
        assertTrue(minutesBetween(c2, c3) >= 150)
        assertTrue(c3 <= q.anchors.caffeineLimit)
    }

    @Test
    fun bedtimeAfterMidnight() {
        val p = plan(settings(bed = t(0, 30)))
        assertEquals(TUESDAY.plusDays(1).atTime(0, 30), p.anchors.bed)
        assertEquals(TUESDAY.at(16, 30), p.anchors.caffeineLimit)
        assertHealthy(p)
        assertMinGap(p)
        assertTrue(p.timedOpenOrDone().all { it.at!! < p.anchors.bed })
    }

    @Test
    fun lateWakeShiftsEverythingButKeepsTheCaffeineLimit() {
        val p = plan(wake = t(11, 30))
        assertHealthy(p)
        assertEquals(TUESDAY.at(13, 0), p.m("coffee-1").time)
        // The second coffee would be at 15:30, after the limit of 15:00: it becomes a caffeine-free tea.
        val c2 = p.m("coffee-2")
        assertEquals(Kind.TEA, c2.kind)
        assertEquals(false, c2.caffeinated)
        assertTrue(p.timedOpenOrDone().none { it.caffeinated && it.at!! > p.anchors.caffeineLimit })
    }

    @Test
    fun badNightAddsDaylightNeverMoreCoffee() {
        val good = plan(sleep = SleepQuality.GOOD)
        val bad = plan(sleep = SleepQuality.BAD)
        assertEquals(good.moments.count { it.kind == Kind.COFFEE }, bad.moments.count { it.kind == Kind.COFFEE })
        assertEquals(good.m("coffee-1").time, bad.m("coffee-1").time)
        val daylight = bad.m("walk-daylight")
        assertTrue(daylight.bonus)
        assertTrue(daylight.time!! < TUESDAY.at(10, 0))
    }

    @Test
    fun waterAddsUpToTheTarget() {
        for (type in DayType.entries) {
            val p = plan(type = type)
            assertEquals(p.targets.waterMl, p.fluidTotal(), "fluid total on $type")
        }
        val noTea = plan(settings(teaCounts = false))
        assertEquals(2000, noTea.moments.filter { it.kind == Kind.WATER && it.time != null }.sumOf { it.amountMl })
    }

    @Test
    fun zeroTargetsMeanNothingPlanned() {
        val zero = Targets(coffee = 0, waterMl = 0, movement = 0, walks = 0, tea = 0)
        val p = plan(settings(targets = mapOf(DayType.OFFICE to zero, DayType.HOME to zero, DayType.WEEKEND to zero)))
        assertTrue(p.moments.none { it.role != Role.MICRO_STANDUP }, "only stand-up breaks may remain: ${p.moments.map { it.id }}")
        val noTeaAtOffice = Settings.DEFAULT_TARGETS + (DayType.OFFICE to Settings.DEFAULT_TARGETS.getValue(DayType.OFFICE).copy(tea = 0))
        assertTrue(plan(settings(targets = noTeaAtOffice)).moments.none { it.role == Role.TEA })
    }

    @Test
    fun lateWaterIsSmall() {
        val p = plan(settings(bed = t(22, 0)))
        val late = p.anchors.bed.minusMinutes(90)
        p.moments.filter { it.kind == Kind.WATER && it.time != null && it.time!! >= late }.forEach {
            assertTrue(it.amountMl <= 150, "${it.id} ${it.amountMl} ml at ${it.time}")
        }
    }

    @Test
    fun homeDayHasMoreMovementAndNoLongSitting() {
        val p = plan(type = DayType.HOME)
        assertHealthy(p)
        assertEquals(3, p.moments.count { it.kind == Kind.MOVEMENT && it.role != Role.MICRO_STANDUP })
        assertNoLongSitting(p)
        assertNoLongSitting(plan())
    }

    private fun assertNoLongSitting(p: DayPlan) {
        val start = p.anchors.workStart!!
        val end = p.anchors.workEnd!!
        val breaks = p.timedOpenOrDone().filter { it.isActive || it.standUp }.map { it.at!! to it.end!! }.sortedBy { it.first }
        var cursor = start
        for ((s, e) in breaks + listOf(end to end)) {
            val segEnd = minOf(s, end)
            if (segEnd > cursor) assertTrue(minutesBetween(cursor, segEnd) <= p.rules.maxSittingMin, "sitting from $cursor to $segEnd")
            if (e > cursor) cursor = e
        }
    }

    @Test
    fun weekendHasAMorningWalk() {
        val p = plan(date = LocalDate.of(2026, 12, 12), type = DayType.WEEKEND)
        assertHealthy(p)
        val morning = p.moments.first { it.role == Role.WALK_MORNING }
        assertTrue(morning.time!! < p.anchors.lunch)
        assertNull(p.anchors.workStart)
    }

    @Test
    fun manySettingsKeepTheRules() {
        for (wake in listOf(t(5), t(6, 30), t(8), t(9, 45), t(11))) for (bed in listOf(t(21, 30), t(23), t(0, 30), t(2))) {
            for (type in DayType.entries) {
                val p = plan(settings(wake = wake, bed = bed), type = type)
                assertHealthy(p)
                assertMinGap(p, 5)
                assertTrue(p.moments.all { it.time == null || it.time!! < p.anchors.bed }, "wake $wake bed $bed")
            }
        }
    }

    @Test
    fun sameDateSamePlan() {
        val a = plan()
        val b = plan()
        assertEquals(a.moments, b.moments)
    }

    @Test
    fun startsFromNowWhenAskedLate() {
        val now = TUESDAY.at(10, 7)
        val p = plan(now = now)
        assertTrue(p.moments.filter { it.time != null }.all { it.time!! >= TUESDAY.at(10, 10) })
        assertNotNull(p.m("coffee-1").time)
        assertHealthy(p)
    }
}
