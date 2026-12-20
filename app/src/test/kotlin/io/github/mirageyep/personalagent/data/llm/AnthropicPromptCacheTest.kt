package io.github.mirageyep.personalagent.data.llm

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.assertGolden
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.fixture
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.model
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.sseResponder
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.target
import io.github.mirageyep.personalagent.data.llm.anthropic.AnthropicAdapter
import io.github.mirageyep.personalagent.domain.llm.CacheLifetime
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.LlmMessage
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.llm.LlmRole
import io.github.mirageyep.personalagent.domain.llm.PromptCacheSpec
import io.github.mirageyep.personalagent.domain.llm.ProviderReplay
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.llm.ToolSpec
import io.github.mirageyep.personalagent.domain.llm.WebSearchSpec
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.ProviderOptions
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

/** Prompt cache marks in Anthropic requests (PLAN §9.4.5) and cache usage in the stream (§9.4.7). */
class AnthropicPromptCacheTest {
    private val hour = PromptCacheSpec(CacheLifetime.ONE_HOUR)
    private val minutes = PromptCacheSpec(CacheLifetime.FIVE_MINUTES)
    private val sonnet = "claude-sonnet-5-5"
    private val readFile =
        ToolSpec(
            "read_file",
            "Read a file.",
            """{"type":"object","properties":{"path":{"type":"string"}},"required":["path"]}"""
        )

    private fun replay(json: String) = ProviderReplay(ApiFormat.ANTHROPIC_MESSAGES, sonnet, json)

    private fun request(
        messages: List<LlmMessage>,
        cache: PromptCacheSpec? = hour,
        system: String? = "You are Cupcake.",
        tools: List<ToolSpec> = emptyList(),
        webSearch: WebSearchSpec? = null
    ) = ChatRequest(sonnet, system, messages, 16_000, tools = tools, webSearch = webSearch, cache = cache)

    private fun body(req: ChatRequest) = AnthropicAdapter.buildBody(model(sonnet), ProviderOptions(), req)

    private val firstTurn = listOf(LlmMessage.user("Hi"))

    private val nextTurn =
        listOf(
            LlmMessage.user("Hi"),
            LlmMessage(LlmRole.ASSISTANT, listOf(LlmPart.Text("Hello!"))),
            LlmMessage.user("How are you?")
        )

    private val toolStep =
        listOf(
            LlmMessage.user("Hi"),
            LlmMessage(LlmRole.ASSISTANT, listOf(LlmPart.Text("Hello!"))),
            LlmMessage.user("Fix the failing test"),
            LlmMessage(
                LlmRole.ASSISTANT,
                listOf(
                    LlmPart.Thinking(
                        "Read it.",
                        "c2lnLWE=",
                        replay("""{"type":"thinking","thinking":"Read it.","signature":"c2lnLWE="}""")
                    ),
                    LlmPart.ToolCall("toolu_A", "read_file", """{"path":"main.py"}""", replay("{}"))
                )
            ),
            LlmMessage(
                LlmRole.TOOL,
                listOf(LlmPart.ToolResult("toolu_A", "     1\tdef add(a, b): return a - b", false))
            )
        )

    private val search = WebSearchSpec(maxUses = 5, timezone = "Asia/Shanghai")

    private val searched =
        listOf(
            LlmMessage.user("Weather in Berlin?"),
            LlmMessage(
                LlmRole.ASSISTANT,
                listOf(
                    LlmPart.Text("I'll search."),
                    LlmPart.ServerToolCall(
                        "srvtoolu_01",
                        "web_search",
                        """{"query":"weather Berlin today"}""",
                        "[Searched the web for \"weather Berlin today\"]",
                        replay(
                            """{"type":"server_tool_use","id":"srvtoolu_01","name":"web_search",""" +
                                """"input":{"query":"weather Berlin today"}}"""
                        )
                    ),
                    LlmPart.ServerToolResult(
                        "srvtoolu_01",
                        "web_search",
                        "[Web search results:\n1. Berlin weather — https://weather.example/berlin]",
                        replay(
                            """{"type":"web_search_tool_result","tool_use_id":"srvtoolu_01",""" +
                                """"content":[{"type":"web_search_result","url":"https://weather.example/berlin",""" +
                                """"title":"Berlin weather","encrypted_content":"ZmFrZS0x"}]}"""
                        )
                    ),
                    LlmPart.Text(
                        "it is sunny",
                        replay(
                            """{"type":"text","text":"it is sunny","citations":[""" +
                                """{"type":"web_search_result_location",""" +
                                """"url":"https://weather.example/berlin","title":"Berlin weather",""" +
                                """"cited_text":"Sunny","encrypted_index":"aW5kZXgx"}]}"""
                        )
                    )
                )
            ),
            LlmMessage.user("And tomorrow?")
        )

    private val paused =
        listOf(
            LlmMessage.user("Research this"),
            LlmMessage(
                LlmRole.ASSISTANT,
                listOf(
                    LlmPart.ServerToolCall(
                        "srvtoolu_01",
                        "web_search",
                        """{"query":"weather Berlin today"}""",
                        "[Searched the web for \"weather Berlin today\"]",
                        replay("""{"type":"server_tool_use","id":"srvtoolu_01","name":"web_search","input":{}}""")
                    )
                )
            )
        )

