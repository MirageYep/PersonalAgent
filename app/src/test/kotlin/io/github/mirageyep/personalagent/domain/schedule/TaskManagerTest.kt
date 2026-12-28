package io.github.mirageyep.personalagent.domain.schedule

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.domain.chat.text
import io.github.mirageyep.personalagent.domain.llm.ErrorDetails
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.NetKind
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.ScheduledTask
import io.github.mirageyep.personalagent.domain.model.TaskResult
import io.github.mirageyep.personalagent.domain.model.TaskRun
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.domain.notify.TaskNotice
import io.github.mirageyep.personalagent.domain.reminders.AlarmKey
import io.github.mirageyep.personalagent.testing.ChatWorld
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testTask
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** When tasks run, and what becomes of them (PLAN §9.5.2). The chat core is the real one. */
class TaskManagerTest {
    private lateinit var w: ChatWorld
    private var zone = ZoneId.of("Europe/Berlin")

    /** The phone's clock when a test starts; its tasks come at 07:30. */
    private var start = at("2026-12-28T06:00")

    private fun at(local: String): Long = LocalDateTime.parse(local).atZone(zone).toInstant().toEpochMilli()

    private fun taskTest(block: suspend TestScope.() -> Unit) = runTest {
        w = ChatWorld(this) { start + currentTime }
        w.models.rows.value = listOf(testModel(pricing = null))
        w.profile.profile.value = UserProfile(timeZoneId = zone.id)
        block()
    }

    private val TestScope.now get() = start + currentTime

    /** Changes the clock without time passing. */
    private fun TestScope.setClock(local: String) {
        start = at(local) - currentTime
    }

    private fun alarm(id: String = "task"): String? = w.alarms.alarms[AlarmKey(TaskManager.KIND, id)]?.let(::local)

    private fun local(at: Long) = Instant.ofEpochMilli(at).atZone(zone).toLocalDateTime().toString()

    /** Lets time pass until the alarm of a task, and delivers it as Android does. */
    private suspend fun TestScope.ring(id: String = "task", manager: TaskManager = w.tasks) {
        val at = checkNotNull(w.alarms.alarms.remove(AlarmKey(TaskManager.KIND, id))) { "no alarm for $id" }
        advanceTimeBy(maxOf(0, at - now))
        manager.onAlarm(id)
        runCurrent()
    }

    private fun task(id: String = "task") = w.taskRows.rows.value.single { it.id == id }

    private val state: TaskRun get() = task().run

    private val chats: List<Conversation> get() = w.conversations.conversations.value.values.toList()

    private val notices: List<TaskNotice> get() = w.notifier.tasks

    private fun fail(error: LlmError = LlmError.Network(NetKind.DNS)) {
        w.gateway.reply = { throw error }
    }

    private fun answer(text: String = "The news.") {
        w.gateway.reply = {
            emit(StreamEvent.TextDelta(text))
            emit(StreamEvent.Completed(StopReason.END_TURN, null))
        }
    }

    /** Replies wait until the returned one is completed. */
    private fun hold(): CompletableDeferred<Unit> {
        val go = CompletableDeferred<Unit>()
        w.gateway.reply = {
            emit(StreamEvent.TextDelta("The news."))
            go.await()
            emit(StreamEvent.Completed(StopReason.END_TURN, null))
        }
        return go
    }

