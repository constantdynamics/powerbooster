package nl.constantdynamics.powerbooster.ui.common

import android.content.res.Resources
import nl.constantdynamics.powerbooster.R
import nl.constantdynamics.powerbooster.planner.Choice
import nl.constantdynamics.powerbooster.planner.ChoiceType
import nl.constantdynamics.powerbooster.planner.DayPlan
import nl.constantdynamics.powerbooster.planner.DayType
import nl.constantdynamics.powerbooster.planner.Equipment
import nl.constantdynamics.powerbooster.planner.ExerciseCategory
import nl.constantdynamics.powerbooster.planner.ExerciseLibrary
import nl.constantdynamics.powerbooster.planner.Fix
import nl.constantdynamics.powerbooster.planner.Intensity
import nl.constantdynamics.powerbooster.planner.Kind
import nl.constantdynamics.powerbooster.planner.Moment
import nl.constantdynamics.powerbooster.planner.Progress
import nl.constantdynamics.powerbooster.planner.Role
import nl.constantdynamics.powerbooster.planner.Status
import nl.constantdynamics.powerbooster.planner.TeaType
import nl.constantdynamics.powerbooster.planner.Unplaced
import nl.constantdynamics.powerbooster.planner.Warning
import nl.constantdynamics.powerbooster.planner.WarningCode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

private val HM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val NL = Locale.forLanguageTag("nl-NL")

/** Times are only ever turned into text here, from java.time values. */
fun hm(t: LocalDateTime): String = t.format(HM)
fun hm(t: LocalTime): String = t.format(HM)

/** 1500 → "1,5" */
fun liters(ml: Int): String = String.format(NL, "%.1f", ml / 1000.0)

fun kindDrawable(kind: Kind): Int = when (kind) {
    Kind.COFFEE -> R.drawable.ph_coffee
    Kind.WATER -> R.drawable.ph_drop
    Kind.TEA -> R.drawable.ph_plant
    Kind.MOVEMENT -> R.drawable.ph_person_simple_run
    Kind.WALK -> R.drawable.ph_person_simple_walk
}

/** All user-visible words about plans, from string resources. Used by screens, notifications and the widget. */
class Texts(private val res: Resources, private val library: ExerciseLibrary) {

    fun s(id: Int, vararg args: Any): String = res.getString(id, *args)

    fun category(kind: Kind): String = s(when (kind) {
        Kind.COFFEE -> R.string.cat_coffee; Kind.WATER -> R.string.cat_water; Kind.TEA -> R.string.cat_tea
        Kind.MOVEMENT -> R.string.cat_movement; Kind.WALK -> R.string.cat_walk
    })

    fun dayType(t: DayType): String = s(when (t) {
        DayType.OFFICE -> R.string.daytype_office; DayType.HOME -> R.string.daytype_home; DayType.WEEKEND -> R.string.daytype_weekend
        DayType.PAPA -> R.string.daytype_papa
    })

    fun dayTypeShort(t: DayType): String = s(when (t) {
        DayType.OFFICE -> R.string.daytype_office_short; DayType.HOME -> R.string.daytype_home_short; DayType.WEEKEND -> R.string.daytype_weekend_short
        DayType.PAPA -> R.string.daytype_papa_short
    })

    fun weekdayShort(iso: Int): String = res.getStringArray(R.array.weekday_short)[iso - 1]
    fun weekdayLong(iso: Int): String = res.getStringArray(R.array.weekday_long)[iso - 1]

    fun dateTitle(d: LocalDate): String =
        s(R.string.date_title, res.getStringArray(R.array.weekday_title)[d.dayOfWeek.value - 1], d.dayOfMonth, res.getStringArray(R.array.month_long)[d.monthValue - 1])

    fun teaTitle(t: TeaType?): String = s(when (t) {
        TeaType.GREEN -> R.string.title_tea_green; TeaType.BLACK -> R.string.title_tea_black
        TeaType.ROOIBOS -> R.string.title_tea_rooibos; TeaType.HERBAL -> R.string.title_tea_herbal; null -> R.string.title_tea
    })

