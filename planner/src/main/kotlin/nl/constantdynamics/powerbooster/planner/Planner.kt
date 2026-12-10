package nl.constantdynamics.powerbooster.planner

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.roundToInt

data class PlanRequest(
    val date: LocalDate,
    val settings: Settings,
    val zone: ZoneId,
    val library: ExerciseLibrary,
    /** The confirmed day type; null uses the weekly schedule. */
    val dayType: DayType? = null,
    /** The confirmed wake-up time; null uses the setting. */
    val actualWake: LocalTime? = null,
    val sleep: SleepQuality? = null,
    val exercisePrefs: ExercisePrefs = ExercisePrefs(),
    val history: WeekHistory = WeekHistory(),
    /** Learned shifts in minutes per slot key that apply to this date. */
    val offsets: Map<String, Int> = emptyMap(),
    /** When given, nothing new is planned before this moment. */
    val now: LocalDateTime? = null,
)

/** The planning engine. Pure functions: every call returns a new plan. */
object Planner {

    fun generate(req: PlanRequest): DayPlan {
        val type = req.dayType ?: req.settings.dayTypeOn(req.date)
        val anchors = DayResolver.anchors(req.settings, req.date, type, req.zone, req.actualWake)
        val rules = DayResolver.rules(req.settings, req.date)
        val t = req.settings.targetsFor(type)
        val moments = ArrayList<Moment>()

        repeat(t.coffee.coerceIn(0, 6)) { i ->
            moments += Moment(id = "coffee-${i + 1}", kind = Kind.COFFEE, role = Role.COFFEE, ordinal = i + 1)
        }

        // Walks, each followed by a glass of water.
        val walkRoles = buildList {
            val n = t.walks.coerceIn(0, 4)
            if (n >= 1) add(Role.WALK_LUNCH)
            if (n >= 2) add(Role.WALK_MORNING)
            repeat((n - 2).coerceAtLeast(0)) { add(Role.WALK_EXTRA) }
        }
        val walkMinutes = when (type) { DayType.OFFICE -> 15; DayType.HOME, DayType.WEEKEND, DayType.PAPA -> 20 }
        walkRoles.forEachIndexed { i, role ->
            val minutes = if (role == Role.WALK_LUNCH) walkMinutes else 15
            moments += Moment(id = "walk-${i + 1}", kind = Kind.WALK, role = role, ordinal = i + 1, durationMin = minutes)
        }
        // The daylight walk is for the morning; it is not planned when going outside is only possible later on.
        val outsideLate = anchors.outdoorFrom != null && anchors.outdoorFrom > anchors.wake.plusMinutes(180)
        if (req.sleep == SleepQuality.BAD && Role.WALK_MORNING !in walkRoles && !outsideLate) {
            moments += Moment(id = "walk-daylight", kind = Kind.WALK, role = Role.WALK_DAYLIGHT, durationMin = 10, bonus = true)
        }

        // Movement, with exercises chosen once for the whole day.
        val n = t.movement.coerceIn(0, 6)
        val moveRoles = when (n) {
            0 -> emptyList()
            1 -> listOf(Role.MOVE_DIP)
            else -> listOf(Role.MOVE_MORNING, Role.MOVE_DIP) + List(n - 2) { Role.MOVE_EXTRA }
        }
        val picker = ExercisePicker(req.library, req.exercisePrefs)
        val chosen = ArrayList<String>()
        moveRoles.forEachIndexed { i, role ->
            // On a papadag the morning movement is something to do together with the children.
            val kids = type == DayType.PAPA && role == Role.MOVE_MORNING
            val ex = picker.pick(req.date, type, i, req.history, chosen, kids = kids)
            if (ex != null) chosen += ex.id
            moments += Moment(
                id = "move-${i + 1}", kind = Kind.MOVEMENT, role = role, ordinal = i + 1,
                durationMin = ex?.durationMin ?: 3, exerciseId = ex?.id, offersChoice = role == Role.MOVE_DIP,
            )
        }

        repeat(t.tea.coerceIn(0, 6)) { i ->
            moments += Moment(
                id = "tea-${i + 1}", kind = Kind.TEA, role = Role.TEA, ordinal = i + 1,
                amountMl = rules.glassMl, offersChoice = i == 0,
            )
        }

        moments += waterMoments(t, rules, anchors, walkRoles.size, if (rules.teaCountsAsFluid) t.tea.coerceIn(0, 6) * rules.glassMl else 0)

        val plan = DayPlan(
            date = req.date, dayType = type, anchors = anchors, targets = t, rules = rules, moments = moments,
            sleep = req.sleep, generatedAt = req.now ?: req.date.atTime(anchors.wake.toLocalTime()),
            seed = req.date.toEpochDay(), offsets = req.offsets,
        )
        val placed = Placement.place(plan, req.now)
        return placed.copy(moments = placed.moments.map { it.copy(originalTime = it.time) })
    }

