package io.github.mirageyep.personalagent.domain.chat

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.llm.Citation
import io.github.mirageyep.personalagent.domain.llm.CostCalculator
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.llm.ProviderReplay
import io.github.mirageyep.personalagent.domain.llm.ServerToolText
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.llm.WebSearchResult
import io.github.mirageyep.personalagent.domain.llm.WebSearchSupport
import io.github.mirageyep.personalagent.domain.llm.WebSource
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.model.ProviderOptions
import io.github.mirageyep.personalagent.domain.tools.ToolTranscript
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import java.time.ZoneId
import org.junit.Test

class WebSearchLogicTest {
    private val replay = { json: String -> ProviderReplay(ApiFormat.ANTHROPIC_MESSAGES, "m", json) }
    private var next = 0

    private fun accumulate(vararg events: StreamEvent): List<MessagePart> {
        val acc = ResponseAccumulator("reply") { "p${next++}" }
        events.forEach { acc.add(it, 0) }
        return acc.parts()
    }

    private val searchEvents =
        arrayOf(
            StreamEvent.TextDelta("I'll search."),
            StreamEvent.TextBlockEnd(emptyList(), null),
            StreamEvent.ServerToolStart(1, "srvtoolu_1", "web_search"),
            StreamEvent.ServerToolCall(
                1,
                "srvtoolu_1",
                "web_search",
                """{"query":"weather"}""",
                replay("{\"call\":1}")
            ),
            StreamEvent.ServerToolResult(
                "srvtoolu_1",
                "web_search",
                WebSearchResult(listOf(WebSource("https://w.example/", "Weather"))),
                replay("{\"result\":1}")
            ),
            StreamEvent.TextDelta("Here: "),
            StreamEvent.TextBlockEnd(emptyList(), null),
            StreamEvent.TextDelta("sunny"),
            StreamEvent.TextBlockEnd(listOf(Citation("https://w.example/", "Weather", "Sun")), replay("{\"text\":1}")),
            StreamEvent.Completed(
                StopReason.END_TURN,
                TokenUsage(inputTokens = 10, outputTokens = 5, webSearchRequests = 1)
            )
        )

    @Test
    fun `a search answer becomes text, server call, server result and one part per text block`() {
        val parts = accumulate(*searchEvents)
        assertThat(parts.map { it.type })
            .containsExactly(
                PartType.TEXT,
                PartType.SERVER_TOOL_CALL,
                PartType.SERVER_TOOL_RESULT,
                PartType.TEXT,
                PartType.TEXT
            )
            .inOrder()
        val call = parts[1]
        assertThat(listOf(call.toolCallId, call.toolName, call.toolArgsJson, call.text))
            .containsExactly(
                "srvtoolu_1",
                "web_search",
                """{"query":"weather"}""",
                "[Searched the web for \"weather\"]"
            )
            .inOrder()
        assertThat(call.replayJson).isEqualTo("{\"call\":1}")
        val result = parts[2]
        assertThat(result.text).isEqualTo("[Web search results:\n1. Weather — https://w.example/]")
        assertThat(result.toolResultJson).contains("\"url\":\"https://w.example/\"")
        assertThat(result.toolCallId to result.replayJson).isEqualTo("srvtoolu_1" to "{\"result\":1}")
        assertThat(
            parts[4].citationsJson
        ).isEqualTo("""[{"url":"https://w.example/","title":"Weather","citedText":"Sun"}]""")
        assertThat(parts[4].replayJson).isEqualTo("{\"text\":1}")
        assertThat(parts[3].replayJson).isNull()
    }

    private fun message(parts: List<MessagePart>) =
        Message("reply", "c", null, 1, MessageRole.ASSISTANT, MessageStatus.COMPLETE, createdAt = 0, parts = parts)

    @Test
    fun `adjacent text parts join as they are, others with a blank line`() {
        val parts = accumulate(*searchEvents)
        assertThat(message(parts).text()).isEqualTo("I'll search.\n\nHere: sunny")
        assertThat(ToolTranscript.hasToolParts(message(parts))).isTrue()
        val plain =
            listOf(
                MessagePart("a", "m", 0, PartType.TEXT, text = "One"),
                MessagePart("b", "m", 1, PartType.TEXT, text = "Two")
            )
        assertThat(message(plain).text()).isEqualTo("OneTwo")
        val withThinking =
            listOf(
                MessagePart("a", "m", 0, PartType.TEXT, text = "One"),
                MessagePart("t", "m", 1, PartType.THINKING, text = "hmm"),
                MessagePart("b", "m", 2, PartType.TEXT, text = "Two")
            )
        assertThat(message(withThinking).text()).isEqualTo("One\n\nTwo")
    }

