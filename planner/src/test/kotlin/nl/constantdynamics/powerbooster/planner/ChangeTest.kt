package nl.constantdynamics.powerbooster.planner

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChangeTest {

    @Test
    fun movedBlockStaysAndTheRestFollows() {
        val p = plan()
        val moved = Planner.move(p, "move-1", TUESDAY.at(11, 40), null)
        assertEquals(TUESDAY.at(11, 40), moved.m("move-1").time)
        assertTrue(moved.m("move-1").pinned)
        assertHealthy(moved)
        assertMinGap(moved)
        // Rebalancing again changes nothing for the pinned block.
        val again = Planner.rebalance(moved, null)
        assertEquals(TUESDAY.at(11, 40), again.m("move-1").time)
    }

    @Test
    fun coffeeAfterTheLimitIsAllowedWithAWarningAndCompromise() {
        val p = plan(settings(bed = t(22, 30)))
        val moved = Planner.move(p, "coffee-2", TUESDAY.at(16, 0), null)
        assertEquals(TUESDAY.at(16, 0), moved.m("coffee-2").time, "the user's choice stays")
        val w = assertNotNull(Warnings.forMoment(moved, "coffee-2"))
        assertEquals(WarningCode.COFFEE_AFTER_LIMIT, w.code)
        assertEquals(TUESDAY.at(14, 30), w.ref)
        val move = w.fixes.filterIsInstance<Fix.MoveTo>().single()
        assertTrue(move.time <= TUESDAY.at(14, 30))
        assertTrue(Fix.DecafTea in w.fixes)

        val fixed = Planner.move(moved, "coffee-2", move.time, null)
        assertNull(Warnings.forMoment(fixed, "coffee-2"))
        val tea = Planner.convertToDecafTea(moved, "coffee-2", null)
        assertEquals(Kind.TEA, tea.m("coffee-2").kind)
        assertNull(Warnings.forMoment(tea, "coffee-2"))
    }

    @Test
    fun twoMovementsCloseTogetherWarn() {
        val p = plan()
        val dip = p.m("move-2").time!!
        val moved = Planner.move(p, "move-1", dip.minusMinutes(30), null)
        // The other movement moves away; the pinned one never makes a warning about spacing when it can be fixed.
        assertHealthy(moved)
        val both = Planner.move(moved, "move-2", dip.minusMinutes(10), null)
        val w = Warnings.forMoment(both, "move-2") ?: Warnings.forMoment(both, "move-1")
        assertEquals(WarningCode.MOVEMENT_TOO_CLOSE, w?.code)
    }

    @Test
    fun busyPeriodIsKeptFree() {
        val p = plan()
        val busy = BusyPeriod("b1", TUESDAY.at(10, 0), TUESDAY.at(12, 15), "Overleg")
        val q = Planner.addBusy(p, busy, null)
        assertHealthy(q)
        assertTrue(q.timedOpenOrDone().none { busy.overlaps(it.at!!, it.at!!.plusMinutes(maxOf(1, it.durationMin).toLong())) })
        val back = Planner.removeBusy(q, "b1", null)
        assertEquals(p.moments.map { it.id to it.time }, back.moments.map { it.id to it.time })
    }

    @Test
    fun resetGivesTheOriginalProposalBack() {
        val p = plan()
        val changed = Planner.move(Planner.move(p, "coffee-1", TUESDAY.at(9, 30), null), "walk-1", TUESDAY.at(14, 0), null)
        val reset = Planner.resetProposal(changed, null)
        assertEquals(p.moments.map { it.id to it.time }, reset.moments.map { it.id to it.time })
    }

    @Test
    fun doneMomentsStayPut() {
        val p = plan()
        val done = Planner.markDone(p, "coffee-1", TUESDAY.at(8, 45))
        val moved = Planner.move(done, "water-wake", TUESDAY.at(9, 0), TUESDAY.at(8, 50))
        assertEquals(Status.DONE, moved.m("coffee-1").status)
        assertEquals(TUESDAY.at(8, 45), moved.m("coffee-1").at)
        val undone = Planner.undoDone(moved, "coffee-1", TUESDAY.at(8, 50))
        assertEquals(Status.PLANNED, undone.m("coffee-1").status)
    }

    @Test
    fun missedMomentMovesOnThenBecomesMissed() {
        val p = plan()
        val coffee = p.m("coffee-1").time!!
        val later = Planner.rebalance(p, coffee.plusMinutes(30))
        val shifted = later.m("coffee-1")
        assertEquals(1, shifted.shiftCount)
        assertEquals(coffee, shifted.originalTime)
        assertTrue(shifted.time!! >= coffee.plusMinutes(30))
        assertHealthy(later)
        // Never caught up after the caffeine limit.
        val evening = Planner.rebalance(later, TUESDAY.at(16, 0))
        assertTrue(evening.timedOpenOrDone().none { it.kind == Kind.COFFEE && it.isOpen && it.at!! > evening.anchors.caffeineLimit })
        assertTrue(CatchUp.overdue(evening, TUESDAY.at(16, 0)).none { it.kind == Kind.COFFEE })
    }

    @Test
    fun snoozeMovesTheMomentFromNow() {
        val p = plan()
        val now = TUESDAY.at(10, 28)
        val q = Planner.snooze(p, "move-1", 15, now)
        assertEquals(TUESDAY.at(10, 45), q.m("move-1").time)
        assertHealthy(q)
    }

    @Test
    fun energizerCountsAndTheNextSimilarMomentMakesRoom() {
        val p = plan()
        val water = p.moments.filter { it.role == Role.WATER_REGULAR }.minByOrNull { it.time!! }!!
        val at = water.time!!.minusMinutes(20)
        val q = Planner.addExtra(p, Kind.WATER, at, "Glas koud water", amountMl = 250)
        assertEquals(Status.SKIPPED, q.m(water.id).status)
        assertEquals(250, Progress.of(q).waterMl.done)
        assertEquals(p.targets.waterMl, q.fluidTotal())
        // Movement: once the target is reached the next movement drops out, else it moves on.
        val m1 = p.m("move-1").time!!
        val r = Planner.addExtra(p, Kind.MOVEMENT, m1.minusMinutes(30), "Squats", durationMin = 2)
        assertTrue(r.m("move-1").time!! >= m1.minusMinutes(30).plusMinutes(90) || r.m("move-1").status == Status.SKIPPED)
        assertHealthy(r)
    }

    @Test
    fun optionsComeWithThePlannedOneFirst() {
        val p = plan()
        val now = TUESDAY.at(15, 0)
        val choices = Choices.forMoment(p, "move-2", LIBRARY, ExercisePrefs(), now)
        assertTrue(choices.size in 2..3)
        assertEquals(ChoiceType.PLANNED, choices.first().type)
        val q = Choices.applyToMoment(p, "move-2", choices.first { it.type == ChoiceType.WATER_SHOULDERS }, now)
        val progress = Progress.of(q)
        assertEquals(1, progress.movement.done)
        assertEquals(p.rules.glassMl, progress.waterMl.done)
    }

    @Test
    fun energizerNeverOffersCaffeineAfterTheLimit() {
        val p = plan()
        val late = TUESDAY.at(19, 30)
        for (need in EnergyNeed.entries) {
            val wins = Choices.energizer(need, p, late, LIBRARY, ExercisePrefs())
            assertEquals(3, wins.size, "$need: $wins")
            assertTrue(wins.none { it.tea?.caffeinated == true || it.countsAs == Kind.COFFEE })
        }
    }

    @Test
    fun catchUpWhenTwoGlassesBehind() {
        val p = plan()
        val now = TUESDAY.at(13, 30)
        var q = p
        // Miss every glass before now (two rebalances: move on, then missed).
        q = Planner.rebalance(q, TUESDAY.at(11, 0))
        q = Planner.rebalance(q, now)
        q = Planner.rebalance(q, TUESDAY.at(15, 0))
        val offer = CatchUp.offers(q, TUESDAY.at(15, 0), LIBRARY, ExercisePrefs()).firstOrNull { it.kind == Kind.WATER }
        assertNotNull(offer)
        assertTrue(offer.behind >= 2 * p.rules.glassMl - 50)
        val before = q.moments.filter { it.isOpen && it.kind == Kind.WATER && it.time != null }.sumOf { it.amountMl }
        val spread = CatchUp.apply(q, offer, CatchUpOption.Spread, TUESDAY.at(15, 0), "")
        val after = spread.moments.filter { it.isOpen && it.kind == Kind.WATER && it.time != null }
        assertTrue(after.sumOf { it.amountMl } > before, "the glasses still to come grow")
        assertTrue(after.all { it.amountMl <= 400 })
        assertTrue(offer.momentIds.all { spread.m(it).status == Status.SKIPPED })
        // Missed water never piles up at one time.
        assertMinGap(spread, 5)
    }

    @Test
    fun smallerVersionCatchesUpAWalk() {
        val p = plan()
        var q = Planner.rebalance(p, TUESDAY.at(14, 0))
        q = Planner.rebalance(q, TUESDAY.at(16, 30))
        q = Planner.rebalance(q, TUESDAY.at(18, 20))
        val walk = q.m("walk-1")
        if (walk.status == Status.MISSED) {
            val r = Planner.useSmallerVersion(q, "walk-1", null, TUESDAY.at(18, 20))
            assertEquals(5, r.m("walk-1").durationMin)
            assertTrue(r.m("walk-1").time!! >= TUESDAY.at(18, 20))
        }
    }
}
