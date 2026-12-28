package io.github.mirageyep.personalagent.domain.widget

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.today.DayLine
import io.github.mirageyep.personalagent.domain.today.DayList
import io.github.mirageyep.personalagent.domain.widget.WidgetDay.Line
import io.github.mirageyep.personalagent.domain.widget.WidgetDay.More
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Test

class WidgetDayTest {
    private val day = LocalDate.of(2026, 12, 28)
    private val end = day.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    private fun due(n: Int, missed: Boolean = false) = DayLine.Due("due $n", end - n, missed)

    private fun result(n: Int) = DayLine.Result("result $n", end - n, false, "c", "m")

    private val goal = DayLine.Goal("goal")

    private fun list(vararg lines: DayLine, more: Int = 0, until: Long = end, holds: List<DayLine> = emptyList()) =
        DayList(day, ZoneOffset.UTC, lines.toList(), more, holds, until)

    private fun rows(list: DayList, places: Int, goals: Boolean = true) =
        (WidgetDay.of(list, hidden = false, goals) as WidgetDay.Lines).rows(places)

    @Test
    fun `a full day for every number of places`() {
        val full = list(due(1), due(2), due(3), result(1), result(2), goal, more = 4)
        val things = listOf(Line(due(1)), Line(due(2)), Line(due(3)), More(4), Line(result(1)), Line(result(2)))
        assertThat(rows(full, WidgetDay.MAX_ROWS)).isEqualTo(things + Line(goal))
        assertThat(rows(full, 6)).isEqualTo(things)
        assertThat(rows(full, 5)).isEqualTo(things.take(3) + Line(result(1)) + More(5))
        assertThat(rows(full, 4)).isEqualTo(things.take(3) + More(6))
        assertThat(rows(full, 3)).isEqualTo(things.take(2) + More(7))
        assertThat(rows(full, 2)).isEqualTo(things.take(1) + More(8))
        assertThat(rows(full, 1)).isEqualTo(things.take(1))
    }

    @Test
    fun `the goal goes first and is not counted, and shows only if the user wants it`() {
        assertThat(rows(list(due(1), result(1), goal), 2)).containsExactly(Line(due(1)), Line(result(1))).inOrder()
        assertThat(rows(list(goal), 1)).containsExactly(Line(goal))
        assertThat(rows(list(goal), 1, goals = false)).isEmpty()
        assertThat(rows(list(), 3)).isEmpty()
    }

    @Test
    fun `hidden details leave numbers and the next time, and no word`() {
        val next = end - 60_000
        val hidden =
            WidgetDay.of(
                list(
                    due(1, missed = true),
                    due(2),
                    due(3),
                    result(1),
                    result(2),
                    goal,
                    more = 2,
                    until = next,
                    holds = listOf(due(1), result(1), result(2), result(3), goal)
                ),
                hidden = true,
                goals = true
            )
        assertThat(hidden).isEqualTo(WidgetDay.Numbers(day, ZoneOffset.UTC, reminders = 5, next, results = 3))
        for (word in listOf("due", "result 1", "goal")) assertThat(hidden.toString()).doesNotContain(word)
        // Only a missed one is left.
        val missed = WidgetDay.of(list(due(1, missed = true)), hidden = true, goals = false)
        assertThat(missed).isEqualTo(WidgetDay.Numbers(day, ZoneOffset.UTC, reminders = 1, next = null, results = 0))
    }
}
