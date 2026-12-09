package nl.constantdynamics.powerbooster.planner

import java.time.LocalDateTime
import kotlin.math.abs

/**
 * Puts every open moment on the best time that keeps all rules, around what is already fixed: moments that are
 * done, moments the user moved (pinned), moments that are due right now, and busy periods.
 *
 * Deterministic: the same plan and the same "now" always give the same result. That is what makes live dragging
 * possible: while a block is dragged, the dragged block is pinned at the finger's time and everything else is placed
 * again, many times a second.
 */
internal object Placement {
    private const val STEP = 5L

    private class Window(
        val ideal: LocalDateTime,
        val lo: LocalDateTime,
        val hi: LocalDateTime,
        val softLo: LocalDateTime,
        val softHi: LocalDateTime,
    )

    fun place(plan: DayPlan, now: LocalDateTime?): DayPlan {
        val r = plan.rules
        val nowFloor = now?.ceilTo(STEP.toInt())
        val graceLine = now?.minusMinutes(r.missGraceMin.toLong())

        val fixed = ArrayList<Moment>()
        val toPlace = ArrayList<Moment>()
        val out = LinkedHashMap<String, Moment>()

        val byId = plan.moments.associateBy { it.id }
        fun followsOpenWalk(m: Moment) = m.linkedTo != null && byId[m.linkedTo]?.isOpen == true
        for (m in plan.moments) {
            if (m.role == Role.MICRO_STANDUP && m.isOpen && !m.pinned) continue // recomputed below
            val t = m.time
            when {
                m.status == Status.DONE -> { fixed += m; out[m.id] = m }
                m.status != Status.PLANNED -> out[m.id] = m
                t != null && graceLine != null && t < graceLine -> {
                    // Missed: move on to the next good time, a limited number of times. Missed water does not pile
                    // up later in the day; it is caught up together, in one proposal.
                    if (m.shiftCount >= r.maxShifts || m.bonus || m.role == Role.EXTRA || (m.kind == Kind.WATER && !followsOpenWalk(m))) {
                        out[m.id] = m.copy(status = Status.MISSED, pinned = false)
                    } else {
                        val moved = m.copy(pinned = false, shiftCount = m.shiftCount + 1, originalTime = m.originalTime ?: t)
                        toPlace += moved; out[m.id] = moved
                    }
                }
                m.pinned && t != null -> { fixed += m; out[m.id] = m }
                t != null && now != null && t <= now -> { fixed += m; out[m.id] = m } // due right now: leave it
                else -> { toPlace += m; out[m.id] = m }
            }
        }

        val placed = ArrayList<Moment>(fixed)
        for (m0 in toPlace.sortedWith(compareBy({ priority(it) }, { it.ordinal }, { it.id }))) {
            var m = m0.copy(unplaced = null)
            val result = placeOne(m, plan, placed, nowFloor)
            if (result != null) {
                m = result
                placed += m
            } else {
                m = when {
                    m.shiftCount > 0 -> m.copy(status = Status.MISSED, time = m.originalTime ?: m.time)
                    m.role == Role.COFFEE -> m.copy(time = null, unplaced = Unplaced.AFTER_CAFFEINE_LIMIT)
                    else -> m.copy(time = null, unplaced = Unplaced.NO_ROOM)
                }
            }
            out[m.id] = m
        }

        var moments = out.values.toList().map { assignTea(it, plan) }
        moments = Water.assign(moments, plan)
        moments = Sitting.apply(moments, plan, nowFloor)
        moments = moments.sortedWith(compareBy<Moment>({ it.at ?: LocalDateTime.MAX }, { priority(it) }, { it.id }))
        return plan.copy(moments = moments)
    }

    /** Tries the moment as itself; a coffee that no longer fits may become a caffeine-free tea. */
    private fun placeOne(m: Moment, plan: DayPlan, placed: List<Moment>, nowFloor: LocalDateTime?): Moment? {
        if (m.role == Role.COFFEE && !m.convertedByUser) {
            val asCoffee = m.copy(kind = Kind.COFFEE, tea = null)
            find(asCoffee, plan, placed, nowFloor)?.let { return asCoffee.copy(time = it) }
            if (m.ordinal <= 2 && m.shiftCount == 0) {
                val asTea = m.copy(kind = Kind.TEA, tea = TeaType.ROOIBOS, amountMl = plan.rules.glassMl)
                find(asTea, plan, placed, nowFloor)?.let { return asTea.copy(time = it) }
            }
            return null
        }
        if (m.role == Role.COFFEE && m.convertedByUser) {
            val asTea = m.copy(kind = Kind.TEA, tea = TeaType.ROOIBOS, amountMl = plan.rules.glassMl)
            return find(asTea, plan, placed, nowFloor)?.let { asTea.copy(time = it) }
        }
        return find(m, plan, placed, nowFloor)?.let { m.copy(time = it) }
    }