    @Test
    fun `the transcript keeps server parts in order and drops an open search from history`() {
        val parts = accumulate(*searchEvents)
        val messages = ToolTranscript.toLlmMessages(parts, replayThinking = true)
        assertThat(messages).hasSize(1)
        val p = messages.single().parts
        assertThat(p.map { it::class.simpleName })
            .containsExactly("Text", "ServerToolCall", "ServerToolResult", "Text", "Text").inOrder()
        assertThat((p[4] as LlmPart.Text).replay!!.json).isEqualTo("{\"text\":1}")

        val open =
            accumulate(
                StreamEvent.ServerToolStart(0, "srvtoolu_2", "web_search"),
                StreamEvent.ServerToolCall(0, "srvtoolu_2", "web_search", "{}", replay("{}")),
                StreamEvent.Completed(StopReason.PAUSED, null)
            )
        assertThat(ToolTranscript.toLlmMessages(open, replayThinking = true)).isEmpty()
        assertThat(
            ToolTranscript.toLlmMessages(
                open,
                replayThinking = true,
                keepOpenServerCalls = true
            ).single().parts.single()
        )
            .isInstanceOf(LlmPart.ServerToolCall::class.java)
    }

    @Test
    fun `a mixed step puts the search result at the start of the next assistant message`() {
        val acc = ResponseAccumulator("reply") { "p${next++}" }
        listOf(
            StreamEvent.ServerToolStart(0, "srvtoolu_3", "web_search"),
            StreamEvent.ServerToolCall(0, "srvtoolu_3", "web_search", "{}", replay("{}")),
            StreamEvent.ToolCallStart(1, "toolu_4", "get_time"),
            StreamEvent.ToolCallComplete(1, "toolu_4", "get_time", "{}", replay("{}")),
            StreamEvent.Completed(StopReason.TOOL_USE, null)
        ).forEach { acc.add(it, 0) }
        acc.finishStep()
        acc.putResult(
            acc.unansweredCalls().single(),
            io.github.mirageyep.personalagent.domain.model.ToolRunStatus.OK,
            "14:05"
        )
        listOf(
            StreamEvent.ServerToolResult("srvtoolu_3", "web_search", WebSearchResult(), replay("{}")),
            StreamEvent.TextDelta("Open."),
            StreamEvent.Completed(StopReason.END_TURN, null)
        ).forEach { acc.add(it, 0) }
        val messages = ToolTranscript.toLlmMessages(acc.parts(), replayThinking = true)
        assertThat(messages.map { it.role.name }).containsExactly("ASSISTANT", "TOOL", "ASSISTANT").inOrder()
        assertThat(messages[2].parts.first()).isInstanceOf(LlmPart.ServerToolResult::class.java)
        assertThat(acc.unansweredCalls()).isEmpty()
    }

    @Test
    fun `searches add to the cost, and the flat texts say what happened`() {
        val usage = TokenUsage(inputTokens = 1_000_000, outputTokens = 0, webSearchRequests = 3)
        assertThat(CostCalculator.cost(usage, ModelPricing(2.0, 10.0, null, null), WebSearchSupport.USD_PER_SEARCH))
            .isWithin(1e-9).of(2.03)
        assertThat(CostCalculator.cost(usage, ModelPricing(2.0, 10.0, null, null))).isWithin(1e-9).of(2.0)
        assertThat(ServerToolText.result(WebSearchResult())).isEqualTo("[Web search found nothing]")
        assertThat(ServerToolText.result(WebSearchResult(errorCode = "too_many_requests")))
            .isEqualTo("[Web search failed: too_many_requests]")
    }

    @Test
    fun `web search is offered on Anthropic's API with tools, unless turned off`() {
        val tools = testModel(capabilities = ModelCapabilities(tools = true))
        val zone = ZoneId.of("UTC")
        val anthropic = testProvider(presetId = "anthropic")
        assertThat(WebSearchSupport.spec(anthropic, tools, AppSettings(), zone)!!.maxUses).isEqualTo(5)
        assertThat(WebSearchSupport.spec(anthropic, tools, AppSettings(webSearch = false), zone)).isNull()
        assertThat(WebSearchSupport.spec(anthropic, testModel(), AppSettings(), zone)).isNull()
        val proxy = anthropic.copy(presetId = null, baseUrl = "https://proxy.example")
        assertThat(WebSearchSupport.spec(proxy, tools, AppSettings(), zone)).isNull()
        val forced = proxy.copy(options = ProviderOptions(webSearch = true))
        assertThat(
            WebSearchSupport.spec(forced, tools, AppSettings(webSearchMaxUses = 10), zone)!!.maxUses
        ).isEqualTo(10)
        val officialHost = proxy.copy(baseUrl = "https://api.anthropic.com")
        assertThat(WebSearchSupport.spec(officialHost, tools, AppSettings(), zone)).isNotNull()
        assertThat(
            WebSearchSupport.spec(
                officialHost.copy(options = ProviderOptions(webSearch = false)),
                tools,
                AppSettings(),
                zone
            )
        )
            .isNull()
    }