    fun title(m: Moment, plan: DayPlan? = null): String {
        val picked = m.choice
        if (m.status == Status.DONE && picked != null) return choiceById(picked)
        m.label?.takeIf { it.isNotBlank() }?.let { return it }
        return when (m.role) {
            Role.WATER_WAKE -> s(R.string.title_water_wake)
            Role.WATER_LUNCH -> s(R.string.title_water_lunch)
            Role.WATER_DINNER -> s(R.string.title_water_dinner)
            Role.WATER_AFTER_WALK -> s(R.string.title_water_after_walk)
            Role.WATER_REGULAR -> s(if (m.cold) R.string.title_water_cold else R.string.title_water)
            Role.COFFEE -> when {
                m.kind == Kind.TEA && m.tea == TeaType.ROOIBOS -> s(R.string.title_coffee_as_tea)
                m.kind == Kind.TEA -> teaTitle(m.tea)
                (plan?.targets?.coffee ?: 2) > 1 -> s(R.string.title_coffee_n, m.ordinal)
                else -> s(R.string.title_coffee)
            }
            Role.TEA -> teaTitle(m.tea)
            Role.MOVE_MORNING, Role.MOVE_DIP, Role.MOVE_EXTRA ->
                library[m.exerciseId]?.name ?: s(if (m.smaller) R.string.title_stretch_short else if (m.offersChoice) R.string.title_choose_movement else R.string.title_movement)
            Role.MICRO_STANDUP -> s(R.string.title_micro)
            Role.WALK_LUNCH -> s(if (m.smaller) R.string.title_walk_short else R.string.title_walk_lunch)
            Role.WALK_MORNING -> s(if (m.smaller) R.string.title_walk_short else R.string.title_walk_morning)
            Role.WALK_DAYLIGHT -> s(R.string.title_walk_daylight)
            Role.WALK_EXTRA -> s(if (m.smaller) R.string.title_walk_short else R.string.title_walk)
            Role.EXTRA -> when (m.kind) {
                Kind.WATER -> s(R.string.title_water)
                Kind.TEA -> teaTitle(m.tea)
                Kind.COFFEE -> s(R.string.title_coffee)
                Kind.MOVEMENT -> library[m.exerciseId]?.name ?: s(R.string.title_movement)
                Kind.WALK -> s(R.string.title_walk)
            }
        }
    }

    fun minutes(n: Int): String = if (n == 1) s(R.string.minute_1) else s(R.string.minutes_n, n)
    /** "7 u 30 min" */
    fun hoursMinutes(minutes: Long): String = s(R.string.hours_minutes, (minutes / 60).toInt(), (minutes % 60).toInt())

    fun subtitle(m: Moment): String {
        val parts = ArrayList<String>()
        when (m.kind) {
            Kind.WATER -> parts += s(R.string.amount_ml, m.amountMl)
            Kind.COFFEE -> { parts += s(R.string.amount_cup); parts += s(R.string.sub_caffeine) }
            Kind.TEA -> { if (m.amountMl > 0) parts += s(R.string.amount_ml, m.amountMl); parts += s(if (m.caffeinated) R.string.sub_caffeine else R.string.sub_decaf) }
            Kind.MOVEMENT -> {
                val ex = library[m.exerciseId]
                if (m.durationMin > 0) parts += minutes(m.durationMin)
                if (ex != null && ex.reps != null) parts += s(if (ex.perSide) R.string.reps_per_side else R.string.reps_n, ex.reps!!)
            }
            Kind.WALK -> { if (m.durationMin > 0) parts += minutes(m.durationMin); parts += s(R.string.sub_outside) }
        }
        if (m.standUp) parts += s(R.string.sub_standup)
        if (m.bonus && m.role != Role.EXTRA) parts += s(R.string.sub_bonus)
        return parts.joinToString(" · ")
    }