    @Test
    fun `a task runs at its time in a new chat, tells the user, and waits for the next day`() = taskTest {
        assertThat(w.tasks.save(testTask())).isTrue()
        assertThat(alarm()).isEqualTo("2026-12-28T07:30")
        val go = hold()
        ring()
        assertThat(w.tasks.running.value).containsExactly("task")
        assertThat(w.work.kept).containsExactly("task")
        val chat = chats.single()
        assertThat(state).isEqualTo(
            TaskRun(
                since = now,
                attempt = 2,
                retryAt = now + TaskManager.LEASE_MS,
                lastDay = LocalDate.parse("2026-12-28"),
                lastChatId = chat.id,
                lastMessageId = w.conversations.messagesOf(chat.id).first().id
            )
        )
        assertThat(alarm()).isEqualTo("2026-12-28T08:00")
        assertThat(notices).isEmpty()

        val began = now
        go.complete(Unit)
        runCurrent()
        assertThat(w.tasks.running.value).isEmpty()
        assertThat(w.work.kept).isEmpty()
        assertThat(state).isEqualTo(
            TaskRun(
                since = began,
                lastDay = LocalDate.parse("2026-12-28"),
                lastAt = now,
                lastResult = TaskResult.DONE,
                lastChatId = chat.id
            )
        )
        assertThat(notices).containsExactly(TaskNotice("task", "Morning news", chat.id, "The news."))
        assertThat(alarm()).isEqualTo("2026-12-29T07:30")

        ring()
        assertThat(chats).hasSize(2)
        assertThat(alarm()).isEqualTo("2026-12-30T07:30")
    }

    @Test
    fun `alarms and restarts of the schedule during a run start no second one`() = taskTest {
        w.tasks.save(testTask())
        val go = hold()
        ring()
        w.tasks.onAlarm("task")
        w.tasks.rescheduleAll()
        advanceTimeBy(9 * 60_000)
        // The lease: 30 minutes after the alarm, 21 after now. Its alarm only renews it.
        assertThat(alarm()).isEqualTo("2026-12-28T08:00")
        w.alarms.alarms.clear()
        w.tasks.onAlarm("task")
        assertThat(alarm()).isEqualTo("2026-12-28T08:09")
        assertThat(state.retryAt).isEqualTo(at("2026-12-28T08:09"))
        go.complete(Unit)
        runCurrent()
        assertThat(w.gateway.streamed).hasSize(1)
        assertThat(notices).hasSize(1)
        assertThat(alarm()).isEqualTo("2026-12-29T07:30")
    }

    @Test
    fun `nothing but an alarm starts a run`() = taskTest {
        w.tasks.save(testTask())
        advanceTimeBy(2 * 60 * 60_000)
        w.alarms.alarms.clear() // as after a restart of the phone
        w.tasks.rescheduleAll()
        runCurrent()
        assertThat(w.gateway.streamed).isEmpty()
        assertThat(alarm()).isEqualTo("2026-12-28T08:00:30")
        ring()
        assertThat(w.gateway.streamed).hasSize(1)
        assertThat(state.lastDay).isEqualTo(LocalDate.parse("2026-12-28"))
    }

    @Test
    fun `a time that passed too long ago is skipped, and only the task says so`() = taskTest {
        w.tasks.save(testTask())
        setClock("2026-12-28T13:31")
        w.tasks.rescheduleAll()
        assertThat(state).isEqualTo(TaskRun(since = now, lastAt = now, lastResult = TaskResult.SKIPPED))
        assertThat(alarm()).isEqualTo("2026-12-29T07:30")
        assertThat(notices).isEmpty()
        // The same when the alarm itself comes that late. What the last run left stays.
        ring()
        val chat = chats.single().id
        setClock("2026-12-30T20:00")
        w.tasks.onAlarm("task")
        assertThat(state.lastResult to state.lastChatId).isEqualTo(TaskResult.SKIPPED to chat)
        assertThat(alarm()).isEqualTo("2026-12-31T07:30")
        assertThat(w.gateway.streamed).hasSize(1)
    }

    @Test
    fun `in quiet hours a result makes no sound`() = taskTest {
        w.tasks.save(testTask())
        w.settings.update { it.copy(quietFrom = 7 * 60, quietTo = 8 * 60) }
        ring()
        w.settings.update { it.copy(quietTo = 7 * 60) }
        ring()
        assertThat(notices.map { it.silent }).containsExactly(true, false).inOrder()
    }

    @Test
    fun `a week without a word from the user is skipped for good and in silence`() = taskTest {
        w.tasks.save(testTask().copy(withWeek = true))
        ring()
        assertThat(state.run { lastResult to lastDay }).isEqualTo(TaskResult.SKIPPED to LocalDate.parse("2026-12-28"))
        assertThat(alarm()).isEqualTo("2026-12-29T07:30")
        assertThat(w.tasks.runNow("task")).isNull()
        assertThat(notices).isEmpty()
        assertThat(w.gateway.streamed).isEmpty()
    }

