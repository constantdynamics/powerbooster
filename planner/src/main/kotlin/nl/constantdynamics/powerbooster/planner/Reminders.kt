package nl.constantdynamics.powerbooster.planner

import java.time.LocalDateTime

/** One notification, possibly about several moments at once. */
data class Reminder(val at: LocalDateTime, val momentIds: List<String>)

/**
 * When to notify: [leadMin] before each moment, never before waking up, after bedtime or during a busy period,
 * moments close together bundled, and at most [maxPerHour] notifications in any hour.
 */
object Reminders {
    fun plan(plan: DayPlan, leadMin: Int, now: LocalDateTime, maxPerHour: Int = 3, bundleMin: Int = 10): List<Reminder> {
        val a = plan.anchors
        val raw = plan.moments
            .filter { it.isOpen && it.time != null }
            // A glass right after a walk is part of the walk's reminder.
            .filter { m -> m.linkedTo == null || plan.moment(m.linkedTo)?.let { it.isOpen && it.time != null } != true }
            .mapNotNull { m ->
                var at = m.time!!.minusMinutes(leadMin.toLong())
                if (at < a.wake) at = a.wake
                plan.busy.firstOrNull { it.contains(at) }?.let { busy ->
                    // During a busy period: remind right after it, unless the moment is long gone by then.
                    if (minutesBetween(m.time, busy.end) > 30) return@mapNotNull null
                    at = busy.end
                }
                if (at > a.bed || at < now) null else at to m.id
            }
            .sortedBy { it.first }

        val linked = plan.moments.filter { it.isOpen && it.linkedTo != null }.groupBy({ it.linkedTo!! }, { it.id })
        val bundled = ArrayList<Reminder>()
        for ((at, id0) in raw) {
            val ids = listOf(id0) + linked[id0].orEmpty()
            val last = bundled.lastOrNull()
            if (last != null && minutesBetween(last.at, at) <= bundleMin) {
                bundled[bundled.lastIndex] = last.copy(momentIds = last.momentIds + ids)
            } else bundled += Reminder(at, ids)
        }

        // At most maxPerHour per rolling hour. Over that, a reminder only about drinking stays silent (the widget
        // still shows it); reminders about moving always come.
        val drinksOnly = { r: Reminder -> r.momentIds.all { id -> plan.moment(id)?.kind.let { it == Kind.WATER || it == Kind.TEA } } }
        val limited = ArrayList<Reminder>()
        for (r in bundled) {
            val inHour = limited.count { minutesBetween(it.at, r.at) < 60 }
            if (inHour >= maxPerHour && drinksOnly(r)) continue
            limited += r
        }
        return limited
    }
}
