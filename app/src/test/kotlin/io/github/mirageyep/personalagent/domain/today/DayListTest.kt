package io.github.mirageyep.personalagent.domain.today

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.MemoryStatus
import io.github.mirageyep.personalagent.domain.model.MemoryType
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.model.TaskResult
import io.github.mirageyep.personalagent.domain.model.TaskRun
import io.github.mirageyep.personalagent.testing.testMemory
import io.github.mirageyep.personalagent.testing.testTask
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Test

/** The lines of "My day" (PLAN §9.5.3). */
class DayListTest {
    private val zone = ZoneId.of("America/New_York")

    private fun at(time: String) = LocalDateTime.parse(time).atZone(zone).toInstant()

    private fun reminder(text: String, time: String, status: ReminderStatus = ReminderStatus.PENDING) =
        Reminder(text, text, at(time).toEpochMilli(), "UTC", status, createdAt = 0, updatedAt = 0)

    private fun task(name: String, time: String, result: TaskResult?) = testTask(name).copy(
        name = name,
        run = TaskRun(lastAt = at(time).toEpochMilli(), lastResult = result, lastChatId = "c", lastMessageId = "m")
    )

    private val noon = "2026-12-28T12:00"

    private fun DayList.names() = lines.map {
        when (it) {
            is DayLine.Due -> it.text
            is DayLine.Result -> it.name
            is DayLine.Goal -> it.text
        }
    }

    @Test
    fun `missed reminders come first, then the next ones of today, and the rest is counted`() {
        val list =
            DayList.of(
                listOf(
                    reminder("late", "2026-12-28T23:59"),
                    reminder("evening", "2026-12-28T19:30"),
                    reminder("tomorrow", "2026-12-29T00:00"),
                    reminder("missed", "2026-12-28T08:00", ReminderStatus.MISSED),
                    reminder("came", "2026-12-28T09:00", ReminderStatus.FIRED),
                    reminder("about to come", "2026-12-28T11:59"),
                    reminder("missed yesterday", "2026-12-27T08:00", ReminderStatus.MISSED),
                    reminder("soon", "2026-12-28T12:01"),
                    reminder("night", "2026-12-28T22:00")
                ),
                emptyList(),
                emptyList(),
                at(noon),
                zone
            )
        assertThat(list.names()).containsExactly("missed", "soon", "evening").inOrder()
        assertThat((list.lines[0] as DayLine.Due).missed).isTrue()
        assertThat(list.more).isEqualTo(2)
        assertThat(list.until).isEqualTo(at("2026-12-28T12:01").toEpochMilli())
        assertThat(list.day.toString()).isEqualTo("2026-12-28")
    }

    @Test
    fun `the two newest results of today show, also failed ones`() {
        val list =
            DayList.of(
                emptyList(),
                listOf(
                    task("first", "2026-12-28T06:00", TaskResult.DONE),
                    task("refused", "2026-12-28T07:00", TaskResult.REFUSED),
                    task("stopped", "2026-12-28T10:00", TaskResult.STOPPED),
                    task("skipped", "2026-12-28T10:00", TaskResult.SKIPPED),
                    task("news", "2026-12-28T07:31", TaskResult.DONE),
                    task("yesterday", "2026-12-27T23:59", TaskResult.DONE),
                    testTask("never")
                ),
                emptyList(),
                at(noon),
                zone
            )
        assertThat(list.names()).containsExactly("news", "refused").inOrder()
        val news = list.lines[0] as DayLine.Result
        assertThat(news)
            .isEqualTo(DayLine.Result("news", at("2026-12-28T07:31").toEpochMilli(), failed = false, "c", "m"))
        assertThat((list.lines[1] as DayLine.Result).failed).isTrue()
        // Nothing else comes today.
        assertThat(list.until).isEqualTo(at("2026-12-29T00:00").toEpochMilli())
    }

    @Test
    fun `the goals take turns, and sensitive ones never show`() {
        val goals =
            listOf("run", "bake").map { testMemory(it, it, MemoryType.GOAL) } +
                testMemory("secret", "secret", MemoryType.GOAL).copy(sensitive = true) +
                testMemory("old", "old", MemoryType.GOAL, status = MemoryStatus.ARCHIVED) +
                testMemory("tea", "tea")
        val days =
            (24..27).map {
                DayList.of(emptyList(), emptyList(), goals, at("2026-12-${it}T12:00"), zone).names().single()
            }
        assertThat(days.take(2)).containsExactly("run", "bake")
        assertThat(days.drop(2)).isEqualTo(days.take(2))
        assertThat(DayList.of(emptyList(), emptyList(), emptyList(), at(noon), zone).lines).isEmpty()
    }

    @Test
    fun `a day of 23 hours ends at its own midnight`() {
        val list = DayList.of(emptyList(), emptyList(), emptyList(), at("2027-03-14T00:30"), zone)
        assertThat(list.until - at("2027-03-14T00:00").toEpochMilli()).isEqualTo(23 * 60 * 60_000L)
    }
}