    /**
     * Fixed glasses first (waking up, lunch, after each walk, dinner) as long as they fit in the target, then regular
     * glasses of 200 to 250 ml for the rest.
     */
    private fun waterMoments(t: Targets, r: Rules, a: Anchors, walks: Int, teaFluid: Int): List<Moment> {
        if (t.waterMl <= 0) return emptyList()
        val budget = (t.waterMl - teaFluid).coerceAtLeast(0)
        val out = ArrayList<Moment>()
        var sum = 0
        fun keep(m: Moment) { out += m; sum += m.amountMl }
        val wake = Moment(id = "water-wake", kind = Kind.WATER, role = Role.WATER_WAKE, amountMl = r.wakeWaterMl)
        if (budget in 100 until r.wakeWaterMl) { keep(wake.copy(amountMl = budget)); return out }
        if (budget >= r.wakeWaterMl) keep(wake)
        val fixed = buildList<Moment> {
            add(Moment(id = "water-lunch", kind = Kind.WATER, role = Role.WATER_LUNCH, amountMl = r.mealWaterMl))
            repeat(walks) { i ->
                add(Moment(id = "water-walk-${i + 1}", kind = Kind.WATER, role = Role.WATER_AFTER_WALK, ordinal = i + 1,
                    amountMl = r.walkWaterMl, cold = true, linkedTo = "walk-${i + 1}"))
            }
            if (a.dinner != null) add(Moment(id = "water-dinner", kind = Kind.WATER, role = Role.WATER_DINNER, amountMl = r.mealWaterMl))
        }
        for (m in fixed) if (sum + m.amountMl <= budget) keep(m)
        val rest = budget - sum
        val count = if (rest < 100) 0 else maxOf(1, (rest / 225.0).roundToInt())
        if (count == 0 && rest > 0 && out.isNotEmpty()) {
            val first = out.first()
            out[0] = first.copy(amountMl = first.amountMl + rest)
        }
        repeat(count) { i ->
            out += Moment(
                id = "water-${i + 1}", kind = Kind.WATER, role = Role.WATER_REGULAR, ordinal = i + 1,
                amountMl = r.glassMl, cold = i % 2 == 1, offersChoice = i == count / 2,
            )
        }
        return out
    }

    // ---- Changes. Each returns the rebalanced plan. ----

    fun rebalance(plan: DayPlan, now: LocalDateTime?): DayPlan = Placement.place(plan, now).bump()

    /** Moves a moment to [time] and pins it there; the rest of the day moves around it. */
    fun move(plan: DayPlan, id: String, time: LocalDateTime, now: LocalDateTime?): DayPlan {
        val m = plan.moment(id) ?: return plan
        if (m.status == Status.DONE) return plan
        val moved = m.copy(time = time.roundTo(5), pinned = true, status = Status.PLANNED, unplaced = null)
        return rebalance(plan.replace(moved), now)
    }

    fun unpin(plan: DayPlan, id: String, now: LocalDateTime?): DayPlan {
        val m = plan.moment(id) ?: return plan
        return rebalance(plan.replace(m.copy(pinned = false)), now)
    }

    /** Back to the original proposal: nothing pinned, no conversions. Done moments and busy periods stay. */
    fun resetProposal(plan: DayPlan, now: LocalDateTime?): DayPlan = rebalance(
        plan.copy(moments = plan.moments.filter { it.role != Role.EXTRA || it.status == Status.DONE }.map {
            if (it.status == Status.DONE) it
            else it.copy(pinned = false, convertedByUser = false, amountPinned = false, shiftCount = 0, smaller = false,
                status = if (it.status == Status.SKIPPED) Status.PLANNED else it.status, time = it.originalTime ?: it.time)
        }),
        now,
    )

