package io.github.mirageyep.personalagent.domain.schedule

import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.MonthDay
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

/**
 * When something comes back (PLAN §9.5.2): on days of the week, a day of the month or a date of the year, at one time of
 * the user's clock. So it comes at most once a day, and 07:30 stays 07:30 after a flight or when the clocks change.
 */
sealed interface Recurrence {
    val time: LocalTime

    fun isOn(date: LocalDate): Boolean

    /** The text it is stored as; [parse] reads it. Backups contain it, so a form never changes. */
    fun encode(): String

    /** The same days at another [time]. */
    fun at(time: LocalTime): Recurrence = when (this) {
        is Weekly -> copy(time = time)
        is Monthly -> copy(time = time)
        is Yearly -> copy(time = time)
    }

    /** All seven [days] are every day. */
    data class Weekly(val days: Set<DayOfWeek>, override val time: LocalTime) : Recurrence {
        init {
            require(days.isNotEmpty())
        }

        override fun isOn(date: LocalDate) = date.dayOfWeek in days

        override fun encode() = "weekly ${days.map { it.value }.sorted().joinToString("")} ${HOUR.format(time)}"
    }

    /** In a month without this [day] it comes on the last one. */
    data class Monthly(val day: Int, override val time: LocalTime) : Recurrence {
        init {
            require(day in 1..31)
        }

        override fun isOn(date: LocalDate) = date.dayOfMonth == minOf(day, date.lengthOfMonth())

        override fun encode() = "monthly $day ${HOUR.format(time)}"
    }

    /** Only for reminders. 29 February comes on the 28th in the other years. */
    data class Yearly(val date: MonthDay, override val time: LocalTime) : Recurrence {
        override fun isOn(date: LocalDate) = date == this.date.atYear(date.year)

        override fun encode() = "yearly ${DAY.format(date)} ${HOUR.format(time)}"
    }

    /** The first time after [after]; none on the date [notOn]. */
    fun next(after: Instant, zone: ZoneId, notOn: LocalDate? = null): Instant =
        generateSequence(after.atZone(zone).toLocalDate().minusDays(1)) { it.plusDays(1) }
            .filter { isOn(it) && it != notOn }
            .map { on(it, zone) }
            .first { it > after }

    /** The moment on [date]. A time that the clocks skip moves forward; one that comes twice counts the first time. */
    fun on(date: LocalDate, zone: ZoneId): Instant = ZonedDateTime.ofLocal(date.atTime(time), zone, null).toInstant()

    /** Until when what is due on [date] may still start: 6 hours later for something daily, at most 24 for the rest. */
    fun latest(date: LocalDate, zone: ZoneId): Instant {
        val due = on(date, zone)
        return due + minOf(Duration.between(due, next(due, zone)).dividedBy(4), MAX_LATE)
    }

    /**
     * What is to be done [now], when everything up to [since] was dealt with and [lastDay] has had its turn. Of
     * several times that passed meanwhile only the newest counts.
     */
    fun slot(since: Instant, lastDay: LocalDate?, now: Instant, zone: ZoneId): Slot {
        val next = next(now, zone, notOn = lastDay)
        val from = since.atZone(zone).toLocalDate().minusDays(1)
        val day =
            generateSequence(now.atZone(zone).toLocalDate().plusDays(1)) { it.minusDays(1) }
                .takeWhile { it >= from }
                .firstOrNull { isOn(it) && it != lastDay && on(it, zone) > since && on(it, zone) <= now }
                ?: return Slot.Wait(next)
        return if (now <= latest(day, zone)) Slot.Due(day, on(day, zone)) else Slot.Missed(next)
    }

    companion object {
        private val MAX_LATE = Duration.ofHours(24)
        private val HOUR = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT)
        private val DAY = DateTimeFormatter.ofPattern("MM-dd", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT)

        fun daily(time: LocalTime) = Weekly(DayOfWeek.entries.toSet(), time)

        /** Null for a text that this version does not know, for example from a backup of a later one. */
        fun parse(text: String?): Recurrence? = try {
            val words = text.orEmpty().split(' ')
            require(words.size == 3)
            val (kind, on, at) = words
            val time = LocalTime.parse(at, HOUR)
            when (kind) {
                "weekly" -> Weekly(on.mapTo(LinkedHashSet()) { DayOfWeek.of(it.digitToInt()) }, time)
                "monthly" -> Monthly(on.toInt(), time)
                "yearly" -> Yearly(MonthDay.parse(on, DAY), time)
                else -> null
            }
        } catch (e: DateTimeException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}

/** What a [Recurrence] asks for at a moment. */
sealed interface Slot {
    /** Nothing before [at]. */
    data class Wait(val at: Instant) : Slot

    /** Its time on [day] has come: [at]. */
    data class Due(val day: LocalDate, val at: Instant) : Slot

    /** It is too late for its last time. */
    data class Missed(val next: Instant) : Slot
}
