package nl.constantdynamics.powerbooster.planner

import kotlin.math.roundToInt

/**
 * Makes the drinks add up to the day's fluid target. Fixed moments (water when you wake up, before meals, after a
 * walk, tea) keep their amount; the regular glasses share what is left, so the sum matches the target. In the last
 * 1.5 hours before bed a glass is at most 150 ml.
 */
internal object Water {
    private const val MIN_GLASS = 100
    private const val MAX_GLASS = 400

    fun isFluid(m: Moment, rules: Rules): Boolean =
        m.kind == Kind.WATER || (m.kind == Kind.TEA && rules.teaCountsAsFluid)

    fun assign(moments: List<Moment>, plan: DayPlan): List<Moment> {
        val r = plan.rules
        val target = plan.targets.waterMl
        val late = plan.anchors.bed.minusMinutes(r.lateWaterWindowMin.toLong())

        fun capped(m: Moment): Moment {
            val t = m.time ?: return m
            return if (m.kind == Kind.WATER && m.isOpen && t >= late && m.amountMl > r.lateWaterMaxMl)
                m.copy(amountMl = r.lateWaterMaxMl) else m
        }

        val list = moments.map(::capped)
        val done = list.filter { it.status == Status.DONE }
        val doneVolume = done.filter { isFluid(it, r) }.sumOf { it.amountMl } + done.sumOf { it.extraWaterMl }
        val missedVolume = list.filter { it.status == Status.MISSED && isFluid(it, r) }.sumOf { it.amountMl }
        val open = list.filter { it.isOpen && it.time != null && isFluid(it, r) }
        val regulars = open.filter { it.role == Role.WATER_REGULAR && !it.amountPinned }.sortedBy { it.time }
        val fixedOpen = open.filter { it !in regulars }.sumOf { it.amountMl }
        if (regulars.isEmpty()) return list

        val rest = target - doneVolume - missedVolume - fixedOpen
        val amounts = HashMap<String, Pair<Int, Boolean>>()
        if (rest <= 0) {
            regulars.forEach { amounts[it.id] = minOf(150, r.lateWaterMaxMl.coerceAtLeast(150)) to true }
        } else {
            val lateOnes = regulars.filter { it.time!! >= late }
            val normal = regulars - lateOnes.toSet()
            val even = rest.toDouble() / regulars.size
            var lateSum = 0
            lateOnes.forEach {
                val v = round10(even).coerceIn(MIN_GLASS.coerceAtMost(r.lateWaterMaxMl), r.lateWaterMaxMl)
                amounts[it.id] = v to false; lateSum += v
            }
            if (normal.isNotEmpty()) {
                val share = (rest - lateSum).toDouble() / normal.size
                var given = 0
                normal.forEachIndexed { i, m ->
                    val v = if (i == normal.lastIndex) (rest - lateSum - given).coerceIn(MIN_GLASS, MAX_GLASS)
                    else round10(share).coerceIn(MIN_GLASS, MAX_GLASS)
                    amounts[m.id] = v to false; given += v
                }
            }
        }
        return list.map { m -> amounts[m.id]?.let { (v, bonus) -> m.copy(amountMl = v, bonus = bonus) } ?: m }
    }

    private fun round10(v: Double): Int = (v / 10.0).roundToInt() * 10
}