    /**
     * Marks a moment done at [at]. [now] is the current time when [at] lies in the past ("gedaan om 9:10", ticked off
     * later); the rest of the day is then placed from [now] on.
     */
    fun markDone(
        plan: DayPlan, id: String, at: LocalDateTime, choice: String? = null,
        extraWaterMl: Int = 0, extraMovement: Int = 0, amountMl: Int? = null, asKind: Kind? = null,
        now: LocalDateTime? = null,
    ): DayPlan {
        val m = plan.moment(id) ?: return plan
        val done = m.copy(
            kind = asKind ?: m.kind,
            status = Status.DONE, doneAt = at, choice = choice, extraWaterMl = extraWaterMl,
            extraMovement = extraMovement, amountMl = amountMl ?: m.amountMl, unplaced = null,
            time = m.time ?: at,
        )
        return rebalance(plan.replace(done), maxOf(at, now ?: at))
    }

    /** Corrects when a done moment really happened (the coffee was at 9:10, not when it was ticked off). */
    fun setDoneTime(plan: DayPlan, id: String, at: LocalDateTime, now: LocalDateTime?): DayPlan {
        val m = plan.moment(id) ?: return plan
        if (m.status != Status.DONE) return plan
        return rebalance(plan.replace(m.copy(doneAt = at.withSecond(0).withNano(0))), now)
    }

    /**
     * The day started at another time than planned: woke up earlier or later. [anchors] are the day's fixed points for
     * the new wake-up time. What is done and what the user moved stays where it is; every other moment moves along with
     * the wake-up time and is then placed again from [now] on, so a moment that has now passed counts as missed.
     */
    fun changeWake(plan: DayPlan, anchors: Anchors, now: LocalDateTime?): DayPlan {
        val delta = minutesBetween(plan.anchors.wake, anchors.wake)
        val moments = plan.moments.map { m ->
            val open = m.status == Status.PLANNED || m.status == Status.MISSED
            if (!open || m.pinned || m.role == Role.EXTRA) m
            else {
                val t = (m.originalTime ?: m.time)?.plusMinutes(delta)
                m.copy(status = Status.PLANNED, time = t, originalTime = t, shiftCount = 0, unplaced = null)
            }
        }
        return rebalance(plan.copy(anchors = anchors, moments = moments), now)
    }

    /** How the night probably was, from the hours of sleep: under 6 bad, under 7 okay, otherwise good. */
    fun sleepFromMinutes(minutes: Long): SleepQuality = when {
        minutes < 6 * 60 -> SleepQuality.BAD
        minutes < 7 * 60 -> SleepQuality.OKAY
        else -> SleepQuality.GOOD
    }

    fun undoDone(plan: DayPlan, id: String, now: LocalDateTime?): DayPlan {
        val m = plan.moment(id) ?: return plan
        if (m.role == Role.EXTRA) return rebalance(plan.copy(moments = plan.moments - m), now)
        val back = m.copy(status = Status.PLANNED, doneAt = null, choice = null, extraWaterMl = 0, extraMovement = 0,
            shiftCount = 0, time = m.time ?: m.originalTime)
        // When undone after its time, put it back on its time so it shows as overdue rather than vanishing.
        return rebalance(plan.replace(back.copy(pinned = back.time != null && now != null && back.time < now)), now)
    }

    fun skip(plan: DayPlan, id: String, now: LocalDateTime?): DayPlan {
        val m = plan.moment(id) ?: return plan
        return rebalance(plan.replace(m.copy(status = Status.SKIPPED, pinned = false)), now)
    }

    /** "Later": the moment moves [minutes] on from now, and the rest of the day follows. */
    fun snooze(plan: DayPlan, id: String, minutes: Int, now: LocalDateTime): DayPlan {
        val m = plan.moment(id) ?: return plan
        val target = now.plusMinutes(minutes.toLong()).ceilTo(5)
        val snoozed = m.copy(time = target, pinned = true, status = Status.PLANNED, originalTime = m.originalTime ?: m.time)
        return rebalance(plan.replace(snoozed), now)
    }

    fun convertToDecafTea(plan: DayPlan, id: String, now: LocalDateTime?): DayPlan {
        val m = plan.moment(id) ?: return plan
        val tea = if (m.role == Role.COFFEE) m.copy(convertedByUser = true, kind = Kind.TEA, tea = TeaType.ROOIBOS, amountMl = plan.rules.glassMl)
        else m.copy(tea = TeaType.ROOIBOS)
        return rebalance(plan.replace(tea), now)
    }

