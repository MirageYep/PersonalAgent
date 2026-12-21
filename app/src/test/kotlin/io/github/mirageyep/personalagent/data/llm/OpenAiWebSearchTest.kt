package io.github.mirageyep.personalagent.data.llm

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.assertGolden
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.fixture
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.model
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.provider
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.sseResponder
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.target
import io.github.mirageyep.personalagent.data.llm.openai.OpenAiResponsesAdapter
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.Citation
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.LlmMessage
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.llm.LlmRole
import io.github.mirageyep.personalagent.domain.llm.ProviderReplay
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.llm.ToolSpec
import io.github.mirageyep.personalagent.domain.llm.WebSearchResult
import io.github.mirageyep.personalagent.domain.llm.WebSearchSpec
import io.github.mirageyep.personalagent.domain.llm.WebSource
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** OpenAI's server-side web search on Responses (PLAN §9.4.20): body, replay and stream. */
class OpenAiWebSearchTest {
    private val sol = "gpt-6.2-sol"
    private val caps =
        ModelCapabilities(
            vision = true,
            tools = true,
            reasoning = true,
            reasoningEfforts = LlmTestSupport.ALL_EFFORTS,
            canDisableReasoning = false,
            temperature = false
        )
    private val search = WebSearchSpec(maxUses = 5, timezone = "Europe/Berlin")
    private val getTime =
        ToolSpec(
            "get_time",
            "Current date and time.",
            """{"type":"object","properties":{"timezone":{"type":"string"}}}"""
        )

    private fun openAi(json: String) = ProviderReplay(ApiFormat.OPENAI_RESPONSES, sol, json)

    private val reasoning = """{"id":"rs_S","type":"reasoning","summary":[],"encrypted_content":"ZW5jLVM="}"""
    private val searchItem =
        """{"id":"ws_1","type":"web_search_call","status":"completed",""" +
            """"action":{"type":"search","query":"weather Berlin today",""" +
            """"sources":[{"type":"url","url":"https://weather.example/berlin"}]}}"""
    private val messageItem =
        """{"id":"msg_S","type":"message","status":"completed","role":"assistant","content":[{"type":"output_text",""" +
            """"text":"Cloudy ([weather.example](https://weather.example/berlin)).","annotations":[{"type":""" +
            """"url_citation","start_index":8,"end_index":58,"url":"https://weather.example/berlin",""" +
            """"title":"Berlin weather"}]}]}"""

    /** An earlier OpenAI search answer, as the coordinator passes it back. */
    private val openAiTurn =
        listOf(
            LlmMessage.user("Weather in Berlin?"),
            LlmMessage(
                LlmRole.ASSISTANT,
                listOf(
                    LlmPart.Thinking("", null, openAi(reasoning)),
                    LlmPart.ServerToolCall(
                        "ws_1",
                        "web_search",
                        """{"query":"weather Berlin today"}""",
                        "[Searched the web for \"weather Berlin today\"]",
                        openAi(searchItem)
                    ),
                    LlmPart.ServerToolResult(
                        "ws_1",
                        "web_search",
                        "[Web search results:\n1. https://weather.example/berlin]",
                        null
                    ),
                    LlmPart.Text("Cloudy ([weather.example](https://weather.example/berlin)).", openAi(messageItem))
                )
            ),
            LlmMessage.user("And tomorrow?")
        )

    /** Claude's search parts from an earlier turn on another provider. */
    private val claudeTurn =
        listOf(
            LlmMessage(
                LlmRole.ASSISTANT,
                listOf(
                    LlmPart.ServerToolCall(
                        "srvtoolu_01",
                        "web_search",
                        """{"query":"weather Berlin"}""",
                        "[Searched the web for \"weather Berlin\"]",
                        ProviderReplay(ApiFormat.ANTHROPIC_MESSAGES, "claude-sonnet-5-5", "{}")
                    ),
                    LlmPart.ServerToolResult(
                        "srvtoolu_01",
                        "web_search",
                        "[Web search results:\n1. Berlin weather — https://weather.example/berlin]",
                        ProviderReplay(ApiFormat.ANTHROPIC_MESSAGES, "claude-sonnet-5-5", "{}")
                    ),
                    LlmPart.Text("It is ", null),
                    LlmPart.Text(
                        "sunny",
                        ProviderReplay(ApiFormat.ANTHROPIC_MESSAGES, "claude-sonnet-5-5", "{}")
                    )
                )
            ),
            LlmMessage.user("Thanks")
        )

