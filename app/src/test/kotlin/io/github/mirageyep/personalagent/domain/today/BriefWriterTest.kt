package io.github.mirageyep.personalagent.domain.today

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.MemoryType
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.testing.ChatWorld
import io.github.mirageyep.personalagent.testing.testMemory
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** The sentences about the day (PLAN §9.5.3). */
@OptIn(ExperimentalCoroutinesApi::class)
class BriefWriterTest {
    private lateinit var w: ChatWorld
    private val time = { t: LocalTime -> t.toString() }
    private val noon = Instant.parse("2026-12-28T12:00:00Z")

    private fun at(text: String) = Instant.parse(text).toEpochMilli()

    private fun reminder(text: String, at: String, status: ReminderStatus = ReminderStatus.PENDING) =
        Reminder(text, text, at(at), "UTC", status, createdAt = 0, updatedAt = 0)

    private val call = reminder("call Ana", "2026-12-28T19:30:00Z")
    private val goal = testMemory("run", "User trains for a half marathon", MemoryType.GOAL)

    private fun list(vararg reminders: Reminder, now: Instant = noon) =
        DayList.of(reminders.toList(), emptyList(), listOf(goal), now, ZoneOffset.UTC)

    private fun briefTest(block: suspend TestScope.() -> Unit) = runTest {
        w = ChatWorld(this, AppSettings(activeModelRef = "m1", dayCard = true, dayText = true)) {
            noon.toEpochMilli() + currentTime
        }
        w.profile.update { UserProfile(preferredName = "Alex", language = "French", timeZoneId = "UTC") }
        w.gateway.completion = "Ce soir à 19:30, appelle Ana."
        block()
    }

    private suspend fun TestScope.offer(list: DayList) {
        w.writer.offer(list, time)
        advanceUntilIdle()
    }

    @Test
    fun `only the lines of the card are sent, and the answer is kept with them`() = briefTest {
        w.memories.saveMemory(testMemory("tea", "User likes tea"))
        offer(list(call.copy(text = "call Ana, password: hunter2")))
        val request = w.gateway.completed.single().second
        assertThat((request.messages.single().parts.single() as LlmPart.Text).text).isEqualTo(
            "Today is Monday, 28 December 2026.\n- Reminder at 19:30: call Ana, [removed]\n" +
                "- A goal of the user: User trains for a half marathon"
        )
        assertThat(request.system).contains("friendly sentences in French")
        assertThat(request.toString()).doesNotContain("Alex")
        assertThat(request.toString()).doesNotContain("tea")
        val brief = w.briefs.row.value!!
        assertThat(brief.text).isEqualTo("Ce soir à 19:30, appelle Ana.")
        assertThat(brief.madeFrom).hasSize(2)
        assertThat(w.writer.state.value).isEqualTo(BriefWriter.State.IDLE)
        // Once a day.
        offer(list(call))
        assertThat(w.gateway.completed).hasSize(1)
    }

    @Test
    fun `one thing alone, or only a goal, is not worth a call`() = briefTest {
        offer(list())
        offer(DayList.of(listOf(call), emptyList(), emptyList(), noon, ZoneOffset.UTC))
        assertThat(w.gateway.completed).isEmpty()
    }

    @Test
    fun `by itself it tries three times a day and says nothing, by hand it says that it failed`() = briefTest {
        w.gateway.completion = null
        repeat(5) { offer(list(call)) }
        assertThat(w.gateway.completed).hasSize(BriefWriter.MAX_TRIES)
        assertThat(w.writer.state.value).isEqualTo(BriefWriter.State.IDLE)
        w.writer.rewrite(list(call), time)
        advanceUntilIdle()
        assertThat(w.writer.state.value).isEqualTo(BriefWriter.State.FAILED)
        assertThat(w.briefs.row.value).isNull()
        // The next day it tries again.
        val tomorrow = reminder("bake", "2026-12-29T19:30:00Z")
        w.gateway.completion = "Bake at 19:30."
        offer(list(tomorrow, now = noon.plusSeconds(24 * 3_600)))
        assertThat(w.briefs.row.value!!.day.toString()).isEqualTo("2026-12-29")
    }

    @Test
    fun `an answer with something new in it does not count`() {
        val input = "Today is Monday, 28 December 2026.\n- Reminder at 7:05: call Ana"
        for (good in listOf("Call Ana at 7:05.", "Call Ana at 07:05, on the 28th.", "Call Ana.")) {
            assertThat(BriefWriter.isFaithful(good, input)).isTrue()
        }
        val bad = listOf("", "Call Ana at 7:30.", "See www.example.org", "See example.com", "x".repeat(501), "在 ３ 点")
        for (text in bad) assertThat(BriefWriter.isFaithful(text, input)).isFalse()
    }

    @Test
    fun `it is true as long as every line it was made from is`() {
        fun brief(list: DayList) = Brief(list.day, "x", BriefWriter.lines(list.lines, list, time), null, 0)
        val bake = reminder("bake", "2026-12-28T13:00:00Z")
        val brief = brief(list(bake, call))

        fun holds(vararg reminders: Reminder, now: Instant = noon) =
            BriefWriter.isTrue(brief, list(*reminders, now = now), time)
        assertThat(holds(bake, call)).isTrue()
        // It has come, was missed, or makes room for new ones.
        val evening = noon.plusSeconds(3 * 3_600)
        val came = bake.copy(status = ReminderStatus.FIRED, firedAt = bake.dueAt + 5)
        assertThat(holds(came, call, now = evening)).isTrue()
        assertThat(holds(bake.copy(status = ReminderStatus.MISSED), call, now = evening)).isTrue()
        val more = (1..3).map { reminder("new $it", "2026-12-28T12:0$it:00Z") }.toTypedArray()
        assertThat(holds(bake, call, *more)).isTrue()
        // A daily one has moved on to tomorrow.
        val daily = bake.copy(
            repeat = "weekly 1234567 13:00",
            dueAt = bake.dueAt + 86_400_000,
            firedAt = bake.dueAt + 5
        )
        assertThat(holds(daily, call, now = evening)).isTrue()

        assertThat(holds(bake)).isFalse()
        assertThat(holds(bake, call.copy(text = "call Mia"))).isFalse()
        assertThat(holds(bake, call.copy(dueAt = call.dueAt + 60_000))).isFalse()
        assertThat(holds(bake, call, now = noon.plusSeconds(24 * 3_600))).isFalse()
    }

    @Test
    fun `what comes after it was turned off is thrown away, and a slow model is given up`() = briefTest {
        w.gateway.onComplete = { w.settings.update { it.copy(dayText = false) } }
        offer(list(call))
        assertThat(w.briefs.row.value).isNull()
        w.settings.update { it.copy(dayText = true) }
        w.gateway.onComplete = { awaitCancellation() }
        w.writer.rewrite(list(call), time)
        runCurrent()
        assertThat(w.writer.state.value).isEqualTo(BriefWriter.State.WRITING)
        w.writer.rewrite(list(call), time)
        advanceUntilIdle()
        assertThat(w.writer.state.value).isEqualTo(BriefWriter.State.FAILED)
        assertThat(currentTime).isEqualTo(BriefWriter.LIMIT_MS)
        assertThat(w.gateway.completed).hasSize(2)
    }
}