    fun setAmount(plan: DayPlan, id: String, ml: Int, now: LocalDateTime?): DayPlan {
        val m = plan.moment(id) ?: return plan
        return rebalance(plan.replace(m.copy(amountMl = ml, amountPinned = true)), now)
    }

    fun useSmallerVersion(plan: DayPlan, id: String, exerciseId: String?, now: LocalDateTime?): DayPlan {
        val m = plan.moment(id) ?: return plan
        val smaller = when (m.kind) {
            Kind.WALK -> m.copy(smaller = true, durationMin = 5)
            Kind.MOVEMENT -> m.copy(smaller = true, durationMin = 2, exerciseId = exerciseId ?: m.exerciseId)
            Kind.WATER, Kind.TEA -> m.copy(smaller = true, amountMl = (m.amountMl / 2).coerceAtLeast(100), amountPinned = true)
            Kind.COFFEE -> m
        }
        return rebalance(plan.replace(smaller.copy(status = Status.PLANNED, shiftCount = 0)), now)
    }

    fun swapExercise(plan: DayPlan, id: String, exerciseId: String, durationMin: Int, now: LocalDateTime?): DayPlan {
        val m = plan.moment(id) ?: return plan
        return rebalance(plan.replace(m.copy(exerciseId = exerciseId, durationMin = durationMin)), now)
    }

    fun addBusy(plan: DayPlan, busy: BusyPeriod, now: LocalDateTime?): DayPlan =
        rebalance(plan.copy(busy = (plan.busy.filterNot { it.id == busy.id } + busy).sortedBy { it.start }), now)

    fun removeBusy(plan: DayPlan, id: String, now: LocalDateTime?): DayPlan =
        rebalance(plan.copy(busy = plan.busy.filterNot { it.id == id }), now)

    /**
     * Something done outside the plan (an energizer). It counts towards the day, and a later moment of the same kind
     * that is close by moves on or, when that target is already reached, drops out.
     */
    fun addExtra(
        plan: DayPlan, kind: Kind, at: LocalDateTime, label: String, amountMl: Int = 0, durationMin: Int = 0,
        exerciseId: String? = null, extraWaterMl: Int = 0, extraMovement: Int = 0, bonus: Boolean = false,
    ): DayPlan {
        var id = "extra-%02d%02d".format(at.hour, at.minute)
        while (plan.moment(id) != null) id += "b"
        val extra = Moment(
            id = id, kind = kind, role = Role.EXTRA, time = at, originalTime = at, status = Status.DONE, doneAt = at,
            amountMl = amountMl, durationMin = durationMin, exerciseId = exerciseId, label = label,
            extraWaterMl = extraWaterMl, extraMovement = extraMovement, fromEnergizer = true, bonus = bonus,
        )
        if (bonus) return rebalance(plan.copy(moments = plan.moments + extra), at)
        var next = plan.copy(moments = plan.moments + extra)
        val progress = Progress.of(next)
        val reached = when (kind) {
            Kind.MOVEMENT -> progress.movement.done >= progress.movement.target
            Kind.WALK -> progress.walks.done >= progress.walks.target
            Kind.WATER -> progress.waterMl.done >= progress.waterMl.target
            Kind.TEA -> progress.tea.done >= progress.tea.target
            Kind.COFFEE -> progress.coffee.done >= progress.coffee.target
        }
        val window = if (kind == Kind.WATER) 45L else 90L
        val close = next.moments.filter {
            it.isOpen && it.kind == kind && !it.pinned && it.role != Role.EXTRA && it.time != null &&
                it.time >= at && minutesBetween(at, it.time) <= window
        }.minByOrNull { it.time!! }
        if (close != null && (reached || kind == Kind.WATER)) {
            next = next.replace(close.copy(status = Status.SKIPPED, unplaced = Unplaced.TARGET_REACHED))
        }
        return rebalance(next, at)
    }

    /** The day has started: with how you slept, as a quality for the planner and as the score you gave. */
    fun checkIn(plan: DayPlan, sleep: SleepQuality?, score: Int? = plan.sleepScore): DayPlan =
        plan.copy(sleep = sleep, sleepScore = score, checkedIn = true).bump()

    private fun DayPlan.bump() = copy(revision = revision + 1)
}
