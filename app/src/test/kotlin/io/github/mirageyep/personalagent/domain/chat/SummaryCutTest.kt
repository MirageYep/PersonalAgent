package io.github.mirageyep.personalagent.domain.chat

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.PartType
import org.junit.Test

/** What the journal's summary takes in next (PLAN §9.5.3). */
class SummaryCutTest {
    private val room = 200_000

    /** Exchanges of [tokens] each, a question and a reply of the same size: q0, a0, q1, a1 ... */
    private fun path(count: Int, tokens: Int = 1_000, taskIds: Set<Int> = emptySet(), char: Char = '日'): List<Message> =
        (0 until count).flatMap { i ->
            val text = char.toString().repeat(tokens / 2)
            listOf(
                message("q$i", if (i == 0) null else "a${i - 1}", MessageRole.USER, text, "t".takeIf { i in taskIds }),
                message("a$i", "q$i", MessageRole.ASSISTANT, text)
            )
        }

    private fun message(id: String, parent: String?, role: MessageRole, text: String, taskId: String? = null) = Message(
        id,
        "c",
        parent,
        0,
        role,
        MessageStatus.COMPLETE,
        createdAt = 0,
        parts = listOf(MessagePart("$id-p", id, 0, PartType.TEXT, text)),
        taskId = taskId
    )

    private fun ids(path: List<Message>, through: String? = null, room: Int = this.room) =
        SummaryCut.toFold(path, through, room).map { it.id }

    @Test
    fun `nothing is folded up to the limit, and past it all but the newest third`() {
        assertThat(ids(path(24))).isEmpty()
        val folded = ids(path(25))
        assertThat(folded.first()).isEqualTo("q0")
        // Eight exchanges stay, and the cut lies before a question.
        assertThat(folded.last()).isEqualTo("a16")
        assertThat(folded).hasSize(34)
    }

    @Test
    fun `it goes on after the last fold`() {
        assertThat(ids(path(40), through = "a16")).isEmpty()
        val folded = ids(path(42), through = "a16")
        assertThat(folded.first()).isEqualTo("q17")
        assertThat(folded.last()).isEqualTo("a33")
    }

    @Test
    fun `on a branch without the fold everything counts again`() {
        assertThat(ids(path(25), through = "elsewhere").first()).isEqualTo("q0")
        assertThat(SummaryCut.after(path(3), "elsewhere")).hasSize(6)
        assertThat(SummaryCut.after(path(3), "a0").map { it.id }).containsExactly("q1", "a1", "q2", "a2").inOrder()
        assertThat(SummaryCut.after(path(3), null)).hasSize(6)
        // A question that would itself be covered is sent whole.
        assertThat(SummaryCut.after(path(1).take(1), "q0")).hasSize(1)
    }

    @Test
    fun `a small window folds earlier`() {
        assertThat(ids(path(6), room = 8_000)).isEmpty()
        assertThat(ids(path(7), room = 8_000).last()).isEqualTo("a4")
        assertThat(ids(path(2), room = -5).last()).isEqualTo("a0")
    }

    @Test
    fun `the last exchange stays, however long it is`() {
        val path = path(3) + path(1, tokens = 40_000).map { it.copy(id = "big-" + it.id, parentId = "a2") }
        assertThat(ids(path).last()).isEqualTo("a2")
        assertThat(ids(path(1, tokens = 40_000))).isEmpty()
        assertThat(ids(emptyList())).isEmpty()
    }

    @Test
    fun `a run counts without its files, and is not the last exchange`() {
        fun withFile(path: List<Message>) = path.map { m ->
            val file = MessagePart("file", m.id, 1, PartType.FILE, "日".repeat(5_000), fileName = "week.md")
            if (m.id == "q1") m.copy(parts = m.parts + file) else m
        }
        assertThat(ids(withFile(path(3, tokens = 8_000, taskIds = setOf(1))))).isEmpty()
        assertThat(ids(withFile(path(3, tokens = 8_000)))).isNotEmpty()
        assertThat(ids(path(4, tokens = 8_000, taskIds = setOf(3))).last()).isEqualTo("a1")
    }

    @Test
    fun `thinking is not sent and does not count`() {
        val thinking = MessagePart("x", "a0", 1, PartType.THINKING, "日".repeat(50_000))
        assertThat(ids(path(2).map { if (it.id == "a0") it.copy(parts = it.parts + thinking) else it })).isEmpty()
    }
}
