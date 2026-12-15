package io.github.mirageyep.personalagent.domain.tools

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.tools.DiffLine.Kind.ADDED
import io.github.mirageyep.personalagent.domain.tools.DiffLine.Kind.CONTEXT
import io.github.mirageyep.personalagent.domain.tools.DiffLine.Kind.REMOVED
import org.junit.Test

class LineDiffTest {
    private fun numbered(n: Int, change: Int? = null) =
        (1..n).joinToString("\n", postfix = "\n") { if (it == change) "changed $it" else "line $it" }

    @Test
    fun `one changed line gets three lines of context`() {
        val d = LineDiff.diff(numbered(20), numbered(20, change = 10))
        assertThat(d.added to d.removed).isEqualTo(1 to 1)
        val hunk = d.hunks.single()
        assertThat(
            listOf(hunk.oldStart, hunk.oldCount, hunk.newStart, hunk.newCount)
        ).containsExactly(7, 7, 7, 7).inOrder()
        assertThat(hunk.lines.map { it.kind })
            .containsExactly(CONTEXT, CONTEXT, CONTEXT, REMOVED, ADDED, CONTEXT, CONTEXT, CONTEXT).inOrder()
    }

    @Test
    fun `distant changes make separate hunks and near ones merge`() {
        val old = numbered(40)
        val far = old.replace("line 5\n", "five\n").replace("line 30\n", "thirty\n")
        assertThat(LineDiff.diff(old, far).hunks).hasSize(2)
        val near = old.replace("line 5\n", "five\n").replace("line 9\n", "nine\n")
        assertThat(LineDiff.diff(old, near).hunks).hasSize(1)
    }

    @Test
    fun `a new file is all additions`() {
        val d = LineDiff.diff("", "a\nb\n")
        assertThat(d.added to d.removed).isEqualTo(2 to 0)
        assertThat(d.hunks.single().lines.map { it.kind }).containsExactly(ADDED, ADDED)
        assertThat(LineDiff.diff("same\n", "same\n").unchanged).isTrue()
    }

    @Test
    fun `windows line endings are noted, not shown`() {
        val d = LineDiff.diff("a\r\nb\r\n", "a\r\nc\r\n")
        assertThat(d.crlf).isTrue()
        assertThat(d.hunks.single().lines.map { it.text }).containsExactly("a", "b", "c").inOrder()
    }

    @Test
    fun `huge files give a summary and long diffs are cut`() {
        val big = LineDiff.diff(numbered(15_000), numbered(15_000, change = 3))
        assertThat(big.summaryOnly).isTrue()
        assertThat(big.added to big.removed).isEqualTo(1 to 1)
        val long = LineDiff.diff("", numbered(1_000))
        assertThat(long.truncated).isTrue()
        assertThat(long.hunks.sumOf { it.lines.size }).isEqualTo(LineDiff.MAX_SHOWN_LINES)
        assertThat(long.added).isEqualTo(1_000)
    }
}
