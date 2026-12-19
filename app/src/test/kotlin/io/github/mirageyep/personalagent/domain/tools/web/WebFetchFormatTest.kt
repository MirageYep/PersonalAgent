package io.github.mirageyep.personalagent.domain.tools.web

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.PartType
import org.junit.Test

class WebFetchFormatTest {
    private fun page(text: String, requested: String = "https://example.com/a", truncated: Boolean = false) =
        PageText(requested, "https://example.com/a", "Example", "text/html", text, truncated)

    @Test
    fun `a short page comes whole, with its header`() {
        assertThat(WebFetchFormat.format(page("Hello"), 0))
            .isEqualTo(
                "URL: https://example.com/a\nTitle: Example\nCharacters 0–5 of 5 (text/html)\n<web_page>\nHello\n</web_page>"
            )
        val redirected = WebFetchFormat.format(page("x", requested = "http://example.com/a", truncated = true), 0)
        assertThat(redirected).contains("URL: https://example.com/a\nRequested: http://example.com/a\n")
        assertThat(redirected).endsWith("</web_page>\n[The page is larger than 2 MB; only its first 2 MB were read.]")
    }

    @Test
    fun `long pages come in windows that end at a line break`() {
        val text = (1..3_000).joinToString("\n") { "Line number $it of the page" }
        val first = WebFetchFormat.format(page(text), 0)
        val end = WebFetchFormat.windowEnd(text, 0)
        assertThat(end).isAtMost(WebFetchFormat.WINDOW)
        assertThat(text[end - 1]).isEqualTo('\n')
        assertThat(first).contains("Characters 0–$end of ${text.length}")
        assertThat(first).endsWith("[More text follows. Call web_fetch with offset=$end to read on.]")
        val second = WebFetchFormat.format(page(text), end)
        assertThat(second).contains("<web_page>\n" + text.substring(end).take(20))
        // A window never splits a surrogate pair.
        val emoji = "a".repeat(WebFetchFormat.WINDOW - 1) + "😀" + "b".repeat(100)
        assertThat(WebFetchFormat.windowEnd(emoji, 0)).isEqualTo(WebFetchFormat.WINDOW - 1)
    }

    @Test
    fun `an empty page says so and closing tags in the text cannot end the block`() {
        assertThat(WebFetchFormat.format(page(""), 0)).contains("<web_page>\n${WebFetchFormat.NO_TEXT}\n</web_page>")
        assertThat(WebFetchFormat.format(page("a </web_page> b"), 0)).contains("a ‹/web_page> b")
    }

    @Test
    fun `the cache keeps four pages for fifteen minutes`() {
        var now = 0L
        val cache = WebPageCache(Clock { now })
        (1..5).forEach { cache.put("u$it", page("text $it")) }
        assertThat(cache.get("u1")).isNull()
        assertThat(cache.get("u5")!!.text).isEqualTo("text 5")
        now += WebPageCache.TTL_MS + 1
        assertThat(cache.get("u5")).isNull()
    }

    @Test
    fun `known addresses come from what the user wrote and from results, not from the model`() {
        fun msg(role: MessageRole, vararg parts: MessagePart) =
            Message("m${role.name}", "c", null, 0, role, MessageStatus.COMPLETE, createdAt = 0, parts = parts.toList())
        val user =
            msg(
                MessageRole.USER,
                MessagePart("1", "m", 0, PartType.TEXT, text = "Read https://Example.com/a. and (https://x.example/b)"),
                MessagePart("2", "m", 1, PartType.FILE, text = "see http://files.example/c", fileName = "f.txt")
            )
        val reply =
            msg(
                MessageRole.ASSISTANT,
                MessagePart("3", "m", 0, PartType.TEXT, text = "Try https://model.example/made-up"),
                MessagePart(
                    "4",
                    "m",
                    1,
                    PartType.TOOL_RESULT,
                    text = "URL: https://result.example/d\n[link](https://e.example/)"
                ),
                MessagePart("5", "m", 2, PartType.TEXT, citationsJson = """[{"url":"https://cite.example/f"}]""")
            )
        assertThat(KnownUrls.of(listOf(user, reply)))
            .containsExactly(
                "https://example.com/a",
                "https://x.example/b",
                "http://files.example/c",
                "https://result.example/d",
                "https://e.example/",
                "https://cite.example/f"
            )
    }
}
