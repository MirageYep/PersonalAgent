package io.github.mirageyep.personalagent.domain.usage

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The local days of a range (PLAN §9.4.22). SQL numbers the days by adding the zone's UTC offset to the time, so the
 * range is cut into [stretches] in which that offset does not change. The day of a clock change lies in two of them.
 */
data class UsageDays(
    val first: LocalDate,
    val last: LocalDate,
    val today: LocalDate,
    /** The chart and the list by date show months instead of days. */
    val monthly: Boolean,
    val zone: ZoneId,
    val stretches: List<UsageStretch>
) {
    val from: Long get() = stretches.first().from
    val until: Long get() = stretches.last().until

    /** What the chart has a bar for: each day, or the first days of the newest [MONTHS] months. */
    val bars: List<LocalDate>
        get() =
            if (monthly) {
                val newest = last.withDayOfMonth(1)
                val oldest = maxOf(first.withDayOfMonth(1), newest.minusMonths(MONTHS - 1L))
                generateSequence(oldest) { it.plusMonths(1) }.takeWhile { it <= newest }.toList()
            } else {
                generateSequence(first) { it.plusDays(1) }.takeWhile { it <= last }.toList()
            }

    /** The bar [day] belongs to. */
    fun barOf(day: LocalDate): LocalDate = if (monthly) day.withDayOfMonth(1) else day

    companion object {
        const val DAYS = 30
        const val MONTHS = 36

        /** [firstCall]: when the first call ever was made, which is where [UsageRange.ALL] starts. */
        fun of(range: UsageRange, now: Long, zone: ZoneId, firstCall: Long?): UsageDays {
            fun dayOf(at: Long) = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()

            // Not every day starts at midnight: where the clocks change then, it starts at 1:00.
            fun startOf(day: LocalDate) = day.atStartOfDay(zone).toInstant().toEpochMilli()

            val today = dayOf(now)
            val all = range == UsageRange.ALL
            val first =
                when (range) {
                    UsageRange.MONTH -> today.withDayOfMonth(1)
                    UsageRange.LAST_30_DAYS -> today.minusDays(DAYS - 1L)
                    UsageRange.ALL -> firstCall?.let(::dayOf)?.takeIf { it < today } ?: today
                }
            val last = if (range == UsageRange.MONTH) today.withDayOfMonth(today.lengthOfMonth()) else today
            val cut = cut(startOf(first), startOf(last.plusDays(1)), zone)
            // Calls made while the clock was ahead count too.
            val stretches = if (all) cut.dropLast(1) + cut.last().copy(until = Long.MAX_VALUE) else cut
            return UsageDays(first, last, today, monthly = all, zone, stretches)
        }

        private fun cut(from: Long, until: Long, zone: ZoneId): List<UsageStretch> = buildList {
            var start = from
            while (start < until) {
                val instant = Instant.ofEpochMilli(start)
                val change = zone.rules.nextTransition(instant)?.instant?.toEpochMilli() ?: until
                val end = minOf(change, until)
                add(UsageStretch(start, end, zone.rules.getOffset(instant).totalSeconds * 1_000L))
                start = end
            }
        }
    }
}
