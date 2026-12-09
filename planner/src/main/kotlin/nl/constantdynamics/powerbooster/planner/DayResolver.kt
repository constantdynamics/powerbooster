package nl.constantdynamics.powerbooster.planner

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Turns the settings for a date into the fixed points of that day. */
object DayResolver {

    fun rules(settings: Settings, date: LocalDate): Rules = Rules(
        caffeineLimitHours = settings.caffeineLimitHours.on(date.dayOfWeek).coerceIn(6, 10),
        firstCoffeeDelayMin = settings.firstCoffeeDelayMin.on(date.dayOfWeek).coerceIn(30, 150),
        glassMl = settings.glassMl.coerceIn(100, 500),
        teaCountsAsFluid = settings.teaCountsAsFluid,
    )

    fun anchors(
        settings: Settings,
        date: LocalDate,
        dayType: DayType,
        zone: ZoneId,
        actualWake: LocalTime? = null,
    ): Anchors {
        val day = date.dayOfWeek
        val wake = date.atTime(actualWake ?: settings.wake.on(day))
        val bed = bedAfter(date, settings.bed.on(day), wake)
        val lunch = clampInto(date.atTime(settings.lunch.on(day)), wake.plusMinutes(60), bed.minusHours(3))
        val dinner = if (settings.dinnerEnabled.on(day)) {
            val d = date.atTime(settings.dinner.on(day))
            if (d > lunch.plusHours(2) && d < bed.minusMinutes(60)) d else null
        } else null
        val work = dayType == DayType.OFFICE || dayType == DayType.HOME
        val workStart = if (work) maxOf(date.atTime(settings.workStart.on(day)), wake.plusMinutes(30)) else null
        val workEnd = if (work) {
            val e = date.atTime(settings.workEnd.on(day))
            if (workStart != null && e > workStart) e else null
        } else null
        val limitHours = settings.caffeineLimitHours.on(day).coerceIn(6, 10)
        return Anchors(
            wake = wake,
            bed = bed,
            lunch = lunch,
            dinner = dinner,
            workStart = if (workEnd != null) workStart else null,
            workEnd = workEnd,
            caffeineLimit = minusRealHours(bed, limitHours, zone),
            outdoorFrom = settings.outdoorFrom[dayType]?.let { date.atTime(it) }?.takeIf { it > wake && it < bed },
        )
    }

    /** Bedtime falls on the next calendar day when it is not later than waking up (e.g. 00:30). */
    fun bedAfter(date: LocalDate, bed: LocalTime, wake: LocalDateTime): LocalDateTime {
        var b = date.atTime(bed)
        if (b <= wake.plusHours(4)) b = b.plusDays(1)
        return b
    }

    /**
     * The plan day that [now] belongs to. Until shortly after a bedtime past midnight, the night still belongs to
     * the previous day.
     */
    fun planDateFor(now: LocalDateTime, settings: Settings): LocalDate {
        val yesterday = now.toLocalDate().minusDays(1)
        val yWake = yesterday.atTime(settings.wake.on(yesterday.dayOfWeek))
        val yBed = bedAfter(yesterday, settings.bed.on(yesterday.dayOfWeek), yWake)
        if (yBed.toLocalDate() == now.toLocalDate() && now < yBed.plusHours(1)) return yesterday
        return now.toLocalDate()
    }

    private fun clampInto(t: LocalDateTime, lo: LocalDateTime, hi: LocalDateTime): LocalDateTime =
        if (hi < lo) lo else if (t < lo) lo else if (t > hi) hi else t
}
