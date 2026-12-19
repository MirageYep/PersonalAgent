package io.github.mirageyep.personalagent.domain.tools.everyday

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

/** Times as tools give them to models (PLAN §9.3.3): exact, unambiguous, in English. */
object TimeText {
    private val longDate = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy, HH:mm:ss", Locale.ENGLISH)

    /** What `get_time` returns. */
    fun now(atMillis: Long, zone: ZoneId): String {
        val instant = Instant.ofEpochMilli(atMillis).truncatedTo(ChronoUnit.SECONDS)
        val local = instant.atZone(zone)
        return DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(local) + "\n" +
            longDate.format(local) + " in ${zone.id} (${utcOffset(local.offset)})\n" +
            "UTC: " + DateTimeFormatter.ISO_INSTANT.format(instant)
    }

    /** "UTC+08:00", "UTC-03:30", "UTC+00:00". */
    fun utcOffset(offset: ZoneOffset): String {
        val total = offset.totalSeconds
        val minutes = abs(total) / 60
        val sign = if (total < 0) "-" else "+"
        return "UTC$sign%02d:%02d".format(Locale.ROOT, minutes / 60, minutes % 60)
    }

    /** `yyyy-MM-dd HH:mm` in [zone], for note dates. */
    fun shortDateTime(atMillis: Long, zone: ZoneId): String =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT).format(Instant.ofEpochMilli(atMillis).atZone(zone))
}
