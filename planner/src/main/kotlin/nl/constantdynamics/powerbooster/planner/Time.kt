package nl.constantdynamics.powerbooster.planner

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/*
 * All time arithmetic uses java.time. Times are only turned into text by the UI, never computed as text.
 * The serializers below store them as ISO strings purely for persistence.
 */

object LocalTimeSerializer : KSerializer<LocalTime> {
    override val descriptor = PrimitiveSerialDescriptor("LocalTime", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalTime) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): LocalTime = LocalTime.parse(decoder.decodeString())
}

object LocalDateSerializer : KSerializer<LocalDate> {
    override val descriptor = PrimitiveSerialDescriptor("LocalDate", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): LocalDate = LocalDate.parse(decoder.decodeString())
}

object LocalDateTimeSerializer : KSerializer<LocalDateTime> {
    override val descriptor = PrimitiveSerialDescriptor("LocalDateTime", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalDateTime) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): LocalDateTime = LocalDateTime.parse(decoder.decodeString())
}

/** Whole minutes from [a] to [b] on the wall clock (negative when [b] is earlier). */
fun minutesBetween(a: LocalDateTime, b: LocalDateTime): Long = ChronoUnit.MINUTES.between(a, b)

/** Rounds up to the next multiple of [step] minutes (seconds dropped). */
fun LocalDateTime.ceilTo(step: Int): LocalDateTime {
    val base = truncatedTo(ChronoUnit.MINUTES)
    val extra = if (base != this) 1 else 0
    val m = base.hour * 60 + base.minute + extra
    val rounded = ((m + step - 1) / step) * step
    return base.toLocalDate().atStartOfDay().plusMinutes(rounded.toLong())
}

/** Rounds to the nearest multiple of [step] minutes. */
fun LocalDateTime.roundTo(step: Int): LocalDateTime {
    val base = truncatedTo(ChronoUnit.MINUTES)
    val m = base.hour * 60 + base.minute
    val rounded = ((m + step / 2) / step) * step
    return base.toLocalDate().atStartOfDay().plusMinutes(rounded.toLong())
}

fun maxOf(a: LocalDateTime, b: LocalDateTime): LocalDateTime = if (a >= b) a else b
fun minOf(a: LocalDateTime, b: LocalDateTime): LocalDateTime = if (a <= b) a else b

/** The midpoint between two wall-clock times. */
fun mid(a: LocalDateTime, b: LocalDateTime): LocalDateTime = a.plusMinutes(minutesBetween(a, b) / 2)

/**
 * [time] minus [hours] of real elapsed time in [zone]. Across a daylight-saving change this differs from plain
 * wall-clock subtraction; the caffeine limit is about how long caffeine has to wear off, so real time counts.
 */
fun minusRealHours(time: LocalDateTime, hours: Int, zone: ZoneId): LocalDateTime =
    time.atZone(zone).minus(Duration.ofHours(hours.toLong())).withZoneSameInstant(zone).toLocalDateTime()
