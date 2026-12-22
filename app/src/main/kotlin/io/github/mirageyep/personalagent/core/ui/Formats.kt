package io.github.mirageyep.personalagent.core.ui

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** A day in the reader's language and the device's time zone, such as "Dec 22, 2026". */
fun mediumDate(atMillis: Long): String =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(atMillis))
