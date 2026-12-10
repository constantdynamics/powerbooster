@file:UseSerializers(LocalTimeSerializer::class, LocalDateSerializer::class, LocalDateTimeSerializer::class)

package nl.constantdynamics.powerbooster.planner

import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** PAPA: a day at home with the children; going outside only later in the day (see [Settings.outdoorFrom]). */
enum class DayType { OFFICE, HOME, WEEKEND, PAPA }

/** What a moment is about, and what it counts towards. */
enum class Kind { COFFEE, WATER, TEA, MOVEMENT, WALK }

/** Why a moment exists: its place in the day. Stays the same while [Kind] may change (coffee that became tea). */
enum class Role {
    WATER_WAKE, WATER_LUNCH, WATER_DINNER, WATER_AFTER_WALK, WATER_REGULAR,
    COFFEE, TEA,
    MOVE_MORNING, MOVE_DIP, MOVE_EXTRA, MICRO_STANDUP,
    WALK_LUNCH, WALK_MORNING, WALK_EXTRA, WALK_DAYLIGHT,
    EXTRA,
}

enum class Status { PLANNED, DONE, SKIPPED, MISSED }

enum class TeaType(val caffeinated: Boolean) { GREEN(true), BLACK(true), ROOIBOS(false), HERBAL(false) }

enum class SleepQuality { GOOD, OKAY, BAD }

/** Why a moment has no time today. */
enum class Unplaced { AFTER_CAFFEINE_LIMIT, NO_ROOM, TARGET_REACHED }

/**
 * A value that is the same every day, or differs per weekday. [perWeekday] keeps the per-day values even when
 * switched off, so switching back and forth loses nothing.
 */
@Serializable
data class PerDay<T>(
    val all: T,
    val perWeekday: Boolean = false,
    /** ISO weekday (1 = Monday … 7 = Sunday) → value. */
    val days: Map<Int, T> = emptyMap(),
) {
    fun on(day: DayOfWeek): T = if (perWeekday) days[day.value] ?: all else all
    fun with(day: DayOfWeek, value: T): PerDay<T> = copy(days = (1..7).associateWith { days[it] ?: all } + (day.value to value))
    fun switchedTo(perWeekday: Boolean): PerDay<T> =
        if (perWeekday) copy(perWeekday = true, days = (1..7).associateWith { days[it] ?: all }) else copy(perWeekday = false)
}

@Serializable
data class Targets(
    val coffee: Int,
    val waterMl: Int,
    val movement: Int,
    val walks: Int,
    val tea: Int,
)

@Serializable
data class Settings(
    val wake: PerDay<LocalTime> = PerDay(LocalTime.of(7, 0)),
    /** Bedtime; when it is not after the wake time it falls on the next calendar day (e.g. 00:30). */
    val bed: PerDay<LocalTime> = PerDay(LocalTime.of(23, 0)),
    val lunch: PerDay<LocalTime> = PerDay(LocalTime.of(12, 30)),
    val dinnerEnabled: PerDay<Boolean> = PerDay(true),
    val dinner: PerDay<LocalTime> = PerDay(LocalTime.of(18, 30)),
    val workStart: PerDay<LocalTime> = PerDay(LocalTime.of(9, 0)),
    val workEnd: PerDay<LocalTime> = PerDay(LocalTime.of(17, 30)),
    /** ISO weekday → day type. */
    val schedule: Map<Int, DayType> = mapOf(
        1 to DayType.OFFICE, 2 to DayType.HOME, 3 to DayType.PAPA, 4 to DayType.HOME, 5 to DayType.OFFICE,
        6 to DayType.WEEKEND, 7 to DayType.WEEKEND,
    ),
    val targets: Map<DayType, Targets> = DEFAULT_TARGETS,
    /** Day type → the earliest time to go outside; walks are not planned before it. Missing: no limit. */
    val outdoorFrom: Map<DayType, LocalTime> = mapOf(DayType.PAPA to LocalTime.of(14, 0)),
    /** Hours before bedtime after which no caffeine is planned (6–10). */
    val caffeineLimitHours: PerDay<Int> = PerDay(8),
    /** Minutes after waking for the first coffee (60–90). */
    val firstCoffeeDelayMin: PerDay<Int> = PerDay(90),
    val glassMl: Int = 250,
    val teaCountsAsFluid: Boolean = true,
    val notifyLeadMin: Int = 5,
) {
    fun dayTypeOn(date: LocalDate): DayType = schedule[date.dayOfWeek.value] ?: DayType.WEEKEND
    fun targetsFor(type: DayType): Targets = targets[type] ?: DEFAULT_TARGETS.getValue(type)

    companion object {
        val DEFAULT_TARGETS = mapOf(
            DayType.OFFICE to Targets(coffee = 3, waterMl = 2000, movement = 2, walks = 1, tea = 1),
            DayType.HOME to Targets(coffee = 2, waterMl = 2000, movement = 3, walks = 1, tea = 2),
            DayType.WEEKEND to Targets(coffee = 2, waterMl = 1500, movement = 2, walks = 2, tea = 2),
            DayType.PAPA to Targets(coffee = 2, waterMl = 2000, movement = 3, walks = 1, tea = 2),
        )
    }
}

/** The fixed points of one day, already resolved to wall-clock date-times. */
@Serializable
data class Anchors(
    val wake: LocalDateTime,
    val bed: LocalDateTime,
    val lunch: LocalDateTime,
    val dinner: LocalDateTime? = null,
    val workStart: LocalDateTime? = null,
    val workEnd: LocalDateTime? = null,
    /** Latest moment for caffeine: bedtime minus the caffeine limit in real hours. */
    val caffeineLimit: LocalDateTime,
    /** No walks before this time (a papadag); null when there is no limit. */
    val outdoorFrom: LocalDateTime? = null,
)

