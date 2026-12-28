package io.github.mirageyep.personalagent.core.ui

import android.content.Context
import android.icu.text.DateFormat as IcuDateFormat
import android.icu.util.TimeZone
import android.text.format.DateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import java.util.Locale

/** 340 → "340", 1234 → "1.2K", 1200000 → "1.2M"; null → "?". */
fun compactTokens(count: Number?): String {
    val n = count?.toLong() ?: return "?"
    return when {
        n >= 1_000_000 -> oneDecimal(n / 1_000_000.0) + "M"
        n >= 1_000 -> oneDecimal(n / 1_000.0) + "K"
        else -> n.toString()
    }
}

private fun oneDecimal(v: Double) = String.format(Locale.ROOT, "%.1f", v).removeSuffix(".0")

/** A day in the reader's language and the device's time zone, such as "Dec 22, 2026". */
fun mediumDate(atMillis: Long): String =
    mediumDate(Instant.ofEpochMilli(atMillis).atZone(ZoneId.systemDefault()).toLocalDate())

fun mediumDate(date: LocalDate): String = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(date)

/** With its day of the week, such as "Mon, Dec 28". */
fun shortDay(context: Context, date: LocalDate): String = formatted(context, "EEEMMMd", date.atStartOfDay())

/** The same to be read aloud, such as "Monday, December 28". */
fun longDay(context: Context, date: LocalDate): String = formatted(context, "EEEEMMMMd", date.atStartOfDay())

/** "7:30 AM" or "07:30": with 12 or 24 hours, as Android's clock is set. */
fun clockTime(context: Context, time: LocalTime): String = withHours(context, "", LocalDate.ofEpochDay(0).atTime(time))

fun clockTime(context: Context, atMillis: Long): String = withHours(context, "", moment(atMillis))

/** The same with its day of the week, such as "Tue 6:00 PM". */
fun weekdayTime(context: Context, atMillis: Long): String = withHours(context, "EEE", moment(atMillis))

/** The same with its date, such as "Dec 22, 2026, 6:00 PM". */
fun dateTime(context: Context, atMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    withHours(context, "yMMMd", moment(atMillis, zone))

private fun moment(atMillis: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDateTime =
    LocalDateTime.ofInstant(Instant.ofEpochMilli(atMillis), zone)

/** Android's own formatter, because its patterns have letters that java.time does not know on every version. */
private fun withHours(context: Context, date: String, moment: LocalDateTime): String =
    formatted(context, date + if (DateFormat.is24HourFormat(context)) "Hm" else "hm", moment)

private fun formatted(context: Context, skeleton: String, moment: LocalDateTime): String {
    val format = IcuDateFormat.getInstanceForSkeleton(skeleton, context.resources.configuration.locales[0])
    // The moment is already that of the right zone, so it must not be moved again.
    format.timeZone = TimeZone.GMT_ZONE
    return format.format(Date(moment.toInstant(ZoneOffset.UTC).toEpochMilli()))
}