    private fun request(
        messages: List<LlmMessage>,
        webSearch: WebSearchSpec? = search,
        tools: List<ToolSpec> = listOf(getTime)
    ) = ChatRequest(
        modelId = sol,
        system = "You are Cupcake.",
        messages = messages,
        maxOutputTokens = 16_000,
        tools = tools,
        webSearch = webSearch
    )

    private fun body(req: ChatRequest) = OpenAiResponsesAdapter.buildBody(model(sol, caps), req)

    @Test
    fun `the search tool comes last with the time zone, the sources asked for and the call cap`() {
        assertGolden(
            "openai_responses_web_search_first",
            body(request(listOf(LlmMessage.user("What's on in Berlin tonight?"))))
        )
    }

    @Test
    fun `search items and cited messages go back as received with search on`() {
        val b = body(request(openAiTurn))
        assertGolden("openai_responses_web_search_replay", b)
        // The call item holds the result: nothing goes after it.
        assertThat(b.toString()).doesNotContain("[Web search results")
    }

    @Test
    fun `with search off, and for Claude's parts, the readable text goes instead`() {
        val b = body(request(openAiTurn.dropLast(1) + claudeTurn, webSearch = null))
        assertGolden("openai_responses_web_search_flattened", b)
        assertThat(b.toString()).doesNotContain("ws_1")
        assertThat(b.toString()).doesNotContain("rs_S")
    }

    @Test
    fun `a search stream gives the call, its sources, citations and one counted search`() = runTest {
        val events = stream("openai_responses_web_search.sse")
        assertThat(events.filterIsInstance<StreamEvent.ServerToolStart>().single().id).isEqualTo("ws_1")
        val call = events.filterIsInstance<StreamEvent.ServerToolCall>().single()
        assertThat(call.inputJson).isEqualTo("""{"query":"weather Berlin today"}""")
        assertThat(call.replay.json).contains("\"type\":\"web_search_call\"")
        val result = events.filterIsInstance<StreamEvent.ServerToolResult>().single()
        assertThat(result.replay).isNull()
        assertThat(result.result)
            .isEqualTo(
                WebSearchResult(
                    listOf(WebSource("https://weather.example/berlin", ""), WebSource("https://news.example/today", ""))
                )
            )
        val end = events.filterIsInstance<StreamEvent.TextBlockEnd>().single()
        assertThat(end.citations).containsExactly(Citation("https://weather.example/berlin", "Berlin weather"))
        assertThat((events.last() as StreamEvent.Completed).usage!!.webSearchRequests).isEqualTo(1)
    }

    @Test
    fun `failed searches and opened pages are not counted`() = runTest {
        val events = stream("openai_responses_web_search_failed.sse")
        val results = events.filterIsInstance<StreamEvent.ServerToolResult>()
        assertThat(results.map { it.result.errorCode }).containsExactly("failed", null).inOrder()
        assertThat(results.last().result.sources).containsExactly(WebSource("https://weather.example/berlin", ""))
        assertThat(events.filterIsInstance<StreamEvent.ServerToolCall>().last().inputJson)
            .isEqualTo("""{"url":"https://weather.example/berlin"}""")
        assertThat((events.last() as StreamEvent.Completed).usage!!.webSearchRequests).isNull()
    }

    @Test
    fun `OpenAI refusing the tool is its own error`() {
        val e =
            ErrorMapper.fromHttp(
                400,
                """{"error":{"message":"Tool 'web_search' is not supported with this model.",""" +
                    """"type":"invalid_request_error","param":"tools","code":null}}"""
            )
        assertThat(e).isInstanceOf(LlmError.WebSearchUnavailable::class.java)
    }

    private suspend fun stream(name: String): List<StreamEvent> {
        val rec = LlmTestSupport.Recorder(sseResponder(fixture(name)))
        return OpenAiResponsesAdapter(rec.client)
            .stream(
                target(provider(ApiFormat.OPENAI_RESPONSES), model(sol, caps)),
                request(listOf(LlmMessage.user("x")))
            )
            .toList()
    }
}
