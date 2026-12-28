package io.github.mirageyep.personalagent.domain.today

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.MemoryType
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.testing.MemMemories
import io.github.mirageyep.personalagent.testing.MemProfile
import io.github.mirageyep.personalagent.testing.MemReminders
import io.github.mirageyep.personalagent.testing.MemTasks
import io.github.mirageyep.personalagent.testing.testMemory
import io.github.mirageyep.personalagent.testing.testReminder
import io.github.mirageyep.personalagent.testing.testTask
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Test

class DayListsTest {
    private val now = Instant.parse("2026-12-28T10:00:00Z")

    @Test
    fun `it comes again for a reminder, a task, a goal and the zone`() = runTest {
        val reminders = MemReminders()
        val tasks = MemTasks()
        val memories = MemMemories()
        val profile = MemProfile(UserProfile(timeZoneId = "UTC"))
        DayLists(reminders, tasks, memories, profile).at.test {
            assertThat(awaitItem()(now).lines).isEmpty()
            reminders.save(testReminder("r1", dueAt = now.plusSeconds(60).toEpochMilli()))
            assertThat(awaitItem()(now).lines).hasSize(1)
            tasks.saveTask(testTask())
            assertThat(awaitItem()(now).lines).hasSize(1)
            memories.saveMemory(testMemory("g", "Run a marathon", MemoryType.GOAL))
            assertThat(awaitItem()(now).lines.last()).isEqualTo(DayLine.Goal("Run a marathon"))
            profile.update { it.copy(timeZoneId = "Asia/Tokyo") }
            assertThat(awaitItem()(now).zone.id).isEqualTo("Asia/Tokyo")
            // Nothing that the day depends on.
            profile.update { it.copy(preferredName = "Kim") }
            expectNoEvents()
        }
    }
}