/** The rule values a plan was made with. Kept with the plan so a saved day stays explainable. */
@Serializable
data class Rules(
    val caffeineLimitHours: Int = 8,
    val firstCoffeeDelayMin: Int = 90,
    val glassMl: Int = 250,
    val teaCountsAsFluid: Boolean = true,
    val coffeeGapMin: Int = 150,
    val momentGapMin: Int = 15,
    val movementGapMin: Int = 90,
    val maxSittingMin: Int = 120,
    val lateWaterWindowMin: Int = 90,
    val lateWaterMaxMl: Int = 150,
    val wakeWaterMl: Int = 300,
    val mealWaterMl: Int = 250,
    val walkWaterMl: Int = 300,
    /** Minutes after its time before a moment counts as missed and moves on. */
    val missGraceMin: Int = 20,
    val maxShifts: Int = 2,
)

@Serializable
data class BusyPeriod(
    val id: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val label: String = "",
) {
    fun overlaps(from: LocalDateTime, to: LocalDateTime): Boolean = from < end && to > start
    fun contains(t: LocalDateTime): Boolean = t >= start && t < end
}

@Serializable
data class Moment(
    val id: String,
    val kind: Kind,
    val role: Role,
    val ordinal: Int = 0,
    val time: LocalDateTime? = null,
    /** The first time this moment was proposed for, kept when it moves on after being missed. */
    val originalTime: LocalDateTime? = null,
    val durationMin: Int = 0,
    val amountMl: Int = 0,
    val tea: TeaType? = null,
    val cold: Boolean = false,
    val exerciseId: String? = null,
    /** Set by the user: rebalancing never moves it. */
    val pinned: Boolean = false,
    val status: Status = Status.PLANNED,
    val doneAt: LocalDateTime? = null,
    /** The option picked when it was done ("walk5", "water-shoulders", …), null for the planned one. */
    val choice: String? = null,
    /** Extra contributions of the picked option or an energizer. */
    val extraWaterMl: Int = 0,
    val extraMovement: Int = 0,
    val shiftCount: Int = 0,
    val unplaced: Unplaced? = null,
    /** A moment that belongs right after another one (water after a walk). */
    val linkedTo: String? = null,
    /** Beyond the day's targets: nice, not needed. */
    val bonus: Boolean = false,
    val offersChoice: Boolean = false,
    /** Also the moment to stand up and walk a bit: it breaks a long stretch of sitting. */
    val standUp: Boolean = false,
    /** The smaller version was chosen (e.g. 2 minutes of stretching instead of a walk). */
    val smaller: Boolean = false,
    /** The user turned this coffee into a caffeine-free tea. */
    val convertedByUser: Boolean = false,
    /** Amount chosen by the user; rebalancing keeps it. */
    val amountPinned: Boolean = false,
    val fromEnergizer: Boolean = false,
    /** Optional user-visible label for extra moments (energizer quick wins). */
    val label: String? = null,
) {
    val isOpen: Boolean get() = status == Status.PLANNED
    /** Physical activity that counts for spacing and for breaking up sitting. A logged breather does not. */
    val isActive: Boolean get() = (kind == Kind.MOVEMENT || kind == Kind.WALK) && !isBreather
    val isBreather: Boolean get() = role == Role.EXTRA && bonus
    val caffeinated: Boolean get() = kind == Kind.COFFEE || (kind == Kind.TEA && tea?.caffeinated == true)

    /** When it happened, or when it is planned. */
    val at: LocalDateTime? get() = if (status == Status.DONE) doneAt ?: time else time
    val end: LocalDateTime? get() = at?.plusMinutes(durationMin.toLong())

    /** A stable key for learning: the role plus its ordinal. */
    val slotKey: String get() = if (ordinal > 0) "${role.name}_$ordinal" else role.name
}

@Serializable
data class DayPlan(
    val date: LocalDate,
    val dayType: DayType,
    val anchors: Anchors,
    val targets: Targets,
    val rules: Rules,
    val moments: List<Moment>,
    val busy: List<BusyPeriod> = emptyList(),
    val sleep: SleepQuality? = null,
    /** How you slept on the 5-point scale of the morning question (1 = beroerd … 5 = heerlijk), if you told. */
    val sleepScore: Int? = null,
    /** When you went to bed the night before, if you told; with the wake time it gives the hours of sleep. */
    val lastBed: LocalDateTime? = null,
    val checkedIn: Boolean = false,
    val generatedAt: LocalDateTime,
    val seed: Long,
    /** Learned shifts in minutes per slot key, accepted by the user, applied to ideal times. */
    val offsets: Map<String, Int> = emptyMap(),
    /** Bumped by every change, so screens and the tablet can tell versions apart. */
    val revision: Int = 0,
) {
    fun moment(id: String): Moment? = moments.firstOrNull { it.id == id }
    fun replace(m: Moment): DayPlan = copy(moments = moments.map { if (it.id == m.id) m else it })
    /** Minutes of sleep last night, when the bedtime is known. */
    val sleepMinutes: Long? get() = lastBed?.let { minutesBetween(it, anchors.wake) }?.takeIf { it in 60..(18 * 60) }
    val timed: List<Moment> get() = moments.filter { it.at != null }.sortedBy { it.at }
}
