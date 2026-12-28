package io.github.mirageyep.personalagent.domain.widget

import io.github.mirageyep.personalagent.domain.today.DayLine
import io.github.mirageyep.personalagent.domain.today.DayList
import java.time.LocalDate
import java.time.ZoneId

/** What the widget "My day" shows (PLAN §9.6.5). */
sealed interface WidgetDay {
    val day: LocalDate
    val zone: ZoneId

    /** The same as the card on Home, in the same order. [more] counts reminders without a line. */
    data class Lines(override val day: LocalDate, override val zone: ZoneId, val lines: List<DayLine>, val more: Int) :
        WidgetDay {
        /**
         * What [places] rows can hold. If not everything fits, the goal goes first, and then the last row counts what
         * has none. A single place has the first line.
         */
        fun rows(places: Int): List<Row> {
            val reminders = lines.filterIsInstance<DayLine.Due>()
            val results = lines.filterIsInstance<DayLine.Result>()
            val goals = lines.filterIsInstance<DayLine.Goal>()
            val things =
                reminders.map(::Line) + listOfNotNull(More(more).takeIf { more > 0 }) + results.map(::Line)
            val all = things + goals.map(::Line)
            return when {
                all.size <= places -> all

                things.size <= places -> things

                places <= 1 -> things.take(1)

                else -> {
                    val shown = (reminders + results).take(places - 1)
                    shown.map(::Line) + More(more + reminders.size + results.size - shown.size)
                }
            }
        }
    }

    /** While details are hidden: no word of the user's. [next] is the next reminder of today. */
    data class Numbers(
        override val day: LocalDate,
        override val zone: ZoneId,
        val reminders: Int,
        val next: Long?,
        val results: Int
    ) : WidgetDay

    sealed interface Row

    data class Line(val line: DayLine) : Row

    /** So many reminders and results have no row. */
    data class More(val count: Int) : Row

    companion object {
        /** All rows that a day can have: three reminders, "more", two results and a goal. */
        const val MAX_ROWS = DayList.MAX_REMINDERS + 1 + DayList.MAX_RESULTS + 1

        fun of(list: DayList, hidden: Boolean, goals: Boolean): WidgetDay = if (hidden) {
            val end = list.day.plusDays(1).atStartOfDay(list.zone).toInstant().toEpochMilli()
            Numbers(
                list.day,
                list.zone,
                reminders = list.lines.count { it is DayLine.Due } + list.more,
                next = list.until.takeIf { it < end },
                results = list.holds.count { it is DayLine.Result }
            )
        } else {
            Lines(list.day, list.zone, list.lines.filter { goals || it !is DayLine.Goal }, list.more)
        }
    }
}
