package nl.constantdynamics.powerbooster.planner

import java.time.LocalDateTime

enum class WarningCode {
    COFFEE_AFTER_LIMIT,
    COFFEE_TOO_CLOSE,
    COFFEE_TOO_EARLY,
    MOVEMENT_TOO_CLOSE,
    LATE_WATER_LARGE,
    IN_BUSY,
    BEFORE_WAKE,
    AFTER_BED,
}

/** A one-tap compromise for a warning. */
sealed interface Fix {
    data class MoveTo(val time: LocalDateTime) : Fix
    data object DecafTea : Fix
    data class Amount(val ml: Int) : Fix
}

/**
 * A choice that is allowed but not ideal. The app keeps the choice, explains it in a sentence or two and offers
 * compromises. [ref] is the time the explanation refers to (the caffeine limit, the other coffee, …).
 */
data class Warning(
    val code: WarningCode,
    val momentId: String,
    val time: LocalDateTime,
    val ref: LocalDateTime? = null,
    val otherId: String? = null,
    val fixes: List<Fix> = emptyList(),
)

object Warnings {

    fun of(plan: DayPlan): List<Warning> = plan.moments.filter { it.isOpen && it.time != null }.mapNotNull { check(plan, it) }

    fun forMoment(plan: DayPlan, id: String): Warning? = plan.moment(id)?.takeIf { it.isOpen && it.time != null }?.let { check(plan, it) }

    /** Would this moment at [time] be worth a warning? Used live while dragging. */
    fun preview(plan: DayPlan, id: String, time: LocalDateTime): Warning? {
        val m = plan.moment(id) ?: return null
        return check(plan, m.copy(time = time, status = Status.PLANNED))
    }

    private fun others(plan: DayPlan, m: Moment) =
        plan.moments.filter { it.id != m.id && it.at != null && it.status != Status.SKIPPED && it.status != Status.MISSED }

    private fun check(plan: DayPlan, m: Moment): Warning? {
        val t = m.time ?: return null
        val a = plan.anchors
        val r = plan.rules
        val others = others(plan, m)

        plan.busy.firstOrNull { it.overlaps(t, t.plusMinutes(maxOf(1, m.durationMin).toLong())) }?.let { busy ->
            return Warning(WarningCode.IN_BUSY, m.id, t, busy.end, fixes = listOfNotNull(legalNear(plan, m, busy.end, forward = true)?.let { Fix.MoveTo(it) }))
        }
        if (t < a.wake) {
            return Warning(WarningCode.BEFORE_WAKE, m.id, t, a.wake, fixes = listOfNotNull(legalNear(plan, m, a.wake.plusMinutes(15), true)?.let { Fix.MoveTo(it) }))
        }
        if (t > a.bed.minusMinutes(30) && m.kind != Kind.WATER || t > a.bed) {
            return Warning(WarningCode.AFTER_BED, m.id, t, a.bed, fixes = listOfNotNull(legalNear(plan, m, a.bed.minusMinutes(60), false)?.let { Fix.MoveTo(it) }))
        }
        if (m.kind == Kind.COFFEE) {
            if (t > a.caffeineLimit) {
                val earlier = legalNear(plan, m, a.caffeineLimit.minusMinutes(15), forward = false)
                return Warning(WarningCode.COFFEE_AFTER_LIMIT, m.id, t, a.caffeineLimit,
                    fixes = listOfNotNull(earlier?.let { Fix.MoveTo(it) }, Fix.DecafTea))
            }
            if (t < a.wake.plusMinutes(45)) {
                val later = legalNear(plan, m, a.wake.plusMinutes(r.firstCoffeeDelayMin.toLong()), forward = true)
                return Warning(WarningCode.COFFEE_TOO_EARLY, m.id, t, a.wake, fixes = listOfNotNull(later?.let { Fix.MoveTo(it) }))
            }
            others.filter { it.kind == Kind.COFFEE }.firstOrNull { kotlin.math.abs(minutesBetween(it.at!!, t)) < r.coffeeGapMin }?.let { other ->
                val o = other.at!!
                val after = o.plusMinutes(r.coffeeGapMin.toLong())
                val move = if (t >= o) legalNear(plan, m, after, forward = true)?.takeIf { it <= a.caffeineLimit }
                else legalNear(plan, m, o.minusMinutes(r.coffeeGapMin.toLong()), forward = false)?.takeIf { it >= a.wake.plusMinutes(45) }
                return Warning(WarningCode.COFFEE_TOO_CLOSE, m.id, t, o, other.id,
                    fixes = listOfNotNull(move?.let { Fix.MoveTo(it) }, Fix.DecafTea))
            }
        }
        if (m.kind == Kind.MOVEMENT && m.role != Role.MICRO_STANDUP) {
            others.filter { it.kind == Kind.MOVEMENT && it.role != Role.MICRO_STANDUP }
                .firstOrNull { kotlin.math.abs(minutesBetween(it.at!!, t)) < r.movementGapMin }?.let { other ->
                    val o = other.at!!
                    val target = if (t >= o) o.plusMinutes(r.movementGapMin.toLong()) else o.minusMinutes(r.movementGapMin.toLong())
                    return Warning(WarningCode.MOVEMENT_TOO_CLOSE, m.id, t, o, other.id,
                        fixes = listOfNotNull(legalNear(plan, m, target, forward = t >= o)?.let { Fix.MoveTo(it) }))
                }
        }
        if (m.kind == Kind.WATER && t >= a.bed.minusMinutes(r.lateWaterWindowMin.toLong()) && m.amountMl > r.lateWaterMaxMl) {
            return Warning(WarningCode.LATE_WATER_LARGE, m.id, t, a.bed,
                fixes = listOfNotNull(Fix.Amount(r.lateWaterMaxMl),
                    legalNear(plan, m, a.bed.minusMinutes(r.lateWaterWindowMin + 15L), false)?.let { Fix.MoveTo(it) }))
        }
        return null
    }

    /**
     * The nearest time from [start] (searching one way) where the moment keeps all hard rules, given what is fixed
     * (done or moved by the user). Everything else moves along when the fix is applied.
     */
    fun legalNear(plan: DayPlan, m: Moment, start: LocalDateTime, forward: Boolean): LocalDateTime? {
        val others = others(plan, m).filter { it.status == Status.DONE || it.pinned }
        val a = plan.anchors
        var t = start.roundTo(5)
        repeat(72) {
            val inDay = t >= a.wake && t <= a.bed.minusMinutes(if (m.kind == Kind.WATER) 30 else 60)
            val candidate = m.copy(time = t)
            if (inDay && Placement.allowed(candidate, t, plan, others, 1) && check0(plan, candidate)) return t
            t = if (forward) t.plusMinutes(5) else t.minusMinutes(5)
        }
        return null
    }

    /** Hard checks only, without searching for fixes (avoids recursion). */
    private fun check0(plan: DayPlan, m: Moment): Boolean {
        val t = m.time ?: return false
        val a = plan.anchors
        if (m.kind == Kind.COFFEE && (t > a.caffeineLimit || t < a.wake.plusMinutes(45))) return false
        return true
    }
}