    @Test
    fun `OpenAI's search is offered on its API with Responses only, and caps the window`() {
        val tools = testModel(capabilities = ModelCapabilities(tools = true))
        val zone = ZoneId.of("UTC")
        val responses =
            testProvider(presetId = "openai")
                .copy(apiFormat = ApiFormat.OPENAI_RESPONSES, baseUrl = "https://api.openai.com/v1")
        val spec = WebSearchSupport.spec(responses, tools, AppSettings(), zone)
        assertThat(spec).isNotNull()
        assertThat(WebSearchSupport.spec(responses.copy(apiFormat = ApiFormat.OPENAI_CHAT), tools, AppSettings(), zone))
            .isNull()
        val local = responses.copy(presetId = null, baseUrl = "http://10.0.2.2:8787/v1")
        assertThat(WebSearchSupport.spec(local, tools, AppSettings(), zone)).isNull()
        assertThat(
            WebSearchSupport.spec(local.copy(options = ProviderOptions(webSearch = true)), tools, AppSettings(), zone)
        ).isNotNull()
        assertThat(WebSearchSupport.pricePerSearch(responses)).isEqualTo(WebSearchSupport.USD_PER_SEARCH)
        assertThat(WebSearchSupport.pricePerSearch(responses.copy(apiFormat = ApiFormat.OPENAI_CHAT))).isNull()
        val big = tools.copy(contextWindow = 1_050_000)
        assertThat(WebSearchSupport.contextWindow(responses, big, spec)).isEqualTo(128_000)
        assertThat(WebSearchSupport.contextWindow(responses, big, null)).isEqualTo(1_050_000)
        assertThat(WebSearchSupport.contextWindow(responses, tools.copy(contextWindow = null), spec)).isEqualTo(128_000)
        assertThat(WebSearchSupport.contextWindow(responses, tools.copy(contextWindow = 32_000), spec))
            .isEqualTo(32_000)
        val anthropic = testProvider(presetId = "anthropic")
        assertThat(WebSearchSupport.contextWindow(anthropic, big, spec)).isEqualTo(1_050_000)
    }

    @Test
    fun `Google's search is never offered, also when it is forced on`() {
        val tools = testModel(capabilities = ModelCapabilities(tools = true))
        val gemini =
            testProvider(presetId = "gemini").copy(
                apiFormat = ApiFormat.GEMINI_INTERACTIONS,
                baseUrl = "https://generativelanguage.googleapis.com/v1beta"
            )
        for (choice in listOf(null, true, false)) {
            val provider = gemini.copy(options = ProviderOptions(webSearch = choice))
            assertThat(WebSearchSupport.spec(provider, tools, AppSettings(), ZoneId.of("UTC"))).isNull()
        }
        assertThat(WebSearchSupport.contextWindow(gemini, tools.copy(contextWindow = 1_048_576), null))
            .isEqualTo(1_048_576)
    }

    @Test
    fun `an opened page reads as such, and untitled sources list their address`() {
        val openAi = { json: String -> ProviderReplay(ApiFormat.OPENAI_RESPONSES, "m", json) }
        val parts =
            accumulate(
                StreamEvent.ServerToolStart(0, "ws_1", "web_search"),
                StreamEvent.ServerToolCall(0, "ws_1", "web_search", """{"url":"https://w.example/a"}""", openAi("{}")),
                StreamEvent.ServerToolResult(
                    "ws_1",
                    "web_search",
                    WebSearchResult(listOf(WebSource("https://w.example/a", ""))),
                    null
                )
            )
        assertThat(parts.map { it.text })
            .containsExactly(
                "[Opened the web page https://w.example/a]",
                "[Web search results:\n1. https://w.example/a]"
            )
            .inOrder()
        assertThat(parts.last().replayFormat).isNull()
    }
}