    private val goldens =
        mapOf(
            "anthropic_cache_first_turn" to request(firstTurn),
            "anthropic_cache_next_turn" to request(nextTurn),
            "anthropic_cache_tool_step" to request(toolStep, tools = listOf(readFile)),
            "anthropic_cache_five_minutes" to request(toolStep, cache = minutes, tools = listOf(readFile)),
            "anthropic_cache_no_system" to request(firstTurn, system = null, tools = listOf(readFile)),
            "anthropic_cache_web_search" to request(searched, webSearch = search),
            "anthropic_cache_paused" to request(paused, webSearch = search)
        )

    @Test
    fun `marks go on the system prompt, the previous question and the last user turn`() {
        goldens.forEach { (name, req) -> assertGolden(name, body(req)) }
    }

    @Test
    fun `tool steps mark the question for an hour and the newest results for 5 minutes`() {
        val messages = body(request(toolStep, tools = listOf(readFile))).getValue("messages").jsonArray
        assertThat(marksOf(messages[2])).containsExactly("1h")
        assertThat(marksOf(messages[0])).isEmpty()
        assertThat(marksOf(messages.last())).containsExactly("5m")
        // The system prompt carries M1; tools carry none when there is a system prompt.
        val b = body(request(toolStep, tools = listOf(readFile)))
        assertThat(marksOf(b.getValue("system"))).containsExactly("1h")
        assertThat(marksOf(b.getValue("tools"))).isEmpty()
    }

    @Test
    fun `without a system prompt or tools there is no M1`() {
        val b = body(request(nextTurn, system = null))
        assertThat(b.keys).doesNotContain("system")
        assertThat(allMarks(b)).containsExactly("1h", "1h").inOrder()
    }

    @Test
    fun `every body keeps the rules and strips back to the uncached body`() {
        val inputs = goldens.values.flatMap { listOf(it, it.copy(cache = minutes)) } +
            request(toolStep + LlmMessage(LlmRole.ASSISTANT, listOf(LlmPart.Text("Fixed."))) + nextTurn.last())
        for (req in inputs) {
            val b = body(req)
            val marks = allMarks(b)
            assertWithMessage("$req").that(marks.size).isAtMost(3)
            assertWithMessage("1h after 5m in $req").that(marks.dropWhile { it == "1h" }.all { it == "5m" }).isTrue()
            b.getValue("messages").jsonArray.map { it.jsonObject }.forEach { turn ->
                turn.getValue("content").jsonArray.map { it.jsonObject }.forEach { block ->
                    val type = block.getValue("type").jsonPrimitive.content
                    if ("cache_control" in block) {
                        assertThat(turn.getValue("role").jsonPrimitive.content).isEqualTo("user")
                        assertThat(type).isNoneOf("thinking", "redacted_thinking")
                        if (type == "text") assertThat(block.getValue("text").jsonPrimitive.content).isNotEmpty()
                    }
                }
            }
            assertThat(strip(b)).isEqualTo(body(req.copy(cache = null)))
        }
    }

    @Test
    fun `cache usage counts one-hour writes, and a later event without them keeps the count`() = runTest {
        val rec = LlmTestSupport.Recorder(sseResponder(fixture("anthropic_cache_usage.sse")))
        val events = AnthropicAdapter(rec.client).stream(target(), request(firstTurn)).toList()
        val expected =
            TokenUsage(
                inputTokens = 3_640,
                outputTokens = 120,
                cacheReadTokens = 3_000,
                cacheWriteTokens = 600,
                cacheWrite1hTokens = 400
            )
        assertThat((events.last() as StreamEvent.Completed).usage).isEqualTo(expected)
        assertThat(rec.lastBody.getValue("system").toString()).contains("\"ttl\":\"1h\"")

        val shortDelta =
            fixture("anthropic_cache_usage.sse").lines().joinToString("\n") { line ->
                if (line.contains("\"message_delta\"")) {
                    "data: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}," +
                        "\"usage\":{\"output_tokens\":120}}"
                } else {
                    line
                }
            }
        val again =
            AnthropicAdapter(LlmTestSupport.Recorder(sseResponder(shortDelta)).client)
                .stream(target(), request(firstTurn)).toList()
        assertThat((again.last() as StreamEvent.Completed).usage).isEqualTo(expected)
    }

    /** "1h" or "5m" for every `cache_control` under [element], in document order. */
    private fun marksOf(element: JsonElement): List<String> = when (element) {
        is JsonObject ->
            element.entries.flatMap { (key, value) ->
                if (key == "cache_control") {
                    val ttl = (value.jsonObject["ttl"] as? JsonPrimitive)?.content
                    listOf(if (ttl == "1h") "1h" else "5m")
                } else {
                    marksOf(value)
                }
            }

        is JsonArray -> element.flatMap(::marksOf)

        else -> emptyList()
    }

    /** In prefix order: tools, system, messages. */
    private fun allMarks(b: JsonObject) =
        listOf("tools", "system", "messages").flatMap { key -> b[key]?.let(::marksOf).orEmpty() }

    private fun strip(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> {
            val stripped = JsonObject(element.filterKeys { it != "cache_control" }.mapValues { strip(it.value) })
            val system = stripped["system"] as? JsonArray
            if (system != null && system.size == 1) {
                JsonObject(stripped + ("system" to system.single().jsonObject.getValue("text")))
            } else {
                stripped
            }
        }

        is JsonArray -> JsonArray(element.map(::strip))

        else -> element
    }
}