    fun why(m: Moment, plan: DayPlan): String {
        val limit = hm(plan.anchors.caffeineLimit)
        val r = plan.rules
        val parts = ArrayList<String>()
        when (m.role) {
            Role.WATER_WAKE -> parts += s(R.string.why_water_wake)
            Role.WATER_LUNCH, Role.WATER_DINNER -> parts += s(R.string.why_water_meal)
            Role.WATER_AFTER_WALK -> parts += s(R.string.why_water_after_walk)
            Role.WATER_REGULAR -> parts += s(R.string.why_water_regular)
            Role.COFFEE -> parts += when {
                m.kind != Kind.COFFEE -> s(R.string.why_coffee_as_tea, limit)
                m.ordinal <= 1 -> s(R.string.why_coffee_1, r.firstCoffeeDelayMin)
                m.ordinal == 2 -> s(R.string.why_coffee_2, limit)
                else -> s(R.string.why_coffee_3, limit)
            }
            Role.TEA -> {
                parts += s(if (m.caffeinated) R.string.why_tea_caffeine else R.string.why_tea_decaf, limit)
                if (r.teaCountsAsFluid) parts += s(R.string.why_tea_counts)
            }
            Role.MOVE_MORNING -> parts += s(if (library[m.exerciseId]?.kids == true) R.string.why_move_kids else R.string.why_move_morning)
            Role.MOVE_DIP -> parts += s(R.string.why_move_dip)
            Role.MOVE_EXTRA -> parts += s(if (plan.dayType == DayType.HOME) R.string.why_move_extra else R.string.why_move_extra_other)
            Role.MICRO_STANDUP -> parts += s(R.string.why_micro)
            Role.WALK_LUNCH -> parts += s(R.string.why_walk_lunch)
            Role.WALK_MORNING -> parts += s(R.string.why_walk_morning)
            Role.WALK_DAYLIGHT -> parts += s(R.string.why_walk_daylight)
            Role.WALK_EXTRA -> parts += s(R.string.why_walk_extra)
            Role.EXTRA -> parts += s(R.string.from_energizer)
        }
        plan.anchors.outdoorFrom?.let { if (m.kind == Kind.WALK && m.role != Role.EXTRA) parts += s(R.string.why_walk_outdoor_from, hm(it)) }
        if (m.kind == Kind.WATER) {
            val t = m.time
            if (t != null && t >= plan.anchors.bed.minusMinutes(r.lateWaterWindowMin.toLong())) parts += s(R.string.why_water_late)
            val p = Progress.of(plan)
            parts += s(R.string.why_water_progress, liters(p.waterMl.done), liters(p.waterMl.target))
        }
        if (m.standUp && m.role != Role.MICRO_STANDUP) parts += s(R.string.why_standup)
        if (m.smaller) parts += s(R.string.why_smaller)
        if (m.pinned) parts += s(R.string.pinned_by_you)
        if (m.shiftCount > 0 && m.originalTime != null) parts += s(R.string.shifted_from, hm(m.originalTime!!))
        return parts.joinToString(" ")
    }

    fun warning(w: Warning): String {
        val t = hm(w.time)
        val ref = w.ref?.let { hm(it) } ?: ""
        return s(when (w.code) {
            WarningCode.COFFEE_AFTER_LIMIT -> R.string.warn_coffee_after_limit
            WarningCode.COFFEE_TOO_CLOSE -> R.string.warn_coffee_too_close
            WarningCode.COFFEE_TOO_EARLY -> R.string.warn_coffee_too_early
            WarningCode.MOVEMENT_TOO_CLOSE -> R.string.warn_movement_close
            WarningCode.LATE_WATER_LARGE -> R.string.warn_late_water
            WarningCode.IN_BUSY -> R.string.warn_in_busy
            WarningCode.BEFORE_WAKE -> R.string.warn_before_wake
            WarningCode.AFTER_BED -> R.string.warn_after_bed
        }, t, ref)
    }

    fun fix(f: Fix, m: Moment?): String = when (f) {
        is Fix.MoveTo -> if (m?.kind == Kind.COFFEE) s(R.string.fix_coffee_at, hm(f.time)) else s(R.string.fix_move_to, hm(f.time))
        Fix.DecafTea -> s(R.string.fix_decaf)
        is Fix.Amount -> s(R.string.fix_amount, f.ml)
    }

    fun unplaced(m: Moment, plan: DayPlan): String? = when (m.unplaced) {
        Unplaced.AFTER_CAFFEINE_LIMIT -> s(R.string.unplaced_coffee, title(m, plan), hm(plan.anchors.caffeineLimit))
        Unplaced.NO_ROOM -> s(R.string.unplaced_other, title(m, plan))
        else -> null
    }

    fun choice(c: Choice): String = when (c.type) {
        ChoiceType.PLANNED -> s(R.string.choice_planned)
        ChoiceType.EXERCISE, ChoiceType.BREATHING, ChoiceType.EYES, ChoiceType.KIDS -> library[c.exerciseId]?.name ?: s(R.string.title_movement)
        ChoiceType.WATER_SHOULDERS -> s(R.string.choice_water_shoulders, (library[c.exerciseId]?.name ?: s(R.string.category_neck_shoulders)).lowerFirst())
        else -> choiceById(c.id)
    }

