package nl.constantdynamics.powerbooster.planner

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.test.assertTrue
import kotlin.test.fail

val ZONE: ZoneId = ZoneId.of("Europe/Amsterdam")
val LIBRARY: ExerciseLibrary by lazy { ExerciseLibrary.bundled() }

/** Tuesday 8 December 2026. */
val TUESDAY: LocalDate = LocalDate.of(2026, 12, 8)

fun t(h: Int, m: Int = 0): LocalTime = LocalTime.of(h, m)
fun LocalDate.at(h: Int, m: Int = 0): LocalDateTime = atTime(h, m)

fun settings(
    wake: LocalTime = t(7),
    bed: LocalTime = t(23),
    lunch: LocalTime = t(12, 30),
    dinner: LocalTime? = t(18, 30),
    limit: Int = 8,
    teaCounts: Boolean = true,
    targets: Map<DayType, Targets> = Settings.DEFAULT_TARGETS,
) = Settings(
    wake = PerDay(wake), bed = PerDay(bed), lunch = PerDay(lunch),
    dinnerEnabled = PerDay(dinner != null), dinner = PerDay(dinner ?: t(18, 30)),
    caffeineLimitHours = PerDay(limit), teaCountsAsFluid = teaCounts, targets = targets,
)

fun plan(
    s: Settings = settings(),
    date: LocalDate = TUESDAY,
    type: DayType = DayType.OFFICE,
    wake: LocalTime? = null,
    sleep: SleepQuality? = null,
    history: WeekHistory = WeekHistory(),
    now: LocalDateTime? = null,
    offsets: Map<String, Int> = emptyMap(),
): DayPlan = Planner.generate(
    PlanRequest(date = date, settings = s, zone = ZONE, library = LIBRARY, dayType = type, actualWake = wake,
        sleep = sleep, history = history, now = now, offsets = offsets),
)

fun DayPlan.timedOpenOrDone() = moments.filter { it.at != null && it.status != Status.SKIPPED && it.status != Status.MISSED }

/** The health rules every generated or rebalanced plan must keep (pinned choices excepted). */
fun assertHealthy(p: DayPlan, allowPinned: Boolean = true) {
    val a = p.anchors
    val r = p.rules
    val ms = p.timedOpenOrDone().filter { !(allowPinned && it.pinned) }
    for (m in ms) {
        val at = m.at!!
        assertTrue(at >= a.wake, "${m.id} at $at before waking ${a.wake}")
        assertTrue(at <= a.bed, "${m.id} at $at after bed ${a.bed}")
        if (m.caffeinated && m.status != Status.DONE) assertTrue(at <= a.caffeineLimit, "${m.id} caffeinated at $at after limit ${a.caffeineLimit}")
        p.busy.forEach { b -> assertTrue(!b.overlaps(at, at.plusMinutes(maxOf(1, m.durationMin).toLong())), "${m.id} at $at in busy ${b.start}-${b.end}") }
    }
    val coffees = p.timedOpenOrDone().filter { it.kind == Kind.COFFEE }.mapNotNull { it.at }.sorted()
    coffees.zipWithNext().forEach { (x, y) -> assertTrue(minutesBetween(x, y) >= r.coffeeGapMin, "coffees $x and $y too close") }
    val moves = p.timedOpenOrDone().filter { it.kind == Kind.MOVEMENT && it.role != Role.MICRO_STANDUP && !it.isBreather }.mapNotNull { it.at }.sorted()
    moves.zipWithNext().forEach { (x, y) -> assertTrue(minutesBetween(x, y) >= r.movementGapMin, "movement $x and $y within ${r.movementGapMin} min") }
}

fun assertMinGap(p: DayPlan, gap: Int = 15) {
    val ms = p.timedOpenOrDone().filter { it.status == Status.PLANNED }.sortedBy { it.at }
    for ((x, y) in ms.zipWithNext()) {
        val linked = x.linkedTo == y.id || y.linkedTo == x.id
        if (!linked && abs(minutesBetween(x.at!!, y.at!!)) < gap) fail("${x.id} ${x.at} and ${y.id} ${y.at} closer than $gap min")
    }
}

fun DayPlan.fluidTotal(): Int = moments.filter {
    it.status != Status.SKIPPED && (it.time != null || it.status == Status.DONE) &&
        (it.kind == Kind.WATER || (it.kind == Kind.TEA && rules.teaCountsAsFluid))
}.sumOf { it.amountMl } + moments.filter { it.status == Status.DONE }.sumOf { it.extraWaterMl }

fun DayPlan.m(id: String): Moment = moment(id) ?: fail("no moment $id in ${moments.map { it.id }}")
