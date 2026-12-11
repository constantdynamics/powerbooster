package nl.constantdynamics.powerbooster.tablet

import nl.constantdynamics.powerbooster.planner.Choice
import nl.constantdynamics.powerbooster.planner.ChoiceType
import nl.constantdynamics.powerbooster.planner.Choices
import nl.constantdynamics.powerbooster.planner.DayPlan
import nl.constantdynamics.powerbooster.planner.ExerciseLibrary
import nl.constantdynamics.powerbooster.planner.ExercisePrefs
import nl.constantdynamics.powerbooster.planner.Kind
import nl.constantdynamics.powerbooster.planner.Moment
import nl.constantdynamics.powerbooster.planner.Progress
import nl.constantdynamics.powerbooster.planner.Role
import nl.constantdynamics.powerbooster.planner.Status
import nl.constantdynamics.powerbooster.ui.common.Texts
import nl.constantdynamics.powerbooster.ui.exercise.Films
import java.time.LocalDateTime

/** The day as Tep shows it, built from the plan with the same words as the app. */
object Snapshot {
    /** Options are worked out for this many coming moments (the tablet offers "Andere optie" there). */
    private const val CHOICES_FOR = 4

    fun of(
        plan: DayPlan, texts: Texts, library: ExerciseLibrary, prefs: ExercisePrefs, now: LocalDateTime,
        lead: Int, weekPercent: Int?, films: Set<String> = emptySet(),
    ): TabletDay {
        val upcoming = plan.moments.filter { it.isOpen && it.time != null }.sortedBy { it.time }.take(CHOICES_FOR).map { it.id }.toSet()
        val moments = plan.moments
            .filter { it.at != null && it.role != Role.MICRO_STANDUP || it.role == Role.MICRO_STANDUP && it.isOpen && it.time != null }
            .sortedBy { it.at }
            .map { m ->
                TabletMoment(
                    id = m.id,
                    kind = m.kind.name.lowercase(),
                    icon = icon(m),
                    title = texts.title(m, plan),
                    sub = texts.subtitle(m),
                    why = if (m.isOpen) texts.why(m, plan) else "",
                    time = m.at?.toString(),
                    end = m.end?.toString(),
                    status = when (m.status) {
                        Status.PLANNED -> "open"; Status.DONE -> "done"; Status.SKIPPED -> "skipped"; Status.MISSED -> "missed"
                    },
                    doneAt = m.doneAt?.toString(),
                    bonus = m.bonus,
                    steps = if (m.isOpen) library[m.exerciseId]?.steps.orEmpty() else emptyList(),
                    choices = if (m.id in upcoming) Choices.forMoment(plan, m.id, library, prefs, now)
                        .filter { it.type != ChoiceType.PLANNED }
                        .map { c -> TabletChoice(c.id, texts.choice(c), texts.countsAs(c).orEmpty(), choiceIcon(c, m.kind)) }
                    else emptyList(),
                    film = m.exerciseId?.takeIf { m.isOpen && m.kind == Kind.MOVEMENT && it in films }?.let { Films.tepUrl(it) },
                )
            }
        val p = Progress.of(plan)
        val counts = Kind.entries.mapNotNull { k ->
            val c = p.of(k)
            if (c.target <= 0 && c.done <= 0) return@mapNotNull null
            if (k == Kind.WATER) TabletCount("water", texts.category(k), c.done, c.target, "ml")
            else TabletCount(k.name.lowercase(), texts.category(k), c.done, c.target)
        }
        return TabletDay(
            date = plan.date.toString(),
            title = texts.dateTitle(plan.date),
            dayType = texts.dayType(plan.dayType),
            wake = plan.anchors.wake.toString(),
            bed = plan.anchors.bed.toString(),
            lead = lead,
            grace = plan.rules.missGraceMin,
            checkedIn = plan.checkedIn,
            moments = moments,
            progress = counts,
            week = weekPercent,
        )
    }

    fun icon(m: Moment): String = if (m.role == Role.MICRO_STANDUP) "sneaker-move" else kindIcon(m.kind)

    fun kindIcon(k: Kind): String = when (k) {
        Kind.COFFEE -> "coffee"; Kind.WATER -> "drop"; Kind.TEA -> "plant"
        Kind.MOVEMENT -> "person-simple-run"; Kind.WALK -> "person-simple-walk"
    }

    private fun choiceIcon(c: Choice, kind: Kind): String = when (c.type) {
        ChoiceType.OUTSIDE -> "sun"
        ChoiceType.BREATHING -> "flower-lotus"
        ChoiceType.EYES -> "eye"
        ChoiceType.STAIRS -> "sneaker-move"
        ChoiceType.KIDS -> "baby"
        ChoiceType.WATER_SHOULDERS -> "drop"
        else -> kindIcon(c.countsAs ?: kind)
    }
}