    fun choiceById(id: String): String = when {
        id.startsWith("exercise:") -> library[id.removePrefix("exercise:")]?.name ?: s(R.string.title_movement)
        id.startsWith("kids:") -> library[id.removePrefix("kids:")]?.name ?: s(R.string.title_movement)
        else -> s(when (id) {
            "walk5" -> R.string.choice_walk5
            "water-shoulders" -> R.string.title_water_cold
            "stairs" -> R.string.choice_stairs
            "water" -> R.string.choice_water
            "water-lemon" -> R.string.choice_water_lemon
            "herbal" -> R.string.choice_herbal
            "green" -> R.string.choice_green
            "black" -> R.string.choice_black
            "rooibos" -> R.string.choice_rooibos
            "outside" -> R.string.choice_outside
            "water-outside" -> R.string.choice_water_outside
            else -> R.string.choice_planned
        })
    }

    /** "Telt als water en beweging" */
    fun countsAs(c: Choice): String? {
        val kinds = listOfNotNull(c.countsAs, if (c.waterMl > 0) Kind.WATER else null, if (c.movement > 0) Kind.MOVEMENT else null).distinct()
        return when (kinds.size) {
            0 -> null
            1 -> s(R.string.counts_as, category(kinds[0]).lowercase(NL))
            else -> s(R.string.counts_as_two, category(kinds[0]).lowercase(NL), category(kinds[1]).lowercase(NL))
        }
    }

    fun category(c: ExerciseCategory): String = s(when (c) {
        ExerciseCategory.NECK_SHOULDERS -> R.string.category_neck_shoulders
        ExerciseCategory.ARMS_WRISTS -> R.string.category_arms_wrists
        ExerciseCategory.BACK_CORE -> R.string.category_back_core
        ExerciseCategory.LEGS_HIPS -> R.string.category_legs_hips
        ExerciseCategory.MOBILITY -> R.string.category_mobility
        ExerciseCategory.FULL_BODY -> R.string.category_full_body
        ExerciseCategory.BREATH_EYES -> R.string.category_breath_eyes
    })

    fun intensity(i: Intensity): String = s(when (i) {
        Intensity.CALM -> R.string.intensity_calm; Intensity.MODERATE -> R.string.intensity_moderate; Intensity.BRISK -> R.string.intensity_brisk
    })

    fun equipment(e: Equipment): String = s(when (e) {
        Equipment.NONE -> R.string.equipment_none; Equipment.CHAIR -> R.string.equipment_chair; Equipment.WALL -> R.string.equipment_wall
        Equipment.DESK -> R.string.equipment_desk; Equipment.STAIRS -> R.string.equipment_stairs
    })

    fun slot(kind: Kind): String = s(when (kind) {
        Kind.COFFEE -> R.string.slot_coffee; Kind.WATER -> R.string.slot_water; Kind.TEA -> R.string.slot_tea
        Kind.MOVEMENT -> R.string.slot_movement; Kind.WALK -> R.string.slot_walk
    })

    /** Varied wording, stable for a given moment on a given day. */
    fun nudge(m: Moment, plan: DayPlan, playful: Boolean = false): String {
        val arr = res.getStringArray(when {
            playful && m.isActive -> R.array.nudge_playful
            m.kind == Kind.WATER -> R.array.nudge_water
            m.kind == Kind.MOVEMENT -> R.array.nudge_move
            m.kind == Kind.WALK -> R.array.nudge_walk
            else -> R.array.nudge_drink
        })
        val i = abs((plan.date.toEpochDay() * 31 + m.id.hashCode()).toInt()) % arr.size
        return String.format(arr[i], title(m, plan).lowerFirst())
    }

    fun reward(seed: Int): String = res.getStringArray(R.array.reward).let { it[abs(seed) % it.size] }
    fun eodClose(seed: Int): String = res.getStringArray(R.array.eod_close).let { it[abs(seed) % it.size] }

    private fun String.lowerFirst(): String = if (isEmpty()) this else substring(0, 1).lowercase(NL) + substring(1)
}
