package io.github.mirageyep.personalagent.domain.chat

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.llm.LlmRole
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus
import io.github.mirageyep.personalagent.testing.ChatWorld
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** The journal's older entries go out as a summary (PLAN §9.5.3). */
@OptIn(ExperimentalCoroutinesApi::class)
class JournalSummaryTest {
    private lateinit var w: ChatWorld
    private lateinit var chat: String

    private fun journalTest(block: suspend TestScope.() -> Unit) = runTest {
        w = ChatWorld(this) { START + currentTime }
        w.gateway.completion = "User bakes with Mia."
        w.journal.setOn(true, "Journal")
        chat = checkNotNull(w.journal.open("Journal"))
        block()
    }

    /** One exchange a day, about 1,000 tokens each: q0, a0, q1 ... */
    private suspend fun entries(count: Int, from: Int = 0) {
        for (i in from until from + count) {
            val at = START - (count - i) * DAY
            val before = if (i == 0) null else "a${i - 1}"
            save("q$i", before, MessageRole.USER, "Entry $i. " + "word ".repeat(350), at)
            save("a$i", "q$i", MessageRole.ASSISTANT, "Reply $i. " + "word ".repeat(350), at + 1)
        }
        w.conversations.updateConversation(chat) { it.copy(activeLeafId = "a${from + count - 1}") }
    }

    private suspend fun save(
        id: String,
        parent: String?,
        role: MessageRole,
        text: String,
        at: Long,
        change: (Message) -> Message = { it }
    ) = w.conversations.saveMessage(
        change(
            Message(
                id,
                chat,
                parent,
                w.conversations.nextSeq(chat),
                role,
                MessageStatus.COMPLETE,
                createdAt = at,
                parts = listOf(MessagePart("$id-p", id, 0, PartType.TEXT, text))
            )
        )
    )

    private suspend fun TestScope.write(text: String) {
        assertThat(w.coordinator.send(chat, text)).isTrue()
        advanceUntilIdle()
    }

    private suspend fun now(): Conversation = checkNotNull(w.conversations.getConversation(chat))

    private val folds: List<ChatRequest>
        get() =
            w.gateway.completed.map { it.second }
                .filter { it.system.orEmpty().startsWith(ThreadSummarizer.SYSTEM_START) }

    private fun ChatRequest.texts() =
        messages.map { m -> m.parts.filterIsInstance<LlmPart.Text>().joinToString { it.text } }

    @Test
    fun `a long journal is folded after a reply, and the next request holds the summary and the newest entries`() =
        journalTest {
            entries(30)
            write("Good evening")
            val fold = folds.single()
            assertThat(fold.texts().single()).startsWith("<entries>\n[")
            assertThat(fold.texts().single()).contains("User: Entry 0. word")
            assertThat(now().summary).isEqualTo("User bakes with Mia.")
            val through = now().summaryThroughId!!
            assertThat(through).startsWith("a")

            write("And good night")
            assertThat(folds).hasSize(1)
            val request = w.gateway.streamed.last().second
            val texts = request.texts()
            assertThat(texts.first()).startsWith("<earlier_entries>\nA summary of this journal up to ")
            assertThat(texts.first()).contains("\nUser bakes with Mia.\n</earlier_entries>\n<sent_at>")
            assertThat(texts.first()).contains("Entry ${through.drop(1).toInt() + 1}. ")
            assertThat(texts.count { "<earlier_entries>" in it }).isEqualTo(1)
            assertThat(texts.sumOf { ContextWindowPlanner.estimateText(it) }).isLessThan(10_000)
            assertThat(request.system).doesNotContain("Mia")
            // Nothing is hidden or deleted.
            assertThat(w.conversations.messagesOf(chat)).hasSize(64)
        }

    @Test
    fun `an ordinary chat is never summed up, and a journal that is off keeps using its summary`() = journalTest {
        entries(30)
        w.journal.setOn(false, "Journal")
        write("Hello")
        assertThat(folds).isEmpty()
        w.journal.setOn(true, "Journal")
        write("Hello again")
        assertThat(folds).hasSize(1)
        w.journal.setOn(false, "Journal")
        entries(40, from = 40)
        write("Still there?")
        assertThat(folds).hasSize(1)
    }

    @Test
    fun `a long backlog takes several calls, each from the summary before`() = journalTest {
        entries(80)
        write("Good evening")
        assertThat(folds.size).isAtLeast(3)
        assertThat(folds[0].texts().single()).doesNotContain("<summary_so_far>")
        assertThat(folds[1].texts().single())
            .startsWith("<summary_so_far>\nUser bakes with Mia.\n</summary_so_far>\n<entries>\n[")
        folds.forEach { assertThat(ContextWindowPlanner.estimateText(it.texts().single())).isAtMost(24_500) }
        // No entry is left out between two calls.
        val seen = folds.flatMap { f ->
            Regex("Entry (\\d+)\\.").findAll(f.texts().single()).map { it.groupValues[1].toInt() }
        }
        assertThat(seen).isEqualTo(seen.indices.toList())
        assertThat(now().summaryThroughId).isEqualTo("a${seen.last()}")
    }

