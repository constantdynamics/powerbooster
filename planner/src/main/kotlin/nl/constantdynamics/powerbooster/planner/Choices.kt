package nl.constantdynamics.powerbooster.planner

import java.time.LocalDateTime

/** What an option is; the app turns this into words and an icon. */
enum class ChoiceType {
    PLANNED,
    EXERCISE,          // another exercise
    WALK_SHORT,        // 5 minutes of walking
    WATER_SHOULDERS,   // a glass of cold water plus a shoulder exercise
    STAIRS,            // up and down the stairs
    WATER,             // a glass of water
    WATER_LEMON,       // sparkling water with lemon
    HERBAL_TEA,
    GREEN_TEA,
    BLACK_TEA,
    ROOIBOS,
    OUTSIDE,           // two minutes outside in daylight
    BREATHING,         // a breathing exercise
    EYES,              // an eye exercise
    KIDS,              // an activity together with the children (papadag)
}

/**
 * One option for a moment or an energizer. [countsAs] is the category it counts towards; [waterMl] and [movement]
 * are extra contributions on top of that.
 */
data class Choice(
    val id: String,
    val type: ChoiceType,
    val countsAs: Kind?,
    val minutes: Int = 0,
    val exerciseId: String? = null,
    val waterMl: Int = 0,
    val movement: Int = 0,
    val tea: TeaType? = null,
)

enum class EnergyNeed { MENTAL, PHYSICAL, HYDRATION }

object Choices {

    /**
     * Two or three options for a moment. The planned one comes first (the healthy default costs the least effort);
     * the alternatives favour categories that are behind today and forms the user picks often, while still varying.
     */
    fun forMoment(
        plan: DayPlan,
        id: String,
        library: ExerciseLibrary,
        prefs: ExercisePrefs,
        now: LocalDateTime,
        picked: Map<String, Int> = emptyMap(),
    ): List<Choice> {
        val m = plan.moment(id) ?: return emptyList()
        val progress = Progress.of(plan)
        val office = plan.dayType == DayType.OFFICE
        val papa = plan.dayType == DayType.PAPA
        val outsideOk = canGoOutside(plan, now)
        val caffeineOk = now <= plan.anchors.caffeineLimit
        val picker = ExercisePicker(library, prefs)
        val seed = plan.seed * 13 + id.hashCode()
        val kids = if (papa) picker.withKids(seed, 1, setOfNotNull(m.exerciseId)).firstOrNull()
            ?.let { Choice("kids:${it.id}", ChoiceType.KIDS, Kind.MOVEMENT, minutes = it.durationMin, exerciseId = it.id) } else null
        val planned = Choice("planned", ChoiceType.PLANNED, m.kind, minutes = m.durationMin, exerciseId = m.exerciseId,
            waterMl = 0, tea = m.tea)
        val glass = plan.rules.glassMl

        val alternatives: List<Choice> = when (m.kind) {
            Kind.MOVEMENT -> {
                val shoulder = picker.quick(seed, 1, setOfNotNull(m.exerciseId), office, setOf(ExerciseCategory.NECK_SHOULDERS)).firstOrNull()
                val other = picker.quick(seed + 1, 1, setOfNotNull(m.exerciseId, shoulder?.id), office,
                    ExerciseCategory.entries.filter { it != ExerciseCategory.BREATH_EYES && it != library[m.exerciseId]?.category }.toSet()).firstOrNull()
                listOfNotNull(
                    kids,
                    if (outsideOk) Choice("walk5", ChoiceType.WALK_SHORT, Kind.MOVEMENT, minutes = 5) else null,
                    shoulder?.let { Choice("water-shoulders", ChoiceType.WATER_SHOULDERS, Kind.MOVEMENT, minutes = it.durationMin, exerciseId = it.id, waterMl = glass) },
                    other?.let { Choice("exercise:${it.id}", ChoiceType.EXERCISE, Kind.MOVEMENT, minutes = it.durationMin, exerciseId = it.id) },
                    if (!office) Choice("stairs", ChoiceType.STAIRS, Kind.MOVEMENT, minutes = 3) else null,
                )
            }
            Kind.WALK -> if (outsideOk) listOf(
                Choice("walk5", ChoiceType.WALK_SHORT, Kind.WALK, minutes = 5),
                Choice("stairs", ChoiceType.STAIRS, Kind.WALK, minutes = 5),
                Choice("outside", ChoiceType.OUTSIDE, Kind.WALK, minutes = 5),
            ) else listOfNotNull(
                // Not outside yet: something to do indoors instead.
                kids?.copy(countsAs = Kind.WALK),
                Choice("stairs", ChoiceType.STAIRS, Kind.WALK, minutes = 5),
            )
            Kind.WATER -> listOfNotNull(
                Choice("water-lemon", ChoiceType.WATER_LEMON, Kind.WATER, waterMl = 0),
                Choice("herbal", ChoiceType.HERBAL_TEA, Kind.WATER, tea = TeaType.HERBAL),
                picker.quick(seed, 1, emptySet(), office, setOf(ExerciseCategory.NECK_SHOULDERS, ExerciseCategory.MOBILITY)).firstOrNull()?.let {
                    Choice("water-shoulders", ChoiceType.WATER_SHOULDERS, Kind.WATER, minutes = it.durationMin, exerciseId = it.id, movement = 1)
                },
            )
            Kind.TEA -> listOfNotNull(
                if (caffeineOk && m.tea != TeaType.GREEN) Choice("green", ChoiceType.GREEN_TEA, Kind.TEA, tea = TeaType.GREEN) else null,
                if (caffeineOk && m.tea != TeaType.BLACK) Choice("black", ChoiceType.BLACK_TEA, Kind.TEA, tea = TeaType.BLACK) else null,
                if (m.tea != TeaType.ROOIBOS) Choice("rooibos", ChoiceType.ROOIBOS, Kind.TEA, tea = TeaType.ROOIBOS) else null,
                if (m.tea != TeaType.HERBAL) Choice("herbal", ChoiceType.HERBAL_TEA, Kind.TEA, tea = TeaType.HERBAL) else null,
                Choice("water", ChoiceType.WATER, Kind.WATER),
            )
            Kind.COFFEE -> listOfNotNull(
                if (caffeineOk) Choice("green", ChoiceType.GREEN_TEA, Kind.TEA, tea = TeaType.GREEN) else null,
                Choice("rooibos", ChoiceType.ROOIBOS, Kind.TEA, tea = TeaType.ROOIBOS),
                if (outsideOk) Choice("water-outside", ChoiceType.OUTSIDE, Kind.WATER, minutes = 2)
                else Choice("water", ChoiceType.WATER, Kind.WATER),
            )
        }

        fun benefit(c: Choice): Float {
            var b = 0f
            c.countsAs?.let { b += progress.lag(it) }
            if (c.waterMl > 0) b += progress.lag(Kind.WATER)
            if (c.movement > 0) b += progress.lag(Kind.MOVEMENT)
            b += (picked[c.id] ?: 0).coerceAtMost(5) * 0.05f
            return b
        }
        // Variety: the alternative picked most often moves down one place once it dominates.
        val ranked = alternatives.sortedByDescending { benefit(it) }.toMutableList()
        val top = ranked.firstOrNull()
        if (top != null && (picked[top.id] ?: 0) >= 3 && ranked.size > 1) { ranked.removeAt(0); ranked.add(1, top) }
        // On a papadag something with the children is always one of the options.
        val kidsOption = ranked.firstOrNull { it.type == ChoiceType.KIDS }
        if (kidsOption != null && ranked.indexOf(kidsOption) > 1) { ranked.remove(kidsOption); ranked.add(1, kidsOption) }
        return listOf(planned) + ranked.take(2)
    }

