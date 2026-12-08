@file:UseSerializers(LocalTimeSerializer::class, LocalDateSerializer::class)

package nl.constantdynamics.powerbooster.planner

import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/** What happened with one moment on one day. The basis for learning. */
@Serializable
data class LogEntry(
    val date: LocalDate,
    val weekday: Int,
    val dayType: DayType,
    val slot: String,
    val kind: Kind,
    val planned: LocalTime? = null,
    val outcome: Status,
    val actual: LocalTime? = null,
    val choice: String? = null,
)

enum class ProposalReason { LATER_HABIT, EARLIER_HABIT, OFTEN_SKIPPED }

/** A suggestion in plain words: "You often skip … on Tuesday at 10:30. Shall I move it to 11:15?" */
@Serializable
data class Proposal(
    /** "<slot>@<weekday>" or "<slot>@<DAYTYPE>". */
    val key: String,
    val slot: String,
    val kind: Kind,
    val weekday: Int? = null,
    val dayType: DayType? = null,
    val shiftMin: Int,
    val reason: ProposalReason,
    val from: LocalTime,
    val to: LocalTime,
    val evidence: Int,
)

/** How to try again with a moment that keeps being skipped. */
enum class NudgeStrategy { DEFAULT, OTHER_TIME, SMALLER, HABIT_LINK, OTHER_TONE }

object Learner {
    private const val WEEKS = 6

    /** Turns accepted shifts into offsets for one date: weekday-specific before day-type-wide. */
    fun offsetsFor(date: LocalDate, dayType: DayType, accepted: Map<String, Int>): Map<String, Int> {
        val out = HashMap<String, Int>()
        for ((key, minutes) in accepted) {
            val (slot, scope) = key.split("@").let { it[0] to it.getOrElse(1) { "" } }
            if (scope == dayType.name && slot !in out) out[slot] = minutes
        }
        for ((key, minutes) in accepted) {
            val (slot, scope) = key.split("@").let { it[0] to it.getOrElse(1) { "" } }
            if (scope == date.dayOfWeek.value.toString()) out[slot] = minutes
        }
        return out
    }

    /**
     * Proposals from the last weeks. More data allows bigger steps (15 minutes at first, up to 30); each proposal
     * shifts gradually from where the moment is now. Health rules still apply after any shift: the planner enforces them.
     */
    fun proposals(
        log: List<LogEntry>,
        today: LocalDate,
        accepted: Map<String, Int>,
        declined: Set<String>,
    ): List<Proposal> {
        val recent = log.filter { ChronoUnit.DAYS.between(it.date, today) in 1..(WEEKS * 7L) && it.planned != null }
        val out = ArrayList<Proposal>()
        for ((group, entries) in recent.groupBy { it.slot to it.weekday }) {
            val (slot, weekday) = group
            val key = "$slot@$weekday"
            if (key in declined || entries.size < 3) continue
            val last = entries.sortedByDescending { it.date }.take(4)
            val kind = last.first().kind
            if (kind == Kind.COFFEE) continue // coffee times stay stable on purpose
            val current = accepted[key] ?: 0
            val planned = last.first().planned!!
            val skipped = last.count { it.outcome == Status.SKIPPED || it.outcome == Status.MISSED }
            val step = if (entries.size >= 6) 30 else 15
            if (skipped >= 3) {
                val shift = (current + 45).coerceAtMost(90)
                if (shift != current) out += Proposal(key, slot, kind, weekday = weekday, shiftMin = shift,
                    reason = ProposalReason.OFTEN_SKIPPED, from = planned, to = planned.plusMinutes((shift - current).toLong()), evidence = skipped)
                continue
            }
            val deltas = last.filter { it.outcome == Status.DONE && it.actual != null }
                .map { ChronoUnit.MINUTES.between(it.planned, it.actual).toInt() }
                .filter { abs(it) <= 180 }
            if (deltas.size < 3) continue
            val median = deltas.sorted()[deltas.size / 2]
            if (abs(median) < 15 || deltas.any { (it > 0) != (median > 0) }) continue
            val move = (median.coerceIn(-step, step) / 15.0).roundToInt() * 15
            if (move == 0) continue
            val shift = (current + move).coerceIn(-120, 120)
            out += Proposal(key, slot, kind, weekday = weekday, shiftMin = shift,
                reason = if (move > 0) ProposalReason.LATER_HABIT else ProposalReason.EARLIER_HABIT,
                from = planned, to = planned.plusMinutes(move.toLong()), evidence = deltas.size)
        }
        return out.sortedByDescending { it.evidence }.take(3)
    }

    /** How often each option was chosen recently, so favourite forms come first (with variety kept by the options). */
    fun optionCounts(log: List<LogEntry>, today: LocalDate): Map<String, Int> =
        log.filter { ChronoUnit.DAYS.between(it.date, today) in 0..28L && it.choice != null }
            .groupingBy { it.choice!! }.eachCount()

    /**
     * After repeated skips of the same moment on the same weekday, try something else: another time first, then a
     * smaller version, then linking it to an existing habit, then another tone.
     */
    fun strategy(log: List<LogEntry>, slot: String, weekday: Int): NudgeStrategy {
        val streak = log.filter { it.slot == slot && it.weekday == weekday }
            .sortedByDescending { it.date }
            .takeWhile { it.outcome == Status.SKIPPED || it.outcome == Status.MISSED }
            .size
        return when {
            streak < 2 -> NudgeStrategy.DEFAULT
            streak == 2 -> NudgeStrategy.OTHER_TIME
            streak == 3 -> NudgeStrategy.SMALLER
            streak == 4 -> NudgeStrategy.HABIT_LINK
            else -> NudgeStrategy.OTHER_TONE
        }
    }

    /** One log line per moment of a finished day. */
    fun entries(plan: DayPlan): List<LogEntry> = plan.moments
        .filter { it.role != Role.MICRO_STANDUP && it.role != Role.EXTRA && !(it.isOpen && it.time == null) }
        .map { m ->
            LogEntry(
                date = plan.date, weekday = plan.date.dayOfWeek.value, dayType = plan.dayType, slot = m.slotKey,
                kind = m.kind, planned = (m.originalTime ?: m.time)?.toLocalTime(),
                outcome = if (m.status == Status.PLANNED) Status.MISSED else m.status,
                actual = if (m.status == Status.DONE) m.doneAt?.toLocalTime() else null, choice = m.choice,
            )
        }
}
