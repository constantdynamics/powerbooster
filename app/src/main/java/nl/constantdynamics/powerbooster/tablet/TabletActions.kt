package nl.constantdynamics.powerbooster.tablet

import nl.constantdynamics.powerbooster.planner.Choices
import nl.constantdynamics.powerbooster.planner.DayPlan
import nl.constantdynamics.powerbooster.planner.ExerciseLibrary
import nl.constantdynamics.powerbooster.planner.ExercisePrefs
import nl.constantdynamics.powerbooster.planner.Planner
import nl.constantdynamics.powerbooster.planner.Status
import java.time.LocalDateTime
import java.time.LocalTime

/** What a tap on the tablet does to the plan: the same as the same tap in the app. Stale taps change nothing. */
object TabletActions {

    /** [wake] gives the plan as if the day had started at another time (see Repository.wakeDraft). */
    fun apply(
        plan: DayPlan, a: TabletAction, now: LocalDateTime, library: ExerciseLibrary, prefs: ExercisePrefs,
        wake: (DayPlan, LocalTime) -> DayPlan = { p, _ -> p },
    ): DayPlan {
        if (a.date != plan.date.toString()) return plan
        if (a.type == "wake") {
            val t = a.time?.let { runCatching { LocalTime.parse(it) }.getOrNull() }?.withSecond(0)?.withNano(0) ?: return plan
            // Waking up lies in the past, and an unchanged time changes nothing.
            if (plan.date.atTime(t) > now || t == plan.anchors.wake.toLocalTime()) return plan
            return wake(plan, t)
        }
        val m = plan.moment(a.momentId) ?: return plan
        return when (a.type) {
            "done" -> if (m.isOpen) Planner.markDone(plan, m.id, now) else plan
            "undo" -> if (m.status == Status.DONE) Planner.undoDone(plan, m.id, now) else plan
            "later" -> if (m.isOpen && a.minutes in 1..240) Planner.snooze(plan, m.id, a.minutes, now) else plan
            "choose" -> {
                if (!m.isOpen) return plan
                val choice = Choices.forMoment(plan, m.id, library, prefs, now).firstOrNull { it.id == a.choiceId }
                if (choice != null) Choices.applyToMoment(plan, m.id, choice, now) else Planner.markDone(plan, m.id, now)
            }
            else -> plan
        }
    }
}