    /**
     * Three quick wins of 1 to 3 minutes for "I could use an energizer". What has not happened yet today comes first.
     * Never caffeine after the caffeine limit.
     */
    fun energizer(
        need: EnergyNeed,
        plan: DayPlan,
        now: LocalDateTime,
        library: ExerciseLibrary,
        prefs: ExercisePrefs,
    ): List<Choice> {
        val progress = Progress.of(plan)
        val office = plan.dayType == DayType.OFFICE
        val picker = ExercisePicker(library, prefs)
        val seed = now.toLocalDate().toEpochDay() * 101 + now.hour * 7 + now.minute / 15
        val doneToday = plan.moments.filter { it.status == Status.DONE }.mapNotNull { it.exerciseId }.toSet()
        val daylight = now.hour in 7..19 && canGoOutside(plan, now)
        return when (need) {
            EnergyNeed.MENTAL -> {
                val breath = library.all.filter { it.category == ExerciseCategory.BREATH_EYES && it.id !in prefs.excluded }
                val breathing = breath.filter { it.bodyPart.contains("adem", ignoreCase = true) }.sortedBy { (it.id.hashCode() + seed).mod(97) }.firstOrNull()
                val eyes = breath.filter { it.bodyPart.contains("og", ignoreCase = true) }.sortedBy { (it.id.hashCode() + seed).mod(89) }.firstOrNull()
                val outside = if (daylight) Choice("outside", ChoiceType.OUTSIDE, null, minutes = 2) else null
                val list = listOfNotNull(
                    breathing?.let { Choice("exercise:${it.id}", ChoiceType.BREATHING, null, minutes = it.durationMin, exerciseId = it.id) },
                    outside,
                    eyes?.let { Choice("exercise:${it.id}", ChoiceType.EYES, null, minutes = it.durationMin, exerciseId = it.id) },
                    Choice("water", ChoiceType.WATER, Kind.WATER, waterMl = 0),
                )
                // No walk yet today: daylight first.
                (if (progress.walks.done == 0 && outside != null) listOf(outside) + (list - outside) else list).take(3)
            }
            EnergyNeed.PHYSICAL -> {
                val quick = picker.quick(seed, 3, doneToday, office,
                    ExerciseCategory.entries.filter { it != ExerciseCategory.BREATH_EYES }.toSet())
                val list = quick.map { Choice("exercise:${it.id}", ChoiceType.EXERCISE, Kind.MOVEMENT, minutes = it.durationMin, exerciseId = it.id) }
                val withStairs = if (!office && list.size >= 3) list.take(2) + Choice("stairs", ChoiceType.STAIRS, Kind.MOVEMENT, minutes = 2) else list
                // A papadag: something to do with the children comes first.
                val kids = if (plan.dayType == DayType.PAPA) picker.withKids(seed, 1, doneToday).firstOrNull() else null
                if (kids != null) (listOf(Choice("kids:${kids.id}", ChoiceType.KIDS, Kind.MOVEMENT, minutes = kids.durationMin, exerciseId = kids.id)) + withStairs).take(3)
                else withStairs
            }
            EnergyNeed.HYDRATION -> {
                val caffeineOk = now <= plan.anchors.caffeineLimit
                val tea = when {
                    caffeineOk && progress.tea.done < progress.tea.target -> Choice("green", ChoiceType.GREEN_TEA, Kind.TEA, tea = TeaType.GREEN)
                    now.hour >= 19 -> Choice("herbal", ChoiceType.HERBAL_TEA, Kind.TEA, tea = TeaType.HERBAL)
                    else -> Choice("rooibos", ChoiceType.ROOIBOS, Kind.TEA, tea = TeaType.ROOIBOS)
                }
                val list = listOf(
                    Choice("water", ChoiceType.WATER, Kind.WATER, minutes = 1),
                    Choice("water-lemon", ChoiceType.WATER_LEMON, Kind.WATER, minutes = 1),
                    tea.copy(minutes = 2),
                ).filter { it.tea?.caffeinated != true || caffeineOk }
                // Water target already reached: tea first, otherwise water first.
                if (progress.waterMl.reached) list.sortedBy { if (it.countsAs == Kind.TEA) 0 else 1 } else list
            }
        }
    }

