package io.github.mirageyep.personalagent.data.llm

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.assertGolden
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.fixture
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.model
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.sseResponder
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.target
import io.github.mirageyep.personalagent.data.llm.anthropic.AnthropicAdapter
import io.github.mirageyep.personalagent.data.llm.openai.OpenAiChatAdapter
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.Citation
import io.github.mirageyep.personalagent.domain.llm.ErrorDetails
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.LlmMessage
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.llm.LlmRole
import io.github.mirageyep.personalagent.domain.llm.ProviderReplay
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.llm.ToolSpec
import io.github.mirageyep.personalagent.domain.llm.WebSearchResult
import io.github.mirageyep.personalagent.domain.llm.WebSearchSpec
import io.github.mirageyep.personalagent.domain.llm.WebSource
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.ProviderOptions
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Claude's server-side web search (PLAN §9.3.9): request body, stream events and the replay rule. */
class AnthropicWebSearchTest {
    private val model = "claude-sonnet-5-5"
    private val search = WebSearchSpec(maxUses = 5, timezone = "Asia/Shanghai")
    private val getTime = ToolSpec("get_time", "Get the time.", """{"type":"object","properties":{}}""")

    private fun replay(json: String, modelId: String = model) =
        ProviderReplay(ApiFormat.ANTHROPIC_MESSAGES, modelId, json)

    private val call =
        LlmPart.ServerToolCall(
            "srvtoolu_01",
            "web_search",
            """{"query":"weather Berlin today"}""",
            "[Searched the web for \"weather Berlin today\"]",
            replay(
                """{"type":"server_tool_use","id":"srvtoolu_01","name":"web_search",""" +
                    """"input":{"query":"weather Berlin today"}}"""
            )
        )
    private val result =
        LlmPart.ServerToolResult(
            "srvtoolu_01",
            "web_search",
            "[Web search results:\n1. Berlin weather — https://weather.example/berlin]",
            replay(
                """{"type":"web_search_tool_result","tool_use_id":"srvtoolu_01",""" +
                    """"content":[{"type":"web_search_result","url":"https://weather.example/berlin",""" +
                    """"title":"Berlin weather","encrypted_content":"ZmFrZS0x"}]}"""
            )
        )
    private val cited =
        LlmPart.Text(
            "it is sunny",
            replay(
                """{"type":"text","text":"it is sunny","citations":[{"type":"web_search_result_location",""" +
                    """"url":"https://weather.example/berlin","title":"Berlin weather","cited_text":"Sunny",""" +
                    """"encrypted_index":"aW5kZXgx"}]}"""
            )
        )
    private val history =
        listOf(
            LlmMessage.user("Weather in Berlin?"),
            LlmMessage(
                LlmRole.ASSISTANT,
                listOf(LlmPart.Text("I'll search."), call, result, LlmPart.Text("Here: "), cited)
            ),
            LlmMessage.user("And tomorrow?")
        )

    private fun request(
        messages: List<LlmMessage> = history,
        webSearch: WebSearchSpec? = search,
        modelId: String = model,
        tools: List<ToolSpec> = emptyList()
    ) = ChatRequest(modelId, "You are Cupcake.", messages, 16_000, tools = tools, webSearch = webSearch)

    private fun body(req: ChatRequest) = AnthropicAdapter.buildBody(model(req.modelId), ProviderOptions(), req)

    @Test
    fun `the web search tool comes after the function tools, with only the time zone as location`() {
        val b = body(request(listOf(LlmMessage.user("Hi")), tools = listOf(getTime)))
        assertGolden("anthropic_web_search_tool", b)
        val alone = body(request(listOf(LlmMessage.user("Hi")))).getValue("tools").toString()
        assertThat(alone).isEqualTo(
            """[{"type":"web_search_20250305","name":"web_search","max_uses":5,""" +
                """"user_location":{"type":"approximate","timezone":"Asia/Shanghai"}}]"""
        )
        assertThat(body(request(listOf(LlmMessage.user("Hi")), webSearch = null)).keys).doesNotContain("tools")
    }

    @Test
    fun `search blocks and cited text go back as received to the same model with search on`() {
        val b = body(request())
        assertGolden("anthropic_web_search_replay", b)
        assertThat(b.toString()).contains("\"encrypted_content\":\"ZmFrZS0x\"")
        assertThat(b.toString()).contains("\"encrypted_index\":\"aW5kZXgx\"")
    }

    @Test
    fun `any other request gets the readable text`() {
        val off = body(request(webSearch = null))
        assertGolden("anthropic_web_search_flattened", off)
        assertThat(off.toString()).doesNotContain("encrypted")
        assertThat(off.toString()).contains("[Searched the web for \\\"weather Berlin today\\\"]")
        val other = body(request(modelId = "claude-opus-5-5")).toString()
        assertThat(other).doesNotContain("encrypted")
        assertThat(other).doesNotContain("server_tool_use")
    }