    @Test
    fun `without a network three more attempts follow in the same chat, and one notification at the end`() = taskTest {
        w.tasks.save(testTask())
        fail()
        ring()
        for (next in listOf("2026-12-28T07:40", "2026-12-28T08:10", "2026-12-28T09:10")) {
            assertThat(alarm()).isEqualTo(next)
            assertThat(notices).isEmpty()
            ring()
        }
        val chat = chats.single()
        assertThat(w.gateway.streamed).hasSize(4)
        assertThat(w.conversations.messagesOf(chat.id)).hasSize(2)
        assertThat(state.run { listOf(attempt, retryAt, failures, lastResult, lastChatId) })
            .containsExactly(0, null, 1, TaskResult.FAILED, chat.id).inOrder()
        assertThat(notices).containsExactly(TaskNotice("task", "Morning news", chat.id, failed = true))
        assertThat(alarm()).isEqualTo("2026-12-29T07:30")
    }

    @Test
    fun `an attempt that works settles the run`() = taskTest {
        w.tasks.save(testTask())
        fail()
        ring()
        answer()
        ring()
        assertThat(state.run { listOf(attempt, retryAt, failures, lastResult) })
            .containsExactly(0, null, 0, TaskResult.DONE).inOrder()
        assertThat(notices.map { it.text }).containsExactly("The news.")
        assertThat(w.conversations.messagesOf(chats.single().id).last().text()).isEqualTo("The news.")
        assertThat(alarm()).isEqualTo("2026-12-29T07:30")
    }

    @Test
    fun `there is no attempt after the time limit`() = taskTest {
        w.tasks.save(testTask())
        fail()
        setClock("2026-12-28T13:20")
        w.tasks.onAlarm("task")
        runCurrent()
        assertThat(alarm()).isEqualTo("2026-12-28T13:30")
        ring()
        assertThat(state.lastResult).isEqualTo(TaskResult.FAILED)
        assertThat(alarm()).isEqualTo("2026-12-29T07:30")

        // Also when the phone was off while an attempt waited.
        ring()
        assertThat(alarm()).isEqualTo("2026-12-29T07:40")
        setClock("2026-12-29T18:00")
        w.tasks.rescheduleAll()
        assertThat(alarm()).isEqualTo("2026-12-29T18:00:30")
        ring()
        assertThat(w.gateway.streamed).hasSize(3)
        assertThat(state.failures to alarm()).isEqualTo(2 to "2026-12-30T07:30")
    }

    @Test
    fun `other errors fail at once, and the third run in a row that fails pauses the task`() = taskTest {
        w.tasks.save(testTask())
        fail(LlmError.Unauthorized(ErrorDetails(401)))
        repeat(3) { ring() }
        assertThat(w.gateway.streamed).hasSize(3)
        assertThat(notices.map { it.failed to it.paused })
            .containsExactly(true to false, true to false, true to true).inOrder()
        assertThat(task().enabled).isFalse()
        assertThat(alarm()).isNull()

        // Resumed, it has three again. A good one starts the count anew.
        w.tasks.setEnabled("task", true)
        ring()
        ring()
        assertThat(state.failures).isEqualTo(2)
        answer()
        ring()
        assertThat(state.failures to task().enabled).isEqualTo(0 to true)
    }

    @Test
    fun `when Android refuses every time, the run never started, and that pauses nothing`() = taskTest {
        w.tasks.save(testTask())
        w.work.allowed = false
        repeat(4) { ring() }
        assertThat(chats).isEmpty()
        assertThat(w.gateway.streamed).isEmpty()
        assertThat(state.run { Triple(lastResult, failures, lastChatId) })
            .isEqualTo(Triple(TaskResult.REFUSED, 0, null))
        assertThat(notices).containsExactly(TaskNotice("task", "Morning news", chatId = null, failed = true))
        assertThat(alarm()).isEqualTo("2026-12-29T07:30")

        // When an earlier attempt did start, the run has failed, and its chat says why.
        w.work.allowed = true
        fail()
        ring()
        w.work.allowed = false
        repeat(3) { ring() }
        assertThat(state.run { Triple(lastResult, failures, lastChatId) })
            .isEqualTo(Triple(TaskResult.FAILED, 1, chats.single().id))
    }

