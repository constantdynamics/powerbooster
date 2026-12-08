package nl.constantdynamics.powerbooster.planner

import java.time.LocalDateTime

/** Ways to catch up, offered together in one friendly proposal. */
sealed interface CatchUpOption {
    /** Drink a glass now (a big one when behind a lot). */
    data class DrinkNow(val ml: Int) : CatchUpOption
    /** Spread what was missed over the glasses still to come. */
    data object Spread : CatchUpOption
    /** Have a glass together with the next coffee or tea. */
    data class Stack(val momentId: String, val time: LocalDateTime) : CatchUpOption
    /** Do the smaller version of a missed moment now (2 minutes of stretching instead of a walk). */
    data class Smaller(val momentId: String, val exerciseId: String?) : CatchUpOption
    /** Catch up at the next good time. */
    data class Later(val momentId: String, val time: LocalDateTime) : CatchUpOption
}

data class CatchUpOffer(
    val kind: Kind,
    /** ml for water, number of moments otherwise. */
    val behind: Int,
    val momentIds: List<String>,
    val options: List<CatchUpOption>,
)

object CatchUp {

    /** Moments that were missed or moved on, shown apart on the home screen. Coffee is never caught up after the limit. */
    fun overdue(plan: DayPlan, now: LocalDateTime): List<Moment> = plan.moments.filter {
        (it.status == Status.MISSED || (it.isOpen && it.shiftCount > 0)) && it.role != Role.MICRO_STANDUP &&
            !(it.kind == Kind.COFFEE && now > plan.anchors.caffeineLimit && it.status == Status.MISSED)
    }

    /** The first good time from now for a missed moment, within the rules; null when nothing fits any more. */
    fun suggestTime(plan: DayPlan, id: String, now: LocalDateTime): LocalDateTime? {
        val m = plan.moment(id) ?: return null
        val a = plan.anchors
        if (m.kind == Kind.COFFEE && now > a.caffeineLimit) return null
        val others = plan.moments.filter { it.id != id && it.at != null && it.status != Status.SKIPPED && it.status != Status.MISSED }
        val end = if (m.isActive) a.bed.minusMinutes(60L + m.durationMin) else a.bed.minusMinutes(30)
        var t = now.ceilTo(5)
        while (t <= end) {
            val c = m.copy(time = t, status = Status.PLANNED)
            if (Placement.allowed(c, t, plan, others, 0)) return t
            t = t.plusMinutes(5)
        }
        return null
    }

    fun offers(plan: DayPlan, now: LocalDateTime, library: ExerciseLibrary, prefs: ExercisePrefs): List<CatchUpOffer> {
        val r = plan.rules
        val out = ArrayList<CatchUpOffer>()
        val glass = r.glassMl

        // Water: two glasses or more behind.
        val missedWater = plan.moments.filter { it.kind == Kind.WATER && (it.status == Status.MISSED || (it.isOpen && it.shiftCount > 0)) }
        val behindMl = missedWater.sumOf { it.amountMl }
        if (behindMl >= 2 * glass - 50 && now < plan.anchors.bed.minusMinutes(r.lateWaterWindowMin.toLong())) {
            val next = plan.moments.filter { it.isOpen && it.time != null && it.time > now && (it.kind == Kind.COFFEE || it.kind == Kind.TEA) }
                .minByOrNull { it.time!! }
            out += CatchUpOffer(
                Kind.WATER, behindMl, missedWater.map { it.id },
                listOfNotNull(
                    CatchUpOption.DrinkNow(minOf(400, glass + 100)),
                    CatchUpOption.Spread,
                    next?.let { CatchUpOption.Stack(it.id, it.time!!) },
                ),
            )
        }

        // Movement and walks: per missed moment, a smaller version now or a later time.
        val picker = ExercisePicker(library, prefs)
        for (m in plan.moments.filter { it.isActive && it.role != Role.MICRO_STANDUP && it.role != Role.EXTRA && it.status == Status.MISSED }) {
            val small = picker.quick(plan.seed + m.id.hashCode(), 1, setOfNotNull(m.exerciseId), plan.dayType == DayType.OFFICE,
                setOf(ExerciseCategory.MOBILITY, ExerciseCategory.NECK_SHOULDERS, ExerciseCategory.LEGS_HIPS)).firstOrNull()
            val later = suggestTime(plan, m.id, now)
            out += CatchUpOffer(
                m.kind, 1, listOf(m.id),
                listOfNotNull(
                    CatchUpOption.Smaller(m.id, small?.id),
                    later?.let { CatchUpOption.Later(m.id, it) },
                ),
            )
        }
        return out
    }

    fun apply(plan: DayPlan, offer: CatchUpOffer, option: CatchUpOption, now: LocalDateTime, label: String): DayPlan = when (option) {
        is CatchUpOption.DrinkNow -> {
            var p = Planner.addExtra(plan, Kind.WATER, now, label, amountMl = option.ml)
            // The glass now replaces missed glasses up to its amount.
            var left = option.ml
            for (id in offer.momentIds) {
                val m = p.moment(id) ?: continue
                if (left <= 0) break
                p = p.replace(m.copy(status = Status.SKIPPED, pinned = false))
                left -= m.amountMl
            }
            Planner.rebalance(p, now)
        }
        CatchUpOption.Spread -> {
            var p = plan
            for (id in offer.momentIds) p.moment(id)?.let { p = p.replace(it.copy(status = Status.SKIPPED, pinned = false)) }
            // When the glasses still to come cannot hold it all (at most 400 ml each), add a few.
            val r = p.rules
            val done = p.moments.filter { it.status == Status.DONE }
            val doneMl = done.filter { Water.isFluid(it, r) }.sumOf { it.amountMl } + done.sumOf { it.extraWaterMl }
            val open = p.moments.filter { it.isOpen && it.time != null && Water.isFluid(it, r) }
            val openFixed = open.filter { it.role != Role.WATER_REGULAR }.sumOf { it.amountMl }
            val regulars = open.count { it.role == Role.WATER_REGULAR }
            val rest = p.targets.waterMl - doneMl - openFixed
            val needed = ((rest + 299) / 300 - regulars).coerceIn(0, 4)
            repeat(needed) { i ->
                var id = "water-c${i + 1}"
                while (p.moment(id) != null) id += "b"
                p = p.copy(moments = p.moments + Moment(id = id, kind = Kind.WATER, role = Role.WATER_REGULAR, ordinal = 10 + i,
                    amountMl = r.glassMl, cold = i % 2 == 0))
            }
            Planner.rebalance(p, now)
        }
        is CatchUpOption.Stack -> {
            var p = plan
            val missed = offer.momentIds.mapNotNull { p.moment(it) }
            val first = missed.firstOrNull()
            for (m in missed.drop(1)) p = p.replace(m.copy(status = Status.SKIPPED, pinned = false))
            if (first != null) {
                p = p.replace(first.copy(status = Status.PLANNED, pinned = true, time = option.time, linkedTo = option.momentId,
                    amountMl = missed.sumOf { it.amountMl }.coerceAtMost(400), amountPinned = true))
            }
            Planner.rebalance(p, now)
        }
        is CatchUpOption.Smaller -> Planner.useSmallerVersion(plan, option.momentId, option.exerciseId, now)
        is CatchUpOption.Later -> Planner.move(plan, option.momentId, option.time, now)
    }
}
