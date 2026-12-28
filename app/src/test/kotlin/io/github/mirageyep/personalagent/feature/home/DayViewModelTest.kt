package io.github.mirageyep.personalagent.feature.home

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.today.DayLine
import io.github.mirageyep.personalagent.domain.today.DayLists
import io.github.mirageyep.personalagent.testing.ChatWorld
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DayViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var w: ChatWorld

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private suspend fun TestScope.viewModel(on: Boolean = true): DayViewModel {
        w = ChatWorld(this, AppSettings(activeModelRef = "m1", dayCard = on)) { currentTime }
        for ((id, at) in listOf("soon" to MINUTE, "later" to 3 * HOUR, "tomorrow" to DAY + HOUR)) {
            w.reminderRows.save(Reminder(id, id, at, "UTC", createdAt = 0, updatedAt = 0))
        }
        return DayViewModel(
            DayLists(w.reminderRows, w.taskRows, w.memories, w.profile),
            w.settings,
            w.conversations,
            w.briefs,
            w.writer,
            w.moments
        ) { currentTime }
    }

    @Test
    fun `it moves on when a reminder has passed, leaves when closed, and comes back the next day`() =
        runTest(dispatcher) {
            val vm = viewModel()
            vm.day.test {
                assertThat(awaitItem()).isNull()
                assertThat(awaitItem()!!.lines.map { (it as DayLine.Due).text }).containsExactly("soon", "later")
                val second = awaitItem()!!
                assertThat(currentTime).isAtLeast(MINUTE)
                assertThat(currentTime).isLessThan(2 * MINUTE)
                assertThat(second.lines.map { (it as DayLine.Due).text }).containsExactly("later")
                vm.close()
                assertThat(awaitItem()).isNull()
                assertThat((awaitItem()!!.lines.single() as DayLine.Due).text).isEqualTo("tomorrow")
                assertThat(currentTime).isAtLeast(DAY)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `there is none while it is off`() = runTest(dispatcher) {
        val vm = viewModel(on = false)
        vm.day.test {
            assertThat(awaitItem()).isNull()
            expectNoEvents()
        }
    }

    @Test
    fun `a result opens its chat, or the tasks page when that is gone`() = runTest(dispatcher) {
        val vm = viewModel()
        val chat = w.coordinator.startConversation("News")
        w.coordinator.awaitReply(chat)
        val opened = mutableListOf<String>()
        for (id in listOf(chat, "gone", null)) {
            vm.open(DayLine.Result("News", 0, false, id, "m"), { c, m -> opened += "$c $m" }, { opened += "tasks" })
            runCurrent()
        }
        assertThat(opened).containsExactly("$chat m", "tasks", "tasks").inOrder()
    }

    private companion object {
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
        const val DAY = 24 * HOUR
    }

    @Test
    fun `the sentences are written once Home shows the card, and leave when a line is no longer true`() =
        runTest(dispatcher) {
            val vm = viewModel()
            w.settings.update { it.copy(dayText = true) }
            w.gateway.completion = "Two things wait for you."
            vm.setTimes { it.toString() }
            backgroundScope.launch { vm.day.collect {} }
            vm.brief.test {
                assertThat(awaitUntil { it?.text != null }!!.text).isEqualTo("Two things wait for you.")
                assertThat(w.gateway.completed).hasSize(1)
                w.reminderRows.save(w.reminderRows.get("later")!!.copy(status = ReminderStatus.CANCELLED))
                assertThat(awaitUntil { it?.text == null }).isEqualTo(BriefUi())
                // Not by itself a second time today.
                assertThat(w.gateway.completed).hasSize(1)
                vm.rewrite()
                awaitUntil { it?.text != null }
                assertThat(w.gateway.completed).hasSize(2)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a failed try waits for a new list`() = runTest(dispatcher) {
        val vm = viewModel()
        w.settings.update { it.copy(dayText = true) }
        w.gateway.completion = null
        vm.setTimes { it.toString() }
        backgroundScope.launch { vm.brief.collect {} }
        advanceTimeBy(MINUTE / 2)
        assertThat(w.gateway.completed).hasSize(1)
        // One reminder has passed.
        advanceTimeBy(2 * MINUTE)
        w.reminderRows.save(Reminder("new", "new", 2 * HOUR, "UTC", createdAt = 0, updatedAt = 0))
        runCurrent()
        assertThat(w.gateway.completed).hasSize(2)
    }

    private suspend fun <E> ReceiveTurbine<E>.awaitUntil(predicate: (E) -> Boolean): E {
        while (true) awaitItem().let { if (predicate(it)) return it }
    }

    @Test
    fun `on this day shows by itself too, and a hidden day stays away`() = runTest(dispatcher) {
        val vm = viewModel(on = false)
        // 1 Jan 1970 is today, and three months ago is before it.
        w.settings.update { it.copy(moments = true) }
        val chat = w.coordinator.startConversation("x")
        w.coordinator.awaitReply(chat)
        val at = java.time.Instant.parse("1969-10-01T12:00:00Z").toEpochMilli()
        val old = w.conversations.messagesOf(chat).first()
        val part = old.parts.first().copy(text = "Mia and I went to the sea and stayed until it was dark and cold.")
        w.conversations.saveMessage(old.copy(createdAt = at, parts = listOf(part)))
        vm.moments.test {
            assertThat(awaitItem()).isEmpty()
            val moment = awaitItem().single()
            assertThat(moment.months to moment.chatId).isEqualTo(3 to chat)
            vm.hide(moment.day)
            assertThat(awaitItem()).isEmpty()
            cancelAndIgnoreRemainingEvents()
        }
        assertThat(w.settings.settings.first().hiddenDays).containsExactly("1969-10-01")
        assertThat(vm.day.value).isNull()
    }
}