    /** Another process: it knows only what was stored. */
    private fun TestScope.restarted(runner: TaskRunner, scope: CoroutineScope) = TaskManager(
        w.taskRows,
        w.alarms,
        { runner },
        w.notifier,
        w.conversations,
        w.profile,
        w.settings,
        Clock { now },
        scope
    )

    @Test
    fun `a run whose process dies every time ends after four attempts`() = taskTest {
        w.tasks.save(testTask())
        val stuck =
            object : BackgroundWork {
                override suspend fun keep(id: String, block: suspend () -> Unit) = awaitCancellation()
            }
        val attempts = mutableListOf<Int>()
        repeat(4) {
            val process = CoroutineScope(StandardTestDispatcher(testScheduler))
            val manager =
                restarted(TaskRunner(stuck, w.startup, w.coordinator, w.conversations, w.week, w.journal), process)
            manager.rescheduleAll()
            ring(manager = manager)
            assertThat(manager.running.value).containsExactly("task")
            attempts += state.attempt
            process.cancel()
        }
        assertThat(attempts).containsExactly(2, 3, 4, 5).inOrder()
        w.tasks.rescheduleAll()
        ring()
        assertThat(state.lastResult to state.attempt).isEqualTo(TaskResult.REFUSED to 0)
        assertThat(w.tasks.running.value).isEmpty()
        assertThat(alarm()).isEqualTo("2026-12-29T07:30")
    }

    @Test
    fun `the next process goes on in the chat of the one that died`() = taskTest {
        w.tasks.save(testTask())
        val go = hold()
        ring()
        val chat = chats.single().id
        // What the next process finds: startup marks the reply.
        val reply = w.conversations.messagesOf(chat).last()
        w.coordinator.stop(chat)
        go.complete(Unit)
        runCurrent()
        w.conversations.saveMessage(reply.copy(status = MessageStatus.INTERRUPTED))
        val day = LocalDate.parse("2026-12-28")
        val run = TaskRun(at("2026-12-28T07:30"), attempt = 2, at("2026-12-28T08:00"), day, lastChatId = chat)
        w.taskRows.saveTask(task().copy(run = run))
        answer("The news, whole.")
        val runner = TaskRunner(w.work, w.startup, w.coordinator, w.conversations, w.week, w.journal)
        val manager = restarted(runner, this)
        manager.rescheduleAll()
        assertThat(alarm()).isEqualTo("2026-12-28T08:00")
        ring(manager = manager)
        assertThat(chats).hasSize(1)
        assertThat(state.lastResult to state.lastChatId).isEqualTo(TaskResult.DONE to chat)
        assertThat(notices.last().text).isEqualTo("The news, whole.")
    }

    @Test
    fun `run now opens its chat, leaves the schedule alone and is not repeated`() = taskTest {
        w.tasks.save(testTask())
        val before = state
        val go = hold()
        val chat = w.tasks.runNow("task")
        assertThat(chats.map { it.id }).containsExactly(chat)
        assertThat(w.tasks.runNow("task")).isNull() // it is running
        go.complete(Unit)
        runCurrent()
        assertThat(state).isEqualTo(before.copy(lastAt = now, lastResult = TaskResult.DONE, lastChatId = chat))
        // It is 06:00, in quiet hours.
        assertThat(notices)
            .containsExactly(TaskNotice("task", "Morning news", chat, "The news.", byHand = true, silent = true))
        assertThat(alarm()).isEqualTo("2026-12-28T07:30")

        fail()
        repeat(3) { w.tasks.runNow("task") }
        runCurrent()
        assertThat(state.run { listOf(lastResult, failures, attempt, retryAt) })
            .containsExactly(TaskResult.FAILED, 0, 0, null).inOrder()
        assertThat(task().enabled).isTrue()
        assertThat(alarm()).isEqualTo("2026-12-28T07:30")

        w.tasks.setEnabled("task", false)
        answer()
        assertThat(w.tasks.runNow("task")).isNotNull()
        runCurrent()
        assertThat(state.lastResult to alarm()).isEqualTo(TaskResult.DONE to null)
        assertThat(w.tasks.runNow("unknown")).isNull()
    }

