package io.github.mirageyep.personalagent.domain.provider

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.util.Base64
import org.junit.Test

class ImportReaderTest {
    private fun read(text: String) = ImportReader.read(text, emptyList(), emptyList())

    @Test
    fun `only a link by itself is one`() {
        for (link in listOf(
            "personalagent://import?v=1&data=x",
            " ccswitch://v1/import?resource=provider \n",
            "CCSWITCH:x"
        )) {
            assertWithMessage(link).that(ImportReader.isLink(link)).isTrue()
        }
        for (text in listOf(
            "",
            "ccswitch",
            "See ccswitch://v1/import",
            "ccswitch://v1/import?name=a b",
            "https://a.example"
        )) {
            assertWithMessage(text).that(ImportReader.isLink(text)).isFalse()
        }
    }

    /** Text from another app must not end this one. */
    @Test
    fun `damaged text is an error, not a crash`() {
        val brackets = "[".repeat(60_000)
        assertThat(read(brackets)).isEqualTo(ImportResult.Failed(ImportError.NOT_JSON))
        assertThat(read("{\"a\":".repeat(12_000))).isEqualTo(ImportResult.Failed(ImportError.NOT_JSON))
        val config = Base64.getUrlEncoder().withoutPadding().encodeToString("[".repeat(40_000).toByteArray())
        assertThat(
            read("ccswitch://v1/import?resource=provider&config=$config")
        ).isInstanceOf(ImportResult.Failed::class.java)
        assertThat(read("  ")).isEqualTo(ImportResult.Failed(ImportError.EMPTY))
    }
}
