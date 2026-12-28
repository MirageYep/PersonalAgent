package io.github.mirageyep.personalagent.feature.tasks

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.model.TaskResult
import io.github.mirageyep.personalagent.domain.model.TaskRun
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.domain.schedule.Recurrence
import io.github.mirageyep.personalagent.testing.ChatWorld
import io.github.mirageyep.personalagent.testing.testConversation
import io.github.mirageyep.personalagent.testing.testTask
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

/** The Tasks page's scheduled tasks and reminders (PLAN §9.5.2). */
@OptIn(ExperimentalCoroutinesApi::class)
class TasksViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val zone = ZoneId.of("Europe/Berlin")
    private val now = at("2026-12-28T06:00")
    private lateinit var w: ChatWorld

    private fun at(local: String): Long = LocalDateTime.parse(local).atZone(zone).toInstant().toEpochMilli()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.model(prepare: suspend ChatWorld.() -> Unit = {}): TasksViewModel {
        w = ChatWorld(backgroundScope) { now }
        w.profile.profile.value = UserProfile(timeZoneId = zone.id)
        backgroundScope.launch { w.prepare() }
        val vm =
            TasksViewModel(
                w.conversations,
                w.settings,
                w.coordinator,
                w.reminderRows,
                w.reminders,
                w.taskRows,
                w.tasks,
                w.profile,
                w.notifier,
                Clock { now }
            )
        backgroundScope.launch { vm.state.collect {} }
        runCurrent()
        return vm
    }

    private val TasksViewModel.row get() = state.value.scheduled.single()

    private fun next(row: ScheduledUi) =
        row.next?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDateTime().toString() }

    @Test
    fun `a task shows when it runs next, in the user's zone`() = runTest(dispatcher) {
        val vm = model { tasks.save(testTask()) }
        assertThat(next(vm.row)).isEqualTo("2026-12-28T07:30")
        assertThat(vm.row.zoneId).isEqualTo("Europe/Berlin")
        assertThat(vm.row.paused).isFalse()
        vm.setEnabled("task", false)
        assertThat(vm.row.paused).isTrue()
        assertThat(vm.row.next).isNull()
        vm.setEnabled("task", true)
        w.profile.profile.value = UserProfile(timeZoneId = "Asia/Tokyo")
        runCurrent()
        // 07:30 in Tokyo was hours ago.
        assertThat(Instant.ofEpochMilli(vm.row.next!!)).isEqualTo(Instant.parse("2026-12-28T22:30:00Z"))
    }

    @Test
    fun `the row says what the last run left behind`() = runTest(dispatcher) {
        val day = LocalDate.of(2026, 12, 27)
        val run = TaskRun(since = now, lastDay = day, lastAt = now)

        fun row(run: TaskRun, chats: Set<String> = emptySet(), running: Boolean = false, enabled: Boolean = true) =
            TasksViewModel.row(
                testTask().copy(run = run, enabled = enabled),
                running,
                chats,
                Instant.ofEpochMilli(now),
                zone
            )
        assertThat(row(run.copy(lastResult = TaskResult.DONE)).problem).isNull()
        assertThat(row(run.copy(lastResult = TaskResult.STOPPED)).problem).isNull()
        for (bad in listOf(TaskResult.FAILED, TaskResult.SKIPPED, TaskResult.REFUSED)) {
            assertThat(row(run.copy(lastResult = bad)).problem).isEqualTo(bad)
            assertThat(row(run.copy(lastResult = bad), running = true).problem).isNull()
        }
        // Its chat can be opened as long as it exists.
        assertThat(row(run.copy(lastChatId = "c"), chats = setOf("c")).chatId).isEqualTo("c")
        assertThat(row(run.copy(lastChatId = "c")).chatId).isNull()
        // Another attempt comes before the next date.
        assertThat(next(row(run.copy(attempt = 2, retryAt = at("2026-12-28T06:10"))))).isEqualTo("2026-12-28T06:10")
        // The clock was set back.
        assertThat(next(row(run.copy(since = at("2027-01-05T00:00"))))).isEqualTo("2026-12-28T07:30")
        // A schedule of a later version.
        val unknown = TasksViewModel.row(testTask().copy(schedule = "hourly"), false, emptySet(), Instant.now(), zone)
        assertThat(unknown.paused).isTrue()
        assertThat(unknown.next).isNull()
    }

    @Test
    fun `a chat that is deleted can no longer be opened`() = runTest(dispatcher) {
        val vm =
            model {
                conversations.saveConversation(testConversation("c", now))
                taskRows.saveTask(testTask().copy(run = TaskRun(since = now, lastChatId = "c")))
            }
        assertThat(vm.row.chatId).isEqualTo("c")
        w.conversations.deleteConversation("c")
        runCurrent()
        assertThat(vm.row.chatId).isNull()
    }

    @Test
    fun `Run now opens the new chat, and the row shows that it runs`() = runTest(dispatcher) {
        val vm = model { tasks.save(testTask()) }
        val answer = CompletableDeferred<Unit>()
        w.gateway.reply = {
            emit(StreamEvent.TextDelta("Good news."))
            answer.await()
            emit(StreamEvent.Completed(StopReason.END_TURN, null))
        }
        val opened = mutableListOf<String>()
        vm.runNow("task") { opened += it }
        runCurrent()
        val chat = w.conversations.conversations.value.values.single()
        assertThat(opened).containsExactly(chat.id)
        assertThat(vm.row.running).isTrue()
        // Once at a time.
        vm.runNow("task") { opened += it }
        runCurrent()
        assertThat(opened).hasSize(1)
        answer.complete(Unit)
        runCurrent()
        assertThat(vm.row.running).isFalse()
        assertThat(vm.row.chatId).isEqualTo(chat.id)
        assertThat(next(vm.row)).isEqualTo("2026-12-28T07:30")
        vm.deleteTask("task")
        runCurrent()
        assertThat(vm.state.value.scheduled).isEmpty()
        assertThat(w.conversations.conversations.value).hasSize(1)
    }

    @Test
    fun `reminders are written and changed by hand`() = runTest(dispatcher) {
        val vm = model()
        val first = Instant.ofEpochMilli(at("2026-12-29T09:00"))
        vm.saveReminder(null, "Water the plants", first, Recurrence.parse("weekly 25 09:00"))
        runCurrent()
        val made = vm.state.value.reminders.single()
        assertThat(made.text).isEqualTo("Water the plants")
        assertThat(made.conversationId).isNull()
        assertThat(made.zoneId).isEqualTo(zone.id)
        assertThat(made.repeat?.encode()).isEqualTo("weekly 25 09:00")
        vm.saveReminder(made.id, "Water them", first.plusSeconds(60), null)
        runCurrent()
        val changed = vm.state.value.reminders.single()
        assertThat(changed).isEqualTo(made.copy(text = "Water them", dueAt = made.dueAt + 60_000, repeat = null))
    }

    @Test
    fun `there is room for 100 reminders, and missed ones do not count`() = runTest(dispatcher) {
        fun reminder(i: Int, status: ReminderStatus) =
            Reminder("r$i", "Text", now + i, zone.id, status, createdAt = now, updatedAt = now)
        val vm =
            model {
                repeat(99) { reminderRows.save(reminder(it, ReminderStatus.PENDING)) }
                repeat(5) { reminderRows.save(reminder(200 + it, ReminderStatus.MISSED)) }
            }
        assertThat(vm.state.value.remindersFull).isFalse()
        w.reminderRows.save(reminder(99, ReminderStatus.PENDING))
        runCurrent()
        assertThat(vm.state.value.remindersFull).isTrue()
    }
}
