package io.github.mirageyep.personalagent.domain.tools

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TextEditTest {
    private fun ok(r: TextEdit.Result) = r as TextEdit.Result.Ok

    private fun failed(r: TextEdit.Result) = (r as TextEdit.Result.Failed).message

    @Test
    fun `exactly one occurrence is replaced`() {
        assertThat(ok(TextEdit.apply("a = 1\nb = 2\n", "b = 2", "b = 3", false)))
            .isEqualTo(TextEdit.Result.Ok("a = 1\nb = 3\n", 1))
    }

    @Test
    fun `several occurrences need replace_all`() {
        assertThat(failed(TextEdit.apply("x x x", "x", "y", false))).contains("found 3 times")
        assertThat(ok(TextEdit.apply("x x x", "x", "y", true))).isEqualTo(TextEdit.Result.Ok("y y y", 3))
    }

    @Test
    fun `missing, empty and unchanged text fail`() {
        assertThat(failed(TextEdit.apply("abc", "zzz", "y", false))).contains("not found")
        assertThat(failed(TextEdit.apply("abc", "", "y", false))).contains("empty")
        assertThat(failed(TextEdit.apply("abc", "b", "b", false))).contains("the same")
    }

    @Test
    fun `windows line endings match text written with plain line breaks`() {
        val r = ok(TextEdit.apply("one\r\ntwo\r\nthree\r\n", "one\ntwo", "1\n2\n2.5", false))
        assertThat(r.text).isEqualTo("1\r\n2\r\n2.5\r\nthree\r\n")
    }

    @Test
    fun `replacement text is literal`() {
        assertThat(ok(TextEdit.apply("price", "price", "\$1 \\1", false)).text).isEqualTo("\$1 \\1")
    }
}
