package io.github.mirageyep.personalagent.core.ui

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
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
