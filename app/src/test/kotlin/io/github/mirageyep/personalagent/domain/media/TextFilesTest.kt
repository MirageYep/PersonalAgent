package io.github.mirageyep.personalagent.domain.media

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.feature.attachments.FileDraft
import io.github.mirageyep.personalagent.feature.attachments.FileProblem
import io.github.mirageyep.personalagent.testing.FakeTextFileReader
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test

class TextFilesTest {
    @Test
    fun `utf-8 text is read, a byte order mark is dropped, and binary is refused`() {
        assertThat(
            TextFiles.decode("fun main() = println(\"你好\")".toByteArray())
        ).isEqualTo("fun main() = println(\"你好\")")
        assertThat(TextFiles.decode(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "a,b".toByteArray()))
            .isEqualTo("a,b")
        assertThat(TextFiles.decode(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00))).isNull() // a zip
        assertThat(TextFiles.decode(byteArrayOf(0xC3.toByte(), 0x28))).isNull() // broken UTF-8
    }

    @Test
    fun `the draft keeps what could be read, says why the rest could not, and empties when taken`() = runTest {
        val notes = TextFile("notes.md", "text/markdown", "# Notes")
        val reader =
            FakeTextFileReader(
                mapOf(
                    "a" to TextFileReader.Result.Ok(notes),
                    "b" to TextFileReader.Result.TooLarge("huge.log")
                )
            )
        val draft = FileDraft(reader, this)
        draft.add(listOf("a", "b"))
        advanceUntilIdle()
        assertThat(draft.state.value.files).containsExactly(notes)
        assertThat(draft.state.value.problem).isEqualTo(FileProblem.TooLarge("huge.log"))
        assertThat(draft.take()).containsExactly(notes)
        assertThat(draft.state.value.isEmpty).isTrue()
        draft.restore(listOf(notes))
        draft.remove(0)
        assertThat(draft.state.value.files).isEmpty()
    }

    @Test
    fun `reading stops one byte past the limit`() {
        val big = ByteArray(TextFiles.MAX_BYTES * 2) { 'a'.code.toByte() }
        assertThat(TextFiles.readAtMost(big.inputStream(), TextFiles.MAX_BYTES + 1)).hasLength(TextFiles.MAX_BYTES + 1)
        assertThat(TextFiles.readAtMost("short".byteInputStream(), 100)).isEqualTo("short".toByteArray())
    }

    @Test
    fun `no more than the limit is read`() = runTest {
        val reader = FakeTextFileReader(
            (1..9).associate {
                "$it" to
                    TextFileReader.Result.Ok(TextFile("$it", "text/plain", "x"))
            }
        )
        val draft = FileDraft(reader, this)
        draft.add((1..9).map { "$it" })
        advanceUntilIdle()
        assertThat(draft.state.value.files).hasSize(TextFiles.MAX_FILES)
    }
}
