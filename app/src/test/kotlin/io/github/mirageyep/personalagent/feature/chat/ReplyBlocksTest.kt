package io.github.mirageyep.personalagent.feature.chat

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.llm.Citation
import io.github.mirageyep.personalagent.domain.llm.WebSource
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.PartType
import org.junit.Test

class ReplyBlocksTest {
    private var idx = 0

    private fun part(
        type: PartType,
        text: String? = null,
        call: String? = null,
        args: String? = null,
        result: String? = null,
        cites: String? = null
    ) = MessagePart(
        "p$idx",
        "m",
        idx++,
        type,
        text = text,
        toolCallId = call,
        toolName = "web_search",
        toolArgsJson = args,
        toolResultJson = result,
        citationsJson = cites
    )

    private fun reply(vararg parts: MessagePart, status: MessageStatus = MessageStatus.COMPLETE) =
        Message("m", "c", "u", 1, MessageRole.ASSISTANT, status, createdAt = 0, parts = parts.toList())

    private val cite =
        """[{"url":"https://w.example/a","title":"A","citedText":"x"},""" +
            """{"url":"https://w.example/b","title":"B"}]"""

    @Test
    fun `plain replies have no blocks`() {
        assertThat(reply(part(PartType.TEXT, "Hello")).toolBlocks(null)).isEmpty()
    }

    @Test
    fun `a cited answer is one text with numbered links after each cited part`() {
        val blocks =
            reply(
                part(PartType.SERVER_TOOL_CALL, call = "s1", args = """{"query":"weather"}"""),
                part(
                    PartType.SERVER_TOOL_RESULT,
                    call = "s1",
                    result = """{"sources":[{"url":"https://w.example/a","title":"A"}]}"""
                ),
                part(PartType.TEXT, "It is "),
                part(PartType.TEXT, "sunny ", cites = cite),
                part(PartType.TEXT, "and warm.", cites = """[{"url":"https://w.example/b","title":"B"}]""")
            ).toolBlocks(null)
        assertThat(blocks).hasSize(2)
        val search = blocks[0] as ReplyBlock.WebSearch
        assertThat(search.queries).containsExactly("weather")
        assertThat(search.sources).containsExactly(WebSource("https://w.example/a", "A"))
        assertThat(search.running).isFalse()
        assertThat((blocks[1] as ReplyBlock.Text).text)
            .isEqualTo(
                "It is sunny [\\[1\\]](https://w.example/a) [\\[2\\]](https://w.example/b) and warm. [\\[2\\]](https://w.example/b)"
            )
    }

    @Test
    fun `searches in a row share one card, a live search runs, and a failure is kept`() {
        val blocks =
            reply(
                part(PartType.SERVER_TOOL_CALL, call = "s1", args = """{"query":"one"}"""),
                part(PartType.SERVER_TOOL_RESULT, call = "s1", result = """{"errorCode":"max_uses_exceeded"}"""),
                part(PartType.THINKING, "hmm"),
                part(PartType.SERVER_TOOL_CALL, call = "s2", args = """{"query":"two"}"""),
                status = MessageStatus.STREAMING
            ).toolBlocks(null)
        val search = blocks.filterIsInstance<ReplyBlock.WebSearch>().single()
        assertThat(search.queries).containsExactly("one", "two").inOrder()
        assertThat(search.running).isTrue()
        assertThat(search.errorCode).isEqualTo("max_uses_exceeded")
        assertThat(blocks.filterIsInstance<ReplyBlock.Thinking>()).hasSize(1)
    }

    @Test
    fun `markers go before trailing whitespace and only for web links`() {
        val numbers = LinkedHashMap<String, Int>()
        assertThat(withCitations("Sunny.\n", listOf(Citation("https://a.example/", "A")), numbers))
            .isEqualTo("Sunny. [\\[1\\]](https://a.example/)\n")
        assertThat(withCitations("x", listOf(Citation("javascript:alert(1)", "bad")), numbers)).isEqualTo("x")
    }

    @Test
    fun `linked addresses get no marker, others do, and citations name untitled sources`() {
        val blocks =
            reply(
                part(PartType.SERVER_TOOL_CALL, call = "ws", args = """{"query":"weather"}"""),
                part(
                    PartType.SERVER_TOOL_RESULT,
                    call = "ws",
                    result = """{"sources":[{"url":"https://w.example/a","title":""},""" +
                        """{"url":"https://w.example/c","title":""}]}"""
                ),
                part(PartType.TEXT, "Cloudy ([w.example](https://w.example/a)).", cites = cite)
            ).toolBlocks(null)
        val search = blocks[0] as ReplyBlock.WebSearch
        assertThat(search.sources)
            .containsExactly(WebSource("https://w.example/a", "A"), WebSource("https://w.example/c", ""))
            .inOrder()
        assertThat((blocks[1] as ReplyBlock.Text).text)
            .isEqualTo("Cloudy ([w.example](https://w.example/a)). [\\[1\\]](https://w.example/b)")
    }
}