    private fun find(m: Moment, plan: DayPlan, placed: List<Moment>, nowFloor: LocalDateTime?): LocalDateTime? {
        val w = window(m, plan, placed) ?: return null
        var lo = w.lo.ceilTo(STEP.toInt())
        if (nowFloor != null && nowFloor > lo) lo = nowFloor
        val hi = w.hi
        if (lo > hi) return null
        for (level in 0..1) {
            var best: LocalDateTime? = null
            var bestScore = Long.MAX_VALUE
            var t = lo
            while (t <= hi) {
                if (allowed(m, t, plan, placed, level)) {
                    val score = score(t, w)
                    if (score < bestScore) { bestScore = score; best = t }
                }
                t = t.plusMinutes(STEP)
            }
            if (best != null) return best
        }
        return null
    }

    private fun score(t: LocalDateTime, w: Window): Long {
        val away = abs(minutesBetween(w.ideal, t))
        val outside = when {
            t < w.softLo -> minutesBetween(t, w.softLo)
            t > w.softHi -> minutesBetween(w.softHi, t)
            else -> 0
        }
        return away + 2 * outside
    }

    fun allowed(m: Moment, t: LocalDateTime, plan: DayPlan, placed: List<Moment>, level: Int): Boolean {
        val r = plan.rules
        val a = plan.anchors
        val end = t.plusMinutes(maxOf(m.durationMin, 1).toLong())
        if (plan.busy.any { it.overlaps(t, end) }) return false
        // Coffee never after the caffeine limit. Tea may: after the limit it is planned caffeine-free.
        if (m.kind == Kind.COFFEE && t > a.caffeineLimit) return false
        for (p in placed) {
            if (p.id == m.id) continue
            val pt = p.at ?: continue
            val pe = p.end ?: pt
            val gap = abs(minutesBetween(pt, t))
            if (m.kind == Kind.COFFEE && p.kind == Kind.COFFEE && gap < r.coffeeGapMin) return false
            val linked = m.linkedTo == p.id || p.linkedTo == m.id
            if (linked) {
                if (m.linkedTo == p.id && t < pe) return false
                continue
            }
            if (m.isActive && p.isActive) {
                val bothMovement = m.kind == Kind.MOVEMENT && p.kind == Kind.MOVEMENT &&
                    m.role != Role.MICRO_STANDUP && p.role != Role.MICRO_STANDUP
                val need = when {
                    bothMovement -> r.movementGapMin
                    m.kind == Kind.WALK && p.kind == Kind.WALK -> 120
                    else -> 60
                }
                if (gap < need) return false
            }
            if (p.isActive && pt < end && t < pe && p.durationMin > 0) return false
            if (m.isActive && m.durationMin > 0 && t < pe && pt < end) return false
            if (gap < (if (level == 0) r.momentGapMin else 5)) return false
        }
        return true
    }