    @Test
    fun `paused content and a mixed step keep their order`() {
        val open =
            listOf(
                LlmMessage.user("Research this"),
                LlmMessage(LlmRole.ASSISTANT, listOf(call))
            )
        assertGolden("anthropic_web_search_pause_resume", body(request(open)))
        val mixed =
            listOf(
                LlmMessage.user("When does it open, and what time is it?"),
                LlmMessage(
                    LlmRole.ASSISTANT,
                    listOf(call, LlmPart.ToolCall("toolu_05", "get_time", "{}", replay("{}")))
                ),
                LlmMessage(LlmRole.TOOL, listOf(LlmPart.ToolResult("toolu_05", "14:05", false))),
                LlmMessage(LlmRole.ASSISTANT, listOf(result, LlmPart.Text("Open until 18:00.")))
            )
        assertGolden("anthropic_web_search_mixed", body(request(mixed, tools = listOf(getTime))))
    }

    @Test
    fun `a search stream gives server parts, cited text and the search count`() = runTest {
        val rec = LlmTestSupport.Recorder(sseResponder(fixture("anthropic_web_search.sse")))
        val events =
            AnthropicAdapter(rec.client).stream(target(), request(listOf(LlmMessage.user("Weather?")))).toList()
        val serverCall = events.filterIsInstance<StreamEvent.ServerToolCall>().single()
        assertThat(serverCall.id to serverCall.inputJson)
            .isEqualTo("srvtoolu_01" to "{\"query\": \"weather Berlin today\"}")
        assertThat(serverCall.replay.json)
            .isEqualTo(
                """{"type":"server_tool_use","id":"srvtoolu_01","name":"web_search",""" +
                    """"input":{"query":"weather Berlin today"}}"""
            )
        val serverResult = events.filterIsInstance<StreamEvent.ServerToolResult>().single()
        assertThat(serverResult.result)
            .isEqualTo(
                WebSearchResult(
                    listOf(
                        WebSource("https://weather.example/berlin", "Berlin weather", "December 19, 2026"),
                        WebSource("https://news.example/berlin", "Berlin today")
                    )
                )
            )
        assertThat(serverResult.replay!!.json).contains("\"encrypted_content\":\"ZmFrZS0x\"")
        val ends = events.filterIsInstance<StreamEvent.TextBlockEnd>()
        assertThat(ends.map { it.citations.size }).containsExactly(0, 0, 1).inOrder()
        assertThat(ends.last().citations.single())
            .isEqualTo(Citation("https://weather.example/berlin", "Berlin weather", "Sunny, 3°C"))
        assertThat(ends.last().replay!!.json).contains("\"text\":\"it is sunny and 3°C\"")
        val done = events.last() as StreamEvent.Completed
        assertThat(done.stopReason).isEqualTo(StopReason.END_TURN)
        assertThat(done.usage!!.webSearchRequests).isEqualTo(1)
        // The server call's input never shows up as a client call.
        assertThat(events.filterIsInstance<StreamEvent.ToolCallDelta>()).isEmpty()
    }

    @Test
    fun `failed searches, pauses and mixed steps are reported`() = runTest {
        suspend fun events(name: String) = AnthropicAdapter(LlmTestSupport.Recorder(sseResponder(fixture(name))).client)
            .stream(target(), request(listOf(LlmMessage.user("x")))).toList()
        val failed = events("anthropic_web_search_error.sse").filterIsInstance<StreamEvent.ServerToolResult>().single()
        assertThat(failed.result.errorCode).isEqualTo("max_uses_exceeded")
        assertThat((events("anthropic_web_search_pause.sse").last() as StreamEvent.Completed).stopReason)
            .isEqualTo(StopReason.PAUSED)
        val mixed = events("anthropic_web_search_mixed.sse")
        assertThat(mixed.filterIsInstance<StreamEvent.ServerToolCall>()).hasSize(1)
        assertThat(mixed.filterIsInstance<StreamEvent.ToolCallComplete>().single().name).isEqualTo("get_time")
        assertThat((mixed.last() as StreamEvent.Completed).stopReason).isEqualTo(StopReason.TOOL_USE)
    }

    @Test
    fun `other providers get search parts as text, with cited blocks joined`() {
        val b =
            OpenAiChatAdapter.buildBody(
                model("gpt-6"),
                ProviderOptions(),
                request(modelId = "gpt-6", webSearch = null)
            )
        assertGolden("openai_web_search_flattened", b)
        assertThat(b.toString()).contains("Here: it is sunny")
    }

    @Test
    fun `a disabled web search is its own error`() {
        val e =
            ErrorMapper.fromHttp(
                400,
                """{"type":"error","error":{"type":"invalid_request_error",""" +
                    """"message":"Web search is not enabled for this organization."}}"""
            )
        assertThat(e).isInstanceOf(LlmError.WebSearchUnavailable::class.java)
        assertThat(e.code).isEqualTo("web_search_unavailable")
        assertThat(LlmError.WebSearchUnavailable(ErrorDetails(400)).code).isEqualTo("web_search_unavailable")
    }
}
