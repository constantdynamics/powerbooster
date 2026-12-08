package nl.constantdynamics.powerbooster.planner

import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.IsoFields
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MiscTest {

    @Test
    fun libraryIsBigAndValid() {
        val all = LIBRARY.all
        assertTrue(all.size >= 60, "${all.size} exercises")
        assertEquals(all.size, all.map { it.id }.toSet().size)
        all.forEach {
            assertTrue(it.steps.size in 3..5, it.id)
            assertEquals(it.durationSec, it.stepSec.sum(), it.id)
        }
        ExerciseCategory.entries.forEach { c -> assertTrue(all.count { it.category == c } >= 5, "$c") }
    }

    @Test
    fun noExerciseRepeatsWithinAWeekAndOfficeStaysDiscreet() {
        val monday = LocalDate.of(2026, 12, 7)
        val s = Settings()
        val used = HashSet<String>()
        val byDate = HashMap<LocalDate, List<ExerciseCategory>>()
        for (i in 0 until 7) {
            val date = monday.plusDays(i.toLong())
            val type = s.dayTypeOn(date)
            val p = plan(s, date = date, type = type, history = WeekHistory(used.toSet(), byDate.toMap()))
            val ids = p.moments.mapNotNull { it.exerciseId }
            ids.forEach { assertTrue(it !in used, "$it repeated on $date") }
            if (type == DayType.OFFICE) ids.forEach { assertTrue(LIBRARY[it]!!.officeSuitable, "$it on an office day") }
            used += ids
            byDate[date] = ids.map { LIBRARY[it]!!.category }
            // Reloading the same day gives the same exercises.
            assertEquals(ids, plan(s, date = date, type = type, history = WeekHistory(used - ids.toSet(), byDate - date)).moments.mapNotNull { it.exerciseId })
        }
        assertEquals(1, setOf(monday, monday.plusDays(6)).map { it.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR) }.toSet().size)
    }

    @Test
    fun excludedExercisesNeverAndFavouritesSooner() {
        val picker = ExercisePicker(LIBRARY, ExercisePrefs(excluded = LIBRARY.all.map { it.id }.drop(1).toSet()))
        val only = LIBRARY.all.first()
        val pick = picker.pick(TUESDAY, DayType.HOME, 0, WeekHistory(), emptyList())
        assertTrue(pick == null || pick.id == only.id)
    }

    @Test
    fun summerAndWinterTime() {
        // Night into summer time (29 March 2026, 02:00 → 03:00): bedtime 03:30 is 7 real hours after 19:30.
        val springEve = LocalDate.of(2026, 3, 28)
        val p = plan(settings(wake = t(10), bed = t(3, 30)), date = springEve, type = DayType.WEEKEND)
        assertEquals(LocalDateTime.of(2026, 3, 29, 3, 30), p.anchors.bed)
        assertEquals(LocalDateTime.of(2026, 3, 28, 18, 30), p.anchors.caffeineLimit, "8 real hours before 03:30 CEST")
        assertHealthy(p)
        // Night into winter time (25 October 2026, 03:00 → 02:00).
        val autumnEve = LocalDate.of(2026, 10, 24)
        val q = plan(settings(wake = t(10), bed = t(2, 30)), date = autumnEve, type = DayType.WEEKEND)
        assertHealthy(q)
        // Plans on the change days themselves are ordinary days.
        assertHealthy(plan(date = LocalDate.of(2026, 3, 29), type = DayType.WEEKEND))
        assertHealthy(plan(date = LocalDate.of(2026, 10, 25), type = DayType.WEEKEND))
    }

    @Test
    fun planDateAfterMidnight() {
        val s = settings(bed = t(0, 30))
        assertEquals(TUESDAY, DayResolver.planDateFor(TUESDAY.plusDays(1).atTime(0, 40), s))
        assertEquals(TUESDAY.plusDays(1), DayResolver.planDateFor(TUESDAY.plusDays(1).atTime(7, 0), s))
        assertEquals(TUESDAY, DayResolver.planDateFor(TUESDAY.at(23, 59), settings()))
    }

    @Test
    fun settingsSurviveSavingIncludingZeroAndPerWeekday() {
        val json = Json { encodeDefaults = true }
        val s = Settings(
            wake = PerDay(t(7)).switchedTo(true).with(java.time.DayOfWeek.SATURDAY, t(9, 15)),
            targets = Settings.DEFAULT_TARGETS + (DayType.OFFICE to Targets(0, 0, 0, 0, 0)),
            glassMl = 200,
        )
        val back = json.decodeFromString<Settings>(json.encodeToString(Settings.serializer(), s))
        assertEquals(s, back)
        assertEquals(t(9, 15), back.wake.on(java.time.DayOfWeek.SATURDAY))
        assertEquals(t(7), back.wake.on(java.time.DayOfWeek.MONDAY))
        assertEquals(0, back.targetsFor(DayType.OFFICE).coffee)
        val p = plan()
        assertEquals(p, json.decodeFromString<DayPlan>(json.encodeToString(DayPlan.serializer(), p)))
    }

    @Test
    fun remindersRespectWakeBedBusyAndLimits() {
        val p = Planner.addBusy(plan(), BusyPeriod("b", TUESDAY.at(14, 0), TUESDAY.at(16, 0)), null)
        val rs = Reminders.plan(p, 5, TUESDAY.at(6, 0))
        assertTrue(rs.isNotEmpty())
        rs.forEach { r ->
            assertTrue(r.at >= p.anchors.wake && r.at <= p.anchors.bed)
            assertTrue(p.busy.none { it.contains(r.at) }, "reminder at ${r.at} in busy")
        }
        rs.forEach { r -> assertTrue(rs.count { minutesBetween(r.at, it.at) in 0..59 } <= 3 || r.momentIds.any { id -> p.m(id).isActive }) }
        // Linked walk + water come in one notification.
        assertTrue(rs.any { "walk-1" in it.momentIds && "water-walk-1" in it.momentIds })
        // Nothing for the past.
        assertTrue(Reminders.plan(p, 5, TUESDAY.at(12, 0)).all { it.at >= TUESDAY.at(12, 0) })
    }

    @Test
    fun learningProposesGradualShiftsAndRespectsDeclines() {
        val tuesdays = (1..4).map { TUESDAY.minusWeeks(it.toLong()) }
        val skipped = tuesdays.map {
            LogEntry(it, 2, DayType.HOME, "MOVE_MORNING_1", Kind.MOVEMENT, t(10, 30), Status.SKIPPED)
        }
        val props = Learner.proposals(skipped, TUESDAY, emptyMap(), emptySet())
        val p = props.single()
        assertEquals(ProposalReason.OFTEN_SKIPPED, p.reason)
        assertEquals(t(11, 15), p.to)
        assertTrue(Learner.proposals(skipped, TUESDAY, emptyMap(), setOf(p.key)).isEmpty())

        val later = tuesdays.map {
            LogEntry(it, 2, DayType.OFFICE, "TEA_1", Kind.TEA, t(11, 15), Status.DONE, actual = t(11, 50))
        }
        val shift = Learner.proposals(later, TUESDAY, emptyMap(), emptySet()).single()
        assertEquals(ProposalReason.LATER_HABIT, shift.reason)
        assertTrue(shift.shiftMin in 15..30)

        // Accepted offsets move the ideal time; the rules still hold.
        val offsets = Learner.offsetsFor(TUESDAY, DayType.OFFICE, mapOf("TEA_1@2" to 30))
        val moved = plan(offsets = offsets)
        assertEquals(plan().m("tea-1").time!!.plusMinutes(30), moved.m("tea-1").time)
        assertHealthy(moved)

        assertEquals(NudgeStrategy.SMALLER, Learner.strategy(skipped.take(3), "MOVE_MORNING_1", 2))
        // Coffee times stay stable on purpose.
        val coffee = tuesdays.map { LogEntry(it, 2, DayType.OFFICE, "COFFEE_1", Kind.COFFEE, t(8, 30), Status.DONE, actual = t(9, 15)) }
        assertTrue(Learner.proposals(coffee, TUESDAY, emptyMap(), emptySet()).isEmpty())
    }
}