    private fun window(m: Moment, plan: DayPlan, placed: List<Moment>): Window? {
        val a = plan.anchors
        val r = plan.rules
        val w = a.wake
        val b = a.bed
        val l = a.lunch
        val activeEnd = b.minusMinutes(60L + m.durationMin)
        val drinkEnd = b.minusMinutes(30)
        val evening = a.dinner ?: b.minusHours(4)
        val offset = plan.offsets[m.slotKey]?.toLong() ?: 0L

        fun win(ideal: LocalDateTime, lo: LocalDateTime, hi: LocalDateTime, softBefore: Long, softAfter: Long): Window {
            val i = ideal.plusMinutes(offset)
            val clamped = if (i < lo) lo else if (i > hi) hi else i
            return Window(clamped, lo, hi, clamped.minusMinutes(softBefore.coerceAtLeast(0)), clamped.plusMinutes(softAfter.coerceAtLeast(0)))
        }

        if (m.smaller && m.role != Role.EXTRA) {
            // A smaller version to catch up: any good time from now on.
            val ideal = m.time ?: w
            return outdoors(m, plan, Window(ideal, w, if (m.isActive) activeEnd else drinkEnd, ideal, ideal), activeEnd)
        }
        val base = when (m.role) {
            Role.WATER_WAKE -> win(w.plusMinutes(5), w, w.plusMinutes(90), 5, 15)
            Role.COFFEE -> {
                if (m.kind == Kind.TEA) {
                    // A coffee that became tea: around where the coffee would have been.
                    val ideal = coffeeIdeal(m, plan, placed)
                    win(ideal, w.plusMinutes(30), drinkEnd, 30, 60)
                } else {
                    val ideal = coffeeIdeal(m, plan, placed)
                    win(ideal, w.plusMinutes(45), minOf(a.caffeineLimit, drinkEnd), 15, 60)
                }
            }
            Role.TEA -> {
                val ideal = when (m.ordinal) {
                    1 -> l.minusMinutes(75)
                    2 -> l.plusMinutes(210)
                    3 -> evening.plusMinutes(60)
                    else -> l.plusMinutes(120L + 45L * m.ordinal)
                }
                win(ideal, w.plusMinutes(45), drinkEnd, 45, 45)
            }
            Role.WATER_LUNCH -> win(l.minusMinutes(30), l.minusMinutes(75), l, 15, 15)
            Role.WATER_DINNER -> {
                val d = a.dinner ?: return null
                win(d.minusMinutes(30), d.minusMinutes(75), d, 15, 15)
            }
            Role.WATER_AFTER_WALK -> {
                val walk = placed.firstOrNull { it.id == m.linkedTo } ?: return null
                val end = walk.end ?: return null
                win(end, end, end.plusMinutes(30), 0, 10)
            }
            Role.WATER_REGULAR -> {
                val (gapStart, gapEnd) = largestFluidGap(plan, placed)
                win(mid(gapStart, gapEnd), w.plusMinutes(30), drinkEnd, minutesBetween(gapStart, mid(gapStart, gapEnd)) - 20, minutesBetween(mid(gapStart, gapEnd), gapEnd) - 20)
            }
            Role.MOVE_MORNING -> {
                val ideal = clamp(mid(w.plusMinutes(120), l.minusMinutes(30)), w.plusMinutes(60), l.minusMinutes(30))
                win(ideal, w.plusMinutes(30), activeEnd, 30, 30)
            }
            Role.MOVE_DIP -> win(l.plusMinutes(165), w.plusMinutes(30), activeEnd, 45, 45)
            Role.MOVE_EXTRA -> {
                val dip = l.plusMinutes(165)
                val options = listOf(dip.plusMinutes(105), l.minusMinutes(45), evening.plusMinutes(75), w.plusMinutes(75))
                val index = (m.ordinal - 3).coerceAtLeast(0) % options.size
                win(options[index], w.plusMinutes(30), activeEnd, 30, 30)
            }
            Role.MICRO_STANDUP -> win(m.time ?: l, w, activeEnd, 15, 15)
            Role.WALK_LUNCH -> win(l.plusMinutes(30), w.plusMinutes(30), activeEnd, 15, 15)
            Role.WALK_MORNING -> {
                val ideal = if (plan.sleep == SleepQuality.BAD) w.plusMinutes(45)
                else maxOf(w.plusMinutes(105), coffeeIdealFirst(plan).plusMinutes(30))
                win(ideal, w.plusMinutes(15), l.minusMinutes(30), 30, 45)
            }
            Role.WALK_EXTRA -> win(evening.plusMinutes(45), w.plusMinutes(30), activeEnd, 45, 45)
            Role.WALK_DAYLIGHT -> win(w.plusMinutes(40), w.plusMinutes(10), w.plusMinutes(180), 20, 50)
            Role.EXTRA -> {
                val t = m.time ?: return null
                Window(t, t, t, t, t)
            }
        }
        return outdoors(m, plan, base, activeEnd)
    }