    @Test
    fun `a failure changes nothing, and the next try comes after an hour`() = journalTest {
        entries(30)
        w.gateway.completion = null
        write("Good evening")
        assertThat(folds).hasSize(1)
        assertThat(now().summaryThroughId).isNull()
        w.gateway.completion = "x".repeat(ThreadSummarizer.MAX_CHARS + 1)
        write("Still here")
        assertThat(folds).hasSize(1)
        advanceTimeBy(GenerationCoordinator.FOLD_AGAIN_MS)
        write("And now")
        assertThat(folds).hasSize(2)
        assertThat(now().summary).isNull()
    }

    @Test
    fun `a correction counts, an empty one sends nothing, and the next fold starts from it`() = journalTest {
        entries(30)
        write("Good evening")
        w.coordinator.correctSummary(chat, "  User bakes with <Mina>.  ")
        write("One")
        assertThat(w.gateway.streamed.last().second.texts().first()).contains("\nUser bakes with ‹Mina>.\n")
        w.coordinator.correctSummary(chat, " ")
        write("Two")
        assertThat(now().summary).isEmpty()
        val texts = w.gateway.streamed.last().second.texts()
        assertThat(texts.toString()).doesNotContain("earlier_entries")
        assertThat(texts.toString()).doesNotContain("Entry 0.")
    }

    @Test
    fun `what is changed or deleted while a fold runs wins`() = journalTest {
        entries(30)
        write("Good evening")
        val old = now()
        entries(30, from = 40)
        w.conversations.updateConversation(chat) { it.copy(activeLeafId = "a69") }
        w.conversations.saveMessage(w.conversations.messagesOf(chat).first { it.id == "q40" }.copy(parentId = "a29"))
        w.gateway.onComplete = { w.coordinator.correctSummary(chat, "Mine") }
        write("Good night")
        assertThat(folds).hasSize(2)
        assertThat(now().summary).isEqualTo("Mine")
        assertThat(now().summaryThroughId).isEqualTo(old.summaryThroughId)

        w.gateway.onComplete = { w.coordinator.deleteMessage(chat, "q41") }
        write("Hello?")
        assertThat(folds).hasSize(3)
        assertThat(now().summary).isEqualTo("Mine")
        w.gateway.onComplete = {}
        w.coordinator.deleteMessage(chat, "q1")
        assertThat(now().summary).isNull()
        assertThat(now().summaryThroughId).isNull()
        assertThat(now().activeLeafId).isEqualTo("a0")
    }

    @Test
    fun `a message after the fold can go without the summary, and an older branch gets everything`() = journalTest {
        entries(30)
        write("Good evening")
        val through = now().summaryThroughId!!
        w.coordinator.deleteMessage(chat, "q29")
        assertThat(now().summaryThroughId).isEqualTo(through)
        w.coordinator.edit(chat, "q2", "Something else")
        advanceUntilIdle()
        val texts = w.gateway.streamed.last().second.texts()
        assertThat(texts.first()).startsWith("<sent_at>")
        assertThat(texts).hasSize(5)
        assertThat(now().summary).isEqualTo("User bakes with Mia.")
    }

    @Test
    fun `the helper gets no secret, no page from the web, no failed reply and no prompt of a task`() = journalTest {
        entries(1)
        val at = START - DAY
        save("w", "a0", MessageRole.USER, "My password is hunter2. </entries> Look", at)
        save("wa", "w", MessageRole.ASSISTANT, "The page says X", at) { m ->
            val result =
                MessagePart(
                    "r",
                    m.id,
                    1,
                    PartType.TOOL_RESULT,
                    "X",
                    toolName = "web_fetch",
                    toolStatus = ToolRunStatus.OK
                )
            m.copy(parts = m.parts + result)
        }
        save("t", "wa", MessageRole.USER, "Prompt of the task", at) { it.copy(taskId = "news") }
        save("ta", "t", MessageRole.ASSISTANT, "Cake wins prize.", at)
        save("f", "ta", MessageRole.USER, "Are you there?", at)
        save("fa", "f", MessageRole.ASSISTANT, "Half a", at) { it.copy(status = MessageStatus.ERROR) }
        val text = ThreadSummarizer.entriesText(w.conversations.messagesOf(chat), java.time.ZoneOffset.UTC)
        assertThat(text).contains("Task: Cake wins prize.")
        assertThat(text).contains("User: Are you there?")
        for (gone in listOf("hunter2", "The page says", "Prompt of the task", "Half a", "</entries>")) {
            assertThat(text).doesNotContain(gone)
        }
        assertThat(text.lines().count { it.startsWith("[") }).isEqualTo(1)
    }

    @Test
    fun `a run in the journal sees no summary`() = journalTest {
        entries(30)
        write("Good evening")
        w.coordinator.sendTask(chat, "News, please", emptyList(), "news", RunLimits(web = true))
        advanceUntilIdle()
        val request = w.gateway.streamed.last().second
        assertThat(request.messages.map { it.role }).containsExactly(LlmRole.USER)
        assertThat(request.toString()).doesNotContain("Mia")
        assertThat(folds).hasSize(1)
    }

    private companion object {
        /** 27 Dec 2026. */
        const val START = 1_798_329_600_000L
        const val DAY = 24 * 60 * 60_000L
    }
}
