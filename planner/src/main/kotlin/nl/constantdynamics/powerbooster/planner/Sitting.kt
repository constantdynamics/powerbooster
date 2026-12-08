package nl.constantdynamics.powerbooster.planner

import java.time.LocalDateTime

/**
 * During working hours you never sit longer than [Rules.maxSittingMin] without a reason to get up. A drink in a
 * long stretch becomes "get it standing up, walk a bit"; only when there is nothing to hang it on, a 1-minute
 * stand-up moment is added. Those are extras and do not count towards the movement target.
 */
internal object Sitting {
    fun apply(moments: List<Moment>, plan: DayPlan, nowFloor: LocalDateTime?): List<Moment> {
        val start = plan.anchors.workStart ?: return moments.map { if (it.isOpen) it.copy(standUp = false) else it }
        val end = plan.anchors.workEnd ?: return moments
        val max = plan.rules.maxSittingMin.toLong()
        val list = moments.map { if (it.isOpen) it.copy(standUp = false) else it }.toMutableList()

        fun breaks(): List<Pair<LocalDateTime, LocalDateTime>> = list
            .filter { (it.status == Status.DONE || (it.isOpen && it.time != null)) && (it.isActive || it.standUp) }
            .mapNotNull { m -> m.at?.let { it to (m.end ?: it) } }
            .sortedBy { it.first }

        repeat(12) {
            val b = breaks()
            var cursor = start
            var gap: Pair<LocalDateTime, LocalDateTime>? = null
            for ((s, e) in b + listOf(end to end)) {
                val segEnd = if (s < end) s else end
                if (segEnd > cursor && minutesBetween(cursor, segEnd) > max) { gap = cursor to segEnd; break }
                if (e > cursor) cursor = e
                if (cursor >= end) break
            }
            val (gs, ge) = gap ?: return list
            val middle = mid(gs, ge)
            if (nowFloor != null && ge <= nowFloor) {
                // A stretch in the past: nothing to do about it any more.
                return list
            }
            val candidate = list.withIndex()
                .filter { (_, m) -> m.isOpen && m.time != null && !m.isActive && m.time!! > gs.plusMinutes(15) && m.time!! < ge.minusMinutes(15) }
                .minByOrNull { (_, m) -> kotlin.math.abs(minutesBetween(middle, m.time!!)) }
            if (candidate != null) {
                list[candidate.index] = candidate.value.copy(standUp = true)
            } else {
                var t = middle.roundTo(5)
                if (nowFloor != null && t < nowFloor) t = nowFloor
                val m = Moment(
                    id = "micro", kind = Kind.MOVEMENT, role = Role.MICRO_STANDUP, time = t,
                    durationMin = 1, bonus = true,
                )
                val free = (0..6).asSequence().map { t.plusMinutes(5L * ((it + 1) / 2) * if (it % 2 == 0) 1 else -1) }
                    .firstOrNull { c -> c > gs && c < ge && Placement.allowed(m, c, plan, list.filter { it.at != null && it.status != Status.SKIPPED && it.status != Status.MISSED }, 1) }
                    ?: return list
                var id = "micro-%02d%02d".format(free.hour, free.minute)
                while (list.any { it.id == id }) id += "b"
                list += m.copy(id = id, time = free, standUp = true)
            }
        }
        return list
    }
}
