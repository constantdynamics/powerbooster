package nl.constantdynamics.powerbooster.planner

import java.time.LocalDateTime
import java.time.LocalTime

/**
 * The morning question "Hoe heb je geslapen?", answered with one tap on a 5-point scale. The moment of the tap is
 * the time you got up; the kind of day follows the settings. The question waits quietly from an hour before the
 * planned wake time, pops up at the wake time, and after three hours without an answer the day starts by itself
 * at the planned time, without a sleep score.
 */
object Morning {
    /** The question is in the notification list this long before the planned wake time, without a pop-up. */
    const val QUIET_BEFORE_MIN = 60L
    /** Without an answer, the day starts by itself this long after the planned wake time. */
    const val AUTO_AFTER_MIN = 180L
    /** The time you got up is the time of the tap, rounded to this many minutes. */
    const val ROUND_MIN = 5

    /** 1 = beroerd … 5 = heerlijk. */
    val SCORES = 1..5

    enum class Stage { QUIET, POPUP }

    /** What the planner needs from the score: 1–2 is a bad night, 3 okay, 4–5 good. */
    fun quality(score: Int): SleepQuality = when {
        score <= 2 -> SleepQuality.BAD
        score == 3 -> SleepQuality.OKAY
        else -> SleepQuality.GOOD
    }

    /** A first guess from the hours of sleep, in line with [Planner.sleepFromMinutes]. */
    fun scoreFromMinutes(minutes: Long): Int = when {
        minutes < 5 * 60 -> 1
        minutes < 6 * 60 -> 2
        minutes < 7 * 60 -> 3
        minutes < 8 * 60 -> 4
        else -> 5
    }

    /** The time you got up when answering at [now]: [now] rounded to 5 minutes, on the plan's own day. */
    fun wakeAt(plan: DayPlan, now: LocalDateTime): LocalTime {
        val rounded = now.roundTo(ROUND_MIN)
        return if (rounded.toLocalDate() == plan.date) rounded.toLocalTime() else plan.anchors.wake.toLocalTime()
    }

    /** The end of the morning: after this the question is gone and the day has started by itself. */
    fun deadline(plan: DayPlan): LocalDateTime = plan.anchors.wake.plusMinutes(AUTO_AFTER_MIN)

    /** Whether the question is still open at [now]. */
    fun asking(plan: DayPlan, now: LocalDateTime): Boolean = !plan.checkedIn && now < deadline(plan)

    /** Starts the day at the planned wake time when the question was not answered in time. */
    fun autoStart(plan: DayPlan, now: LocalDateTime): DayPlan =
        if (!plan.checkedIn && now >= deadline(plan)) Planner.checkIn(plan, null, null) else plan

    /**
     * When the next morning notification is due, and in which form: today's while the question is open, otherwise
     * tomorrow's, starting at [tomorrowWake].
     */
    fun next(plan: DayPlan, tomorrowWake: LocalDateTime, now: LocalDateTime): Pair<LocalDateTime, Stage>? {
        val times = buildList {
            if (!plan.checkedIn) {
                add(plan.anchors.wake.minusMinutes(QUIET_BEFORE_MIN) to Stage.QUIET)
                add(plan.anchors.wake to Stage.POPUP)
            }
            add(tomorrowWake.minusMinutes(QUIET_BEFORE_MIN) to Stage.QUIET)
            add(tomorrowWake to Stage.POPUP)
        }
        return times.filter { it.first > now }.minByOrNull { it.first }
    }
}