    @Test
    fun `run now settles a date that waits for another attempt only when it goes well`() = taskTest {
        w.tasks.save(testTask())
        fail()
        ring()
        val waiting = state
        w.tasks.runNow("task")
        runCurrent()
        assertThat(state).isEqualTo(waiting)
        assertThat(alarm()).isEqualTo("2026-12-28T07:40")
        answer()
        val chat = w.tasks.runNow("task")
        runCurrent()
        assertThat(state.run { listOf(attempt, retryAt, lastResult, lastChatId) })
            .containsExactly(0, null, TaskResult.DONE, chat).inOrder()
        assertThat(alarm()).isEqualTo("2026-12-29T07:30")
    }

    @Test
    fun `a date that comes during a run by hand waits for its end`() = taskTest {
        w.tasks.save(testTask())
        setClock("2026-12-28T07:29")
        val go = hold()
        w.tasks.runNow("task")
        ring()
        assertThat(w.gateway.streamed).hasSize(1)
        assertThat(alarm()).isEqualTo("2026-12-28T08:00")
        go.complete(Unit)
        runCurrent()
        assertThat(alarm()).isEqualTo("2026-12-28T07:30:30")
        ring()
        assertThat(w.gateway.streamed).hasSize(2)
        assertThat(state.lastDay).isEqualTo(LocalDate.parse("2026-12-28"))
    }

    @Test
    fun `a change counts from now, and only new times can bring a second run on the same day`() = taskTest {
        w.tasks.save(testTask())
        ring()
        assertThat(state.lastResult).isEqualTo(TaskResult.DONE)
        val created = task().createdAt
        advanceTimeBy(60_000)
        w.tasks.save(task().copy(prompt = "Two pieces will do.", createdAt = 1))
        assertThat(task().run { listOf(prompt, createdAt, updatedAt) })
            .containsExactly("Two pieces will do.", created, now).inOrder()
        assertThat(alarm()).isEqualTo("2026-12-29T07:30")
        w.tasks.save(task().copy(schedule = "weekly 1234567 09:00"))
        assertThat(alarm()).isEqualTo("2026-12-28T09:00")
        // What passed before the change does not count.
        w.tasks.save(task().copy(schedule = "weekly 1234567 07:00"))
        assertThat(alarm()).isEqualTo("2026-12-29T07:00")
    }

    @Test
    fun `a run goes on when its task is changed or paused, but no longer decides about the next one`() = taskTest {
        w.tasks.save(testTask())
        val go = hold()
        ring()
        w.tasks.save(task().copy(schedule = "weekly 1234567 07:31"))
        ring() // the new time comes while it is still going on
        assertThat(w.gateway.streamed).hasSize(1)
        go.complete(Unit)
        runCurrent()
        assertThat(state.run { Triple(lastResult, lastDay, retryAt) }).isEqualTo(Triple(TaskResult.DONE, null, null))
        assertThat(alarm()).isEqualTo("2026-12-28T07:31:30")
        fail()
        ring()
        assertThat(w.gateway.streamed).hasSize(2)
        assertThat(state.attempt).isEqualTo(2)

        // Paused while an attempt waits: it does not come.
        w.tasks.setEnabled("task", false)
        assertThat(state.attempt to state.retryAt).isEqualTo(0 to null)
        assertThat(alarm()).isNull()
        w.tasks.onAlarm("task")
        runCurrent()
        assertThat(w.gateway.streamed).hasSize(2)
        // Resumed, it does not run a second time on that day.
        w.tasks.setEnabled("task", true)
        assertThat(alarm()).isEqualTo("2026-12-29T07:31")
    }