    /** False before the day's outdoor time (on a papadag: before the afternoon). */
    fun canGoOutside(plan: DayPlan, now: LocalDateTime): Boolean = plan.anchors.outdoorFrom?.let { now >= it } ?: true

    /**
     * Applies a picked option (or quick win) for a planned moment: the moment is done, counted as the option says.
     */
    fun applyToMoment(plan: DayPlan, id: String, choice: Choice, at: LocalDateTime): DayPlan {
        val m = plan.moment(id) ?: return plan
        if (choice.type == ChoiceType.PLANNED) return Planner.markDone(plan, id, at)
        val glass = plan.rules.glassMl
        val asKind = choice.countsAs ?: m.kind
        val amount = when (asKind) {
            Kind.WATER -> if (m.kind == Kind.WATER) m.amountMl else glass
            Kind.TEA -> glass
            else -> m.amountMl
        }
        return Planner.markDone(plan, id, at, choice = choice.id, extraWaterMl = choice.waterMl,
            extraMovement = choice.movement, amountMl = amount, asKind = asKind)
    }

    /** Adds a quick win from the energizer as something done now. */
    fun applyEnergizer(plan: DayPlan, choice: Choice, at: LocalDateTime, label: String): DayPlan {
        val glass = plan.rules.glassMl
        return when (choice.countsAs) {
            Kind.WATER -> Planner.addExtra(plan, Kind.WATER, at, label, amountMl = glass)
            Kind.TEA -> Planner.addExtra(plan, Kind.TEA, at, label, amountMl = glass)
            Kind.MOVEMENT -> Planner.addExtra(plan, Kind.MOVEMENT, at, label, durationMin = choice.minutes, exerciseId = choice.exerciseId)
            Kind.WALK -> Planner.addExtra(plan, Kind.WALK, at, label, durationMin = choice.minutes)
            Kind.COFFEE -> plan // never offered
            // A breather, an eye exercise or a moment outside: logged, counts towards no target.
            null -> Planner.addExtra(plan, Kind.MOVEMENT, at, label, durationMin = choice.minutes, exerciseId = choice.exerciseId, bonus = true)
        }
    }
}