    /**
     * Walks wait until going outside is possible (on a papadag only from the afternoon). A walk whose usual window
     * ends before that moves to after it; the daylight walk, which only makes sense in the morning, is dropped.
     */
    private fun outdoors(m: Moment, plan: DayPlan, win: Window, activeEnd: LocalDateTime): Window? {
        val o = plan.anchors.outdoorFrom ?: return win
        if (m.kind != Kind.WALK || m.role == Role.EXTRA || win.lo >= o) return win
        val hi = when {
            win.hi >= o -> win.hi
            m.role == Role.WALK_DAYLIGHT -> return null
            else -> activeEnd
        }
        if (hi < o) return null
        val ideal = if (win.ideal < o) o else win.ideal
        val shift = minutesBetween(win.ideal, ideal)
        return Window(ideal, o, hi, maxOf(o, win.softLo.plusMinutes(shift)), win.softHi.plusMinutes(shift))
    }

    private fun coffeeIdealFirst(plan: DayPlan): LocalDateTime =
        plan.anchors.wake.plusMinutes(plan.rules.firstCoffeeDelayMin.toLong())

    private fun coffeeIdeal(m: Moment, plan: DayPlan, placed: List<Moment>): LocalDateTime {
        val a = plan.anchors
        val last = placed.filter { it.kind == Kind.COFFEE }.mapNotNull { it.at }.maxOrNull()
        return when (m.ordinal) {
            1 -> coffeeIdealFirst(plan)
            2 -> {
                val afterLunch = a.lunch.plusMinutes(30)
                if (last != null) maxOf(afterLunch, last.plusMinutes(plan.rules.coffeeGapMin.toLong())) else afterLunch
            }
            else -> (last ?: a.lunch).plusMinutes(plan.rules.coffeeGapMin.toLong())
        }
    }

    /** The widest stretch without anything to drink, between waking and 1.5 hours before bed. */
    private fun largestFluidGap(plan: DayPlan, placed: List<Moment>): Pair<LocalDateTime, LocalDateTime> {
        val a = plan.anchors
        val start = a.wake
        val end = a.bed.minusMinutes(plan.rules.lateWaterWindowMin.toLong())
        val times = placed.filter { it.kind == Kind.WATER || it.kind == Kind.TEA || it.kind == Kind.COFFEE }
            .mapNotNull { it.at }.filter { it in start..end }.sorted()
        val points = listOf(start) + times + listOf(end)
        var best = start to end
        var bestLen = -1L
        for (i in 0 until points.size - 1) {
            val len = minutesBetween(points[i], points[i + 1])
            if (len > bestLen) { bestLen = len; best = points[i] to points[i + 1] }
        }
        return best
    }

    private fun assignTea(m: Moment, plan: DayPlan): Moment {
        if (m.kind != Kind.TEA || m.status != Status.PLANNED) return m
        val t = m.time ?: return m
        val a = plan.anchors
        val tea = when {
            m.role == Role.COFFEE -> TeaType.ROOIBOS
            m.tea != null && !m.tea.caffeinated && m.pinned -> m.tea
            t <= a.caffeineLimit && t < a.lunch -> TeaType.GREEN
            t <= a.caffeineLimit -> TeaType.BLACK
            t.hour >= 19 || t.toLocalDate() > plan.date -> TeaType.HERBAL
            else -> TeaType.ROOIBOS
        }
        return m.copy(tea = tea, amountMl = if (m.amountPinned) m.amountMl else plan.rules.glassMl)
    }

    private fun clamp(t: LocalDateTime, lo: LocalDateTime, hi: LocalDateTime) = if (hi < lo) lo else if (t < lo) lo else if (t > hi) hi else t

    fun priority(m: Moment): Int = when (m.role) {
        Role.WATER_WAKE -> 0
        Role.COFFEE -> if (m.ordinal <= 1) 1 else if (m.ordinal == 2) 8 else 12
        Role.WALK_LUNCH -> 2
        Role.WALK_MORNING -> 3
        Role.WALK_DAYLIGHT -> 4
        Role.WATER_AFTER_WALK -> 5
        Role.WATER_LUNCH -> 6
        Role.WATER_DINNER -> 7
        Role.MOVE_MORNING -> 9
        Role.MOVE_DIP -> 10
        Role.MOVE_EXTRA -> 11
        Role.WALK_EXTRA -> 13
        Role.TEA -> 14
        Role.WATER_REGULAR -> 15
        Role.MICRO_STANDUP -> 16
        Role.EXTRA -> 17
    }
}