    @Test
    fun `a failure after a change does not count, and brings no further attempt`() = taskTest {
        w.tasks.save(testTask())
        val go = CompletableDeferred<Unit>()
        w.gateway.reply = {
            go.await()
            throw LlmError.Network(NetKind.RESET)
        }
        ring()
        w.tasks.save(task().copy(prompt = "Something else"))
        go.complete(Unit)
        runCurrent()
        assertThat(state.run { listOf(lastResult, failures, attempt, retryAt) })
            .containsExactly(TaskResult.FAILED, 0, 0, null).inOrder()
        assertThat(notices.single().failed).isTrue()
        assertThat(alarm()).isEqualTo("2026-12-29T07:30")
    }

    @Test
    fun `deleting a task stops its run and keeps its chats`() = taskTest {
        w.tasks.save(testTask())
        val go = hold()
        ring()
        w.tasks.delete("task")
        go.complete(Unit)
        runCurrent()
        assertThat(w.taskRows.rows.value).isEmpty()
        assertThat(w.tasks.running.value).isEmpty()
        assertThat(w.alarms.alarms).isEmpty()
        assertThat(notices).isEmpty()
        assertThat(w.conversations.messagesOf(chats.single().id).last().status).isEqualTo(MessageStatus.CANCELLED)
        w.tasks.onAlarm("task")
        runCurrent()
        assertThat(w.gateway.streamed).hasSize(1)
    }

    @Test
    fun `when the user stops it or goes on by themselves, nothing more comes`() = taskTest {
        w.tasks.save(testTask())
        hold()
        ring()
        w.coordinator.stop(chats.single().id)
        runCurrent()
        assertThat(state.lastResult to alarm()).isEqualTo(TaskResult.STOPPED to "2026-12-29T07:30")

        fail()
        ring()
        assertThat(alarm()).isEqualTo("2026-12-29T07:40")
        answer("Hello!")
        w.coordinator.send(state.lastChatId!!, "Leave it.")
        runCurrent()
        ring()
        assertThat(state.lastResult to alarm()).isEqualTo(TaskResult.STOPPED to "2026-12-30T07:30")
        assertThat(state.failures).isEqualTo(0)
        assertThat(notices).isEmpty()
    }

    @Test
    fun `after a good run older chats without an answer from the user go to the archive`() = taskTest {
        w.tasks.save(testTask())
        repeat(4) { ring() }
        val (unread, answered, pinned, newest) = chats.sortedBy { it.createdAt }
        assertThat(listOf(unread, answered, pinned).map { it.archived }).containsExactly(true, true, true)
        assertThat(newest.archived).isFalse()
        w.coordinator.send(answered.id, "Tell me more")
        w.conversations.updateConversation(pinned.id) { it.copy(archived = false, pinned = true) }
        runCurrent()
        fail(LlmError.Unauthorized(ErrorDetails(401)))
        ring()
        // A run that failed changes nothing.
        assertThat(chats.first { it.id == newest.id }.archived).isFalse()
        answer()
        ring()
        assertThat(chats.filter { !it.archived }.map { it.id })
            .containsExactly(answered.id, pinned.id, state.lastChatId)
    }

    @Test
    fun `two tasks at one time run one after the other`() = taskTest {
        w.tasks.save(testTask("a"))
        w.tasks.save(testTask("b"))
        val go = hold()
        ring("a")
        ring("b")
        assertThat(w.tasks.running.value).containsExactly("a", "b")
        assertThat(chats.map { it.taskId }).containsExactly("a")
        go.complete(Unit)
        runCurrent()
        assertThat(chats.map { it.taskId }).containsExactly("a", "b")
        assertThat(notices.map { it.taskId }).containsExactly("a", "b").inOrder()
    }

