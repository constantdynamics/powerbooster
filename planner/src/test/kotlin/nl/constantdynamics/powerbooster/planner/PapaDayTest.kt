package nl.constantdynamics.powerbooster.planner

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PapaDayTest {

    /** Wednesday 9 December 2026. */
    private val wednesday: LocalDate = LocalDate.of(2026, 12, 9)

    @Test
    fun wednesdayIsAPapadagByDefault() {
        assertEquals(DayOfWeek.WEDNESDAY, wednesday.dayOfWeek)
        assertEquals(DayType.PAPA, Settings().dayTypeOn(wednesday))
        val p = plan(date = wednesday, type = DayType.PAPA)
        assertEquals(wednesday.at(14), p.anchors.outdoorFrom)
        assertNull(plan(date = wednesday, type = DayType.HOME).anchors.outdoorFrom)
    }

    @Test
    fun walksWaitUntilGoingOutsideIsPossible() {
        for (sleep in listOf(null, SleepQuality.GOOD, SleepQuality.BAD)) {
            val p = plan(date = wednesday, type = DayType.PAPA, sleep = sleep)
            val walks = p.moments.filter { it.kind == Kind.WALK }
            assertTrue(walks.isNotEmpty())
            walks.forEach { assertTrue(it.at!! >= wednesday.at(14), "${it.id} at ${it.at} ($sleep)") }
            // The daylight walk is a morning thing: not planned when going outside only starts at two.
            assertNull(p.moment("walk-daylight"), "$sleep")
            assertHealthy(p)
            assertMinGap(p)
        }
    }

    @Test
    fun moreWalksOnAPapadagAllFitInTheAfternoon() {
        val targets = Settings.DEFAULT_TARGETS + (DayType.PAPA to Targets(coffee = 2, waterMl = 2000, movement = 3, walks = 2, tea = 2))
        val p = plan(settings(targets = targets), date = wednesday, type = DayType.PAPA)
        val walks = p.moments.filter { it.kind == Kind.WALK }
        assertEquals(2, walks.size)
        walks.forEach { assertTrue(it.at!! >= wednesday.at(14), "${it.id} at ${it.at}") }
        assertTrue(minutesBetween(walks[0].at!!, walks[1].at!!) >= 120)
        assertHealthy(p)
    }

    @Test
    fun aMissedAfternoonWalkNeverMovesToTheMorning() {
        val p = plan(date = wednesday, type = DayType.PAPA)
        val walk = p.moments.first { it.kind == Kind.WALK }
        val moved = Planner.snooze(p, walk.id, 60, walk.at!!)
        assertTrue(moved.m(walk.id).at!! >= wednesday.at(14))
    }

    @Test
    fun theMorningMovementIsSomethingWithTheChildren() {
        val p = plan(date = wednesday, type = DayType.PAPA)
        val morning = p.moments.first { it.role == Role.MOVE_MORNING }
        assertTrue(LIBRARY[morning.exerciseId]!!.kids, "${morning.exerciseId}")
        // The other movement moments stay ordinary exercises, and no other day gets children's activities.
        p.moments.filter { it.kind == Kind.MOVEMENT && it.role != Role.MOVE_MORNING }
            .forEach { assertFalse(LIBRARY[it.exerciseId]!!.kids, "${it.id}") }
        for (type in listOf(DayType.OFFICE, DayType.HOME, DayType.WEEKEND)) {
            plan(date = wednesday, type = type).moments.mapNotNull { it.exerciseId }
                .forEach { assertFalse(LIBRARY[it]!!.kids, "$it on $type") }
        }
    }

    @Test
    fun nothingElseChangesOnAPapadag() {
        val home = plan(date = wednesday, type = DayType.HOME)
        val papa = plan(date = wednesday, type = DayType.PAPA)
        // The same moments as a home day (times may move a little around the later walk).
        for (kind in Kind.entries) {
            assertEquals(home.moments.count { it.kind == kind }, papa.moments.count { it.kind == kind }, "$kind")
        }
        assertEquals(home.moments.first { it.kind == Kind.COFFEE }.at, papa.moments.first { it.kind == Kind.COFFEE }.at)
        // No working hours on a papadag; the rest of the day keeps its times.
        assertEquals(home.anchors.copy(outdoorFrom = null, workStart = null, workEnd = null), papa.anchors.copy(outdoorFrom = null))
    }

    @Test
    fun choicesBeforeTheAfternoonStayIndoorsAndOfferTheChildren() {
        val p = plan(date = wednesday, type = DayType.PAPA)
        val morning = wednesday.at(10)
        val move = p.moments.first { it.role == Role.MOVE_DIP }
        val options = Choices.forMoment(p, move.id, LIBRARY, ExercisePrefs(), morning)
        assertTrue(options.any { it.type == ChoiceType.KIDS }, "$options")
        assertTrue(options.none { it.type == ChoiceType.WALK_SHORT || it.type == ChoiceType.OUTSIDE }, "$options")

        val coffee = p.moments.first { it.kind == Kind.COFFEE }
        assertTrue(Choices.forMoment(p, coffee.id, LIBRARY, ExercisePrefs(), morning).none { it.type == ChoiceType.OUTSIDE })
        assertTrue(Choices.energizer(EnergyNeed.MENTAL, p, morning, LIBRARY, ExercisePrefs()).none { it.type == ChoiceType.OUTSIDE })
        val physical = Choices.energizer(EnergyNeed.PHYSICAL, p, morning, LIBRARY, ExercisePrefs())
        assertEquals(ChoiceType.KIDS, physical.first().type)

        // In the afternoon going outside is fine again.
        val afternoon = wednesday.at(15)
        assertTrue(Choices.energizer(EnergyNeed.MENTAL, p, afternoon, LIBRARY, ExercisePrefs()).any { it.type == ChoiceType.OUTSIDE })
        assertTrue(Choices.canGoOutside(p, afternoon))
        assertFalse(Choices.canGoOutside(p, morning))
    }

    @Test
    fun aKidsChoiceIsDoneAsMovement() {
        val p = plan(date = wednesday, type = DayType.PAPA)
        val move = p.moments.first { it.role == Role.MOVE_DIP }
        val kids = Choices.forMoment(p, move.id, LIBRARY, ExercisePrefs(), wednesday.at(10)).first { it.type == ChoiceType.KIDS }
        val done = Choices.applyToMoment(p, move.id, kids, wednesday.at(10)).m(move.id)
        assertEquals(Status.DONE, done.status)
        assertEquals(Kind.MOVEMENT, done.kind)
        assertEquals(kids.exerciseId, kids.id.removePrefix("kids:"))
    }

    @Test
    fun theOutdoorTimeIsASetting() {
        val s = settings().copy(outdoorFrom = mapOf(DayType.PAPA to LocalTime.of(16, 0), DayType.WEEKEND to LocalTime.of(10, 0)))
        val p = plan(s, date = wednesday, type = DayType.PAPA)
        p.moments.filter { it.kind == Kind.WALK }.forEach { assertTrue(it.at!! >= wednesday.at(16), "${it.id} at ${it.at}") }
        assertEquals(wednesday.at(10), plan(s, date = wednesday, type = DayType.WEEKEND).anchors.outdoorFrom)
        // An outdoor time before waking or after bedtime means no limit.
        val early = settings().copy(outdoorFrom = mapOf(DayType.PAPA to LocalTime.of(5, 0)))
        assertNull(plan(early, date = wednesday, type = DayType.PAPA).anchors.outdoorFrom)
        assertNotNull(plan(date = wednesday, type = DayType.PAPA).anchors.outdoorFrom)
    }

    @Test
    fun theLibraryHasEnoughToDoWithTheChildren() {
        val kids = LIBRARY.all.filter { it.kids }
        assertTrue(kids.size >= 6, "${kids.size}")
        kids.forEach { assertFalse(it.officeSuitable, it.id); assertTrue(it.durationSec <= 240, it.id) }
    }
}
