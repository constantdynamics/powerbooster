package nl.constantdynamics.powerbooster.planner

data class Count(val done: Int, val target: Int) {
    val fraction: Float get() = if (target <= 0) 1f else (done.toFloat() / target).coerceIn(0f, 1f)
    val reached: Boolean get() = done >= target
}

data class Progress(
    val coffee: Count,
    val waterMl: Count,
    val movement: Count,
    val walks: Count,
    val tea: Count,
    val momentsDone: Int,
    val momentsTotal: Int,
) {
    val dayFraction: Float get() = if (momentsTotal == 0) 0f else momentsDone.toFloat() / momentsTotal

    fun of(kind: Kind): Count = when (kind) {
        Kind.COFFEE -> coffee; Kind.WATER -> waterMl; Kind.TEA -> tea; Kind.MOVEMENT -> movement; Kind.WALK -> walks
    }

    /** How far behind a category is relative to the others, 0 = on track. Used to favour options. */
    fun lag(kind: Kind): Float = 1f - of(kind).fraction

    companion object {
        fun of(plan: DayPlan): Progress {
            val r = plan.rules
            val done = plan.moments.filter { it.status == Status.DONE && !it.isBreather }
            val counted = plan.moments.filter { it.status != Status.SKIPPED && it.role != Role.MICRO_STANDUP && !(it.isOpen && it.time == null) }
            val coffeePlanned = plan.moments.count { it.role == Role.COFFEE && it.kind == Kind.COFFEE && it.status != Status.SKIPPED && !(it.isOpen && it.time == null) } +
                plan.moments.count { it.role == Role.EXTRA && it.kind == Kind.COFFEE }
            return Progress(
                coffee = Count(done.count { it.kind == Kind.COFFEE }, minOf(plan.targets.coffee, coffeePlanned)),
                waterMl = Count(done.filter { Water.isFluid(it, r) }.sumOf { it.amountMl } + done.sumOf { it.extraWaterMl }, plan.targets.waterMl),
                movement = Count(done.count { it.kind == Kind.MOVEMENT && it.role != Role.MICRO_STANDUP && it.extraMovement == 0 } + done.sumOf { it.extraMovement }, plan.targets.movement),
                walks = Count(done.count { it.kind == Kind.WALK }, plan.targets.walks),
                tea = Count(done.count { it.kind == Kind.TEA }, plan.targets.tea),
                momentsDone = done.count { it.role != Role.MICRO_STANDUP },
                momentsTotal = counted.size,
            )
        }
    }
}
