package io.github.mirageyep.personalagent.domain.tools.everyday

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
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

    private val DUE = Regex("""^(\d{4}-\d{2}-\d{2})[T ](\d{2}:\d{2}(?::\d{2})?)(Z|[+-]\d{2}:?\d{2})?$""")
    private val dueFormat = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy 'at' HH:mm", Locale.ENGLISH)
    private val nowFormat = DateTimeFormatter.ofPattern("EEEE HH:mm", Locale.ENGLISH)

    /**
     * A due time as a model writes it: local time in [zone] ("2026-12-24T18:00", also with a space or seconds), or an
     * instant with "Z" or an offset. A local time in a daylight-saving gap moves forward; in an overlap the earlier
     * offset is used. Null when it does not parse.
     */
    fun parseDue(text: String, zone: ZoneId): Instant? {
        val m = DUE.matchEntire(text.trim()) ?: return null
        val (date, time, offset) = m.destructured
        return try {
            val local = LocalDateTime.parse("${date}T$time")
            if (offset.isEmpty()) {
                ZonedDateTime.ofLocal(local, zone, null).toInstant()
            } else {
                val normalized = if (offset == "Z" ||
                    ':' in offset
                ) {
                    offset
                } else {
                    offset.substring(0, 3) + ":" + offset.substring(3)
                }
                OffsetDateTime.of(local, ZoneOffset.of(normalized)).toInstant()
            }
        } catch (e: DateTimeException) {
            null
        }
    }

    /** "Tuesday, 24 December 2026 at 18:00". */
    fun due(atMillis: Long, zone: ZoneId): String = dueFormat.format(Instant.ofEpochMilli(atMillis).atZone(zone))

    /** "Tuesday 18:05". */
    fun weekdayTime(atMillis: Long, zone: ZoneId): String =
        nowFormat.format(Instant.ofEpochMilli(atMillis).atZone(zone))

    /** "in 5 minutes", "in 2 hours 10 minutes", "in 5 days 3 hours" (rounded up to the minute). */
    fun relative(fromMillis: Long, toMillis: Long): String {
        val minutes = maxOf(1L, (toMillis - fromMillis + 59_999) / 60_000)
        fun unit(n: Long, word: String) = "$n $word" + if (n == 1L) "" else "s"
        return when {
            minutes < 60 -> "in " + unit(minutes, "minute")

            minutes < 24 * 60 -> "in " + unit(minutes / 60, "hour") +
                (minutes % 60).let { if (it > 0) " " + unit(it, "minute") else "" }

            else -> "in " + unit(minutes / (24 * 60), "day") +
                ((minutes % (24 * 60)) / 60).let { if (it > 0) " " + unit(it, "hour") else "" }
        }
    }

    /** `yyyy-MM-dd HH:mm` in [zone], for note dates. */
    fun shortDateTime(atMillis: Long, zone: ZoneId): String =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT).format(Instant.ofEpochMilli(atMillis).atZone(zone))
}
