package io.github.mirageyep.personalagent.domain.schedule

import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.MonthDay
import java.time.temporal.ChronoUnit

/** The ways something can come back. For a reminder the days and the time are those of its first date. */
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
            WEEKDAYS -> Recurrence.Weekly(workdays, time)
            WEEKLY -> Recurrence.Weekly(setOf(first.dayOfWeek), time)
            MONTHLY -> Recurrence.Monthly(first.dayOfMonth, time)
            YEARLY -> Recurrence.Yearly(MonthDay.from(first), time)
        }
    }

    companion object {
        /** Monday to Friday. */
        val workdays: Set<DayOfWeek> = DayOfWeek.entries.filter { it <= DayOfWeek.FRIDAY }.toSet()

        /** Null for chosen days of the week, which only tasks have. */
        fun of(recurrence: Recurrence): Repeat? = when (recurrence) {
            is Recurrence.Monthly -> MONTHLY

            is Recurrence.Yearly -> YEARLY

            is Recurrence.Weekly ->
                when {
                    recurrence.days.size == DayOfWeek.entries.size -> DAILY
                    recurrence.days == workdays -> WEEKDAYS
                    recurrence.days.size == 1 -> WEEKLY
                    else -> null
                }
        }
    }
}