    @Test
    fun `whatever happens to clock and zone, no date runs twice`() = taskTest {
        w.tasks.save(testTask())
        ring()
        // Back by a few hours, and by more.
        setClock("2026-12-28T05:00")
        w.tasks.rescheduleAll()
        assertThat(alarm()).isEqualTo("2026-12-29T07:30")
        assertThat(state.since).isEqualTo(now)
        // Forward again: late, but not too late.
        setClock("2026-12-29T09:00")
        w.tasks.rescheduleAll()
        ring()
        assertThat(chats).hasSize(2)
        // To Tokyo, where the 30th begins earlier, and on to Los Angeles, where it is the 29th.
        zone = ZoneId.of("Asia/Tokyo")
        w.profile.profile.value = UserProfile(timeZoneId = zone.id)
        w.tasks.rescheduleAll()
        assertThat(alarm()).isEqualTo("2026-12-30T07:30")
        ring()
        assertThat(state.lastDay).isEqualTo(LocalDate.parse("2026-12-30"))
        zone = ZoneId.of("America/Los_Angeles")
        w.profile.profile.value = UserProfile(timeZoneId = zone.id)
        w.tasks.rescheduleAll()
        assertThat(local(now)).startsWith("2026-12-29T14:30")
        assertThat(alarm()).isEqualTo("2026-12-31T07:30")
        assertThat(chats).hasSize(3)
    }

    @Test
    fun `an attempt that waits survives a changed clock`() = taskTest {
        w.tasks.save(testTask())
        fail()
        ring()
        assertThat(alarm()).isEqualTo("2026-12-28T07:40")
        setClock("2026-12-28T04:00")
        w.tasks.onAlarm("task") // too early now
        assertThat(alarm()).isEqualTo("2026-12-28T05:00")
        assertThat(w.gateway.streamed).hasSize(1)
        setClock("2026-12-28T08:30")
        w.tasks.rescheduleAll()
        assertThat(alarm()).isEqualTo("2026-12-28T08:30:30")
        answer()
        ring()
        assertThat(state.lastResult to chats.size).isEqualTo(TaskResult.DONE to 1)
    }

    @Test
    fun `a schedule that this version cannot read never runs`() = taskTest {
        for (schedule in listOf("hourly 1 07:30", "yearly 12-28 07:30")) {
            w.taskRows.rows.value = listOf(testTask().copy(schedule = schedule))
            w.alarms.alarms[AlarmKey(TaskManager.KIND, "task")] = now
            w.tasks.rescheduleAll()
            assertWithMessage(schedule).that(alarm()).isNull()
            w.tasks.onAlarm("task")
            runCurrent()
        }
        assertThat(w.gateway.streamed).isEmpty()
    }

    @Test
    fun `there are 20 tasks at most, and old ones can still be changed`() = taskTest {
        repeat(ScheduledTask.MAX_TASKS) { assertThat(w.tasks.save(testTask("t$it"))).isTrue() }
        assertThat(w.tasks.save(testTask("one more"))).isFalse()
        assertThat(w.tasks.save(task("t3").copy(name = "Changed"))).isTrue()
        assertThat(w.taskRows.rows.value).hasSize(20)
        assertThat(task("t3").name).isEqualTo("Changed")
    }

    @Test
    fun `delete everything stops all runs and leaves no alarm`() = taskTest {
        w.tasks.save(testTask("a"))
        w.tasks.save(testTask("b"))
        hold()
        ring("a")
        val opened = async { w.tasks.runNow("b") }
        runCurrent()
        assertThat(w.tasks.running.value).containsExactly("a", "b")
        w.tasks.cancelAll()
        assertThat(w.alarms.alarms).isEmpty()
        assertThat(w.tasks.running.value).isEmpty()
        assertThat(w.work.kept).isEmpty()
        assertThat(chats.map { w.conversations.messagesOf(it.id).last().status }.toSet())
            .containsExactly(MessageStatus.CANCELLED)
        assertThat(opened.await()).isNotNull()
        assertThat(notices).isEmpty()
    }

    @Test
    fun `handling an alarm takes 8 seconds at most`() = taskTest {
        w.tasks.save(testTask())
        val slow =
            object : BackgroundWork {
                override suspend fun keep(id: String, block: suspend () -> Unit) = awaitCancellation()
            }
        val process = CoroutineScope(StandardTestDispatcher(testScheduler))
        val manager = restarted(TaskRunner(slow, w.startup, w.coordinator, w.conversations, w.week, w.journal), process)
        advanceTimeBy(at("2026-12-28T07:30") - now)
        val before = currentTime
        launch { manager.onAlarm("task") }.join()
        assertThat(currentTime - before).isEqualTo(8_000)
        process.cancel()
    }
}
