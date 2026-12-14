package io.github.mirageyep.personalagent.domain.chat

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import org.junit.Test

class ThreadPathTest {
    private var seq = 0

    private fun msg(id: String, parent: String?, role: MessageRole = MessageRole.USER) =
        Message(id, "c", parent, seq, role, MessageStatus.COMPLETE, createdAt = 1000L + seq++)

    // u1 → a1 → u2 → a2
    //         ↘ u2b → a2b      (edit of u2, newer)
    //    ↘ a1b                 (regenerate of a1, newest)
    private val u1 = msg("u1", null)
    private val a1 = msg("a1", "u1", MessageRole.ASSISTANT)
    private val u2 = msg("u2", "a1")
    private val a2 = msg("a2", "u2", MessageRole.ASSISTANT)
    private val u2b = msg("u2b", "a1")
    private val a2b = msg("a2b", "u2b", MessageRole.ASSISTANT)
    private val a1b = msg("a1b", "u1", MessageRole.ASSISTANT)
    private val all = listOf(u1, a1, u2, a2, u2b, a2b, a1b)

    private fun ids(list: List<Message>) = list.map { it.id }

    @Test
    fun `empty thread`() {
        assertThat(ThreadPath.compute(emptyList(), null)).isEmpty()
    }

    @Test
    fun `path follows the active leaf`() {
        assertThat(ids(ThreadPath.compute(all, "a2"))).containsExactly("u1", "a1", "u2", "a2").inOrder()
        assertThat(ids(ThreadPath.compute(all, "a2b"))).containsExactly("u1", "a1", "u2b", "a2b").inOrder()
    }

    @Test
    fun `unknown leaf falls back to the newest branch`() {
        assertThat(ids(ThreadPath.compute(all, "missing"))).containsExactly("u1", "a1b").inOrder()
        assertThat(ids(ThreadPath.compute(all, null))).containsExactly("u1", "a1b").inOrder()
    }

    @Test
    fun `siblings are the variants at a position, oldest first`() {
        assertThat(ids(ThreadPath.siblings(all, "a1b"))).containsExactly("a1", "a1b").inOrder()
        assertThat(ids(ThreadPath.siblings(all, "u2"))).containsExactly("u2", "u2b").inOrder()
        assertThat(ids(ThreadPath.siblings(all, "u1"))).containsExactly("u1")
    }

    @Test
    fun `switching a variant lands on that branch's newest leaf`() {
        assertThat(ThreadPath.switchVariant(all, "a1")).isEqualTo("a2b")
        assertThat(ThreadPath.switchVariant(all, "u2")).isEqualTo("a2")
        assertThat(ThreadPath.switchVariant(all, "a1b")).isEqualTo("a1b")
    }

    @Test
    fun `descendants include the message and everything below`() {
        assertThat(ThreadPath.descendants(all, "a1")).containsExactly("a1", "u2", "a2", "u2b", "a2b")
    }

    @Test
    fun `deleting on the active path moves the leaf to the parent`() {
        assertThat(ThreadPath.activeLeafAfterDeletion(all, "u2b", "a2b")).isEqualTo("a1")
        assertThat(ThreadPath.activeLeafAfterDeletion(all, "u2", "a2b")).isEqualTo("a2b")
        assertThat(ThreadPath.activeLeafAfterDeletion(all, "u1", "a2")).isNull()
    }

    @Test
    fun `cycles do not hang`() {
        val x = msg("x", "y")
        val y = msg("y", "x")
        assertThat(ThreadPath.compute(listOf(x, y), "x")).hasSize(2)
        assertThat(ThreadPath.leafFrom(listOf(x, y), "x")).isAnyOf("x", "y")
    }
}
