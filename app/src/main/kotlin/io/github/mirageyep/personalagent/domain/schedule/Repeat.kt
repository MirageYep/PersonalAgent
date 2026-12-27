package io.github.mirageyep.personalagent.domain.schedule

import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.MonthDay
import java.time.temporal.ChronoUnit

/** The ways a reminder can come back. Its days and its time are those of its first date. */
enum class Repeat {
    DAILY,
    WEEKDAYS,
    WEEKLY,
    MONTHLY,
    YEARLY;

    /** [first] itself need not be one of the times: a Saturday is none for [WEEKDAYS]. */
    fun from(first: LocalDateTime): Recurrence {
        val time = first.toLocalTime().truncatedTo(ChronoUnit.MINUTES)
        return when (this) {
            DAILY -> Recurrence.daily(time)
            WEEKDAYS -> Recurrence.Weekly(weekdays, time)
            WEEKLY -> Recurrence.Weekly(setOf(first.dayOfWeek), time)
            MONTHLY -> Recurrence.Monthly(first.dayOfMonth, time)
            YEARLY -> Recurrence.Yearly(MonthDay.from(first), time)
        }
    }

    companion object {
        private val weekdays = DayOfWeek.entries.filter { it <= DayOfWeek.FRIDAY }.toSet()

        /** Null for chosen days of the week, which only tasks have. */
        fun of(recurrence: Recurrence): Repeat? = when (recurrence) {
            is Recurrence.Monthly -> MONTHLY

            is Recurrence.Yearly -> YEARLY

            is Recurrence.Weekly ->
                when {
                    recurrence.days.size == DayOfWeek.entries.size -> DAILY
                    recurrence.days == weekdays -> WEEKDAYS
                    recurrence.days.size == 1 -> WEEKLY
                    else -> null
                }
        }
    }
}
