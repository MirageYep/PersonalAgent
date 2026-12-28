package io.github.mirageyep.personalagent.data.llm

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.FAKE_KEY
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.assertGolden
import io.github.mirageyep.personalagent.data.llm.LlmTestSupport.provider
import io.github.mirageyep.personalagent.data.llm.anthropic.AnthropicAdapter
import io.github.mirageyep.personalagent.data.llm.gemini.GeminiInteractionsAdapter
import io.github.mirageyep.personalagent.data.llm.openai.OpenAiChatAdapter
import io.github.mirageyep.personalagent.data.llm.openai.OpenAiResponsesAdapter
import io.github.mirageyep.personalagent.domain.llm.EmbeddingRequest
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.ResolvedProvider
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** The wire formats of embeddings; answers are hand-written from the docs. */
class EmbeddingsTest {
    private val texts = listOf("User eats vegetarian", "User lives in Lyon")
    private val request = EmbeddingRequest("text-embedding-3-small", texts, question = false, dimensions = 768)
    private val openAi = ResolvedProvider(provider(ApiFormat.OPENAI_CHAT), FAKE_KEY)
    private val gemini =
        ResolvedProvider(
            provider(ApiFormat.GEMINI_INTERACTIONS, baseUrl = "https://generativelanguage.googleapis.com/v1beta"),
            FAKE_KEY
        )

    private fun answers(vararg bodies: String): LlmTestSupport.Recorder {
        val left = ArrayDeque(bodies.toList())
        return LlmTestSupport.Recorder { respond(left.removeFirst(), HttpStatusCode.OK) }
    }

    private fun assertUnreadable(result: Result<*>) =
        assertThat(result.exceptionOrNull()).isInstanceOf(LlmError.Parse::class.java)

    @Test
    fun `OpenAI's answer is put in the order of the texts, with vectors of length 1`() = runTest {
        val rec =
            answers(
                """{"data":[{"index":1,"embedding":[0,2]},{"index":0,"embedding":[3,4]}],"usage":{"prompt_tokens":9}}"""
            )
        val result = OpenAiChatAdapter(rec.client).embed(openAi, request)
        assertThat(result.vectors.map { it.toList() })
            .containsExactly(listOf(0.6f, 0.8f), listOf(0f, 1f)).inOrder()
        assertThat(result.inputTokens).isEqualTo(9)
        assertThat(rec.requests.single().url.toString()).isEqualTo("https://api.openai.com/v1/embeddings")
        assertThat(rec.requests.single().headers["Authorization"]).isEqualTo("Bearer $FAKE_KEY")
        assertGolden("openai_embeddings", rec.lastBody)
    }

    @Test
    fun `Responses providers use the same call`() = runTest {
        val rec = answers("""{"data":[{"embedding":[1,0]},{"embedding":[0,1]}]}""")
        val p = ResolvedProvider(provider(ApiFormat.OPENAI_RESPONSES), FAKE_KEY)
        val result = OpenAiResponsesAdapter(rec.client).embed(p, request)
        assertThat(result.vectors).hasSize(2)
        assertThat(result.inputTokens).isNull()
    }

    @Test
    fun `a server that makes one vector of a list gets the texts one at a time`() = runTest {
        fun one(x: Int, y: Int) = """{"data":[{"index":0,"embedding":[$x,$y]}],"usage":{"prompt_tokens":5}}"""
        val rec = answers(one(1, 1), one(1, 0), one(0, 1))
        val result = OpenAiChatAdapter(rec.client).embed(openAi, request)
        assertThat(result.vectors.map { it.toList() }).containsExactly(listOf(1f, 0f), listOf(0f, 1f)).inOrder()
        assertThat(result.inputTokens).isEqualTo(15)
        assertThat(rec.requests).hasSize(3)
    }

    @Test
    fun `answers without usable vectors are errors`() = runTest {
        for (body in listOf("{}", "no JSON", """{"data":[{"embedding":[0,0]},{"embedding":[1,0]}]}""")) {
            assertUnreadable(runCatching { OpenAiChatAdapter(answers(body).client).embed(openAi, request) })
        }
        val one = answers("""{"embeddings":[{"values":[1,0]}]}""")
        assertUnreadable(runCatching { GeminiInteractionsAdapter(one.client).embed(gemini, request) })
    }

    @Test
    fun `Gemini gets an entry for each text`() = runTest {
        val body = """{"embeddings":[{"values":[3,4]},{"values":[0,2]}]}"""
        val rec = answers(body, body)
        val adapter = GeminiInteractionsAdapter(rec.client)
        val result = adapter.embed(gemini, request.copy(modelId = "gemini-embedding-2"))
        assertThat(result.vectors.map { it.toList() }).containsExactly(listOf(0.6f, 0.8f), listOf(0f, 1f)).inOrder()
        assertThat(result.inputTokens).isNull()
        assertThat(rec.requests.single().url.toString().replace("%3A", ":")).isEqualTo(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-embedding-2:batchEmbedContents"
        )
        assertGolden("gemini_embeddings_2", rec.lastBody)
        adapter.embed(gemini, request.copy(modelId = "gemini-embedding-001", question = true))
        assertGolden("gemini_embeddings_001", rec.lastBody)
    }

    @Test
    fun `the task of gemini-embedding-2 is in the text for whoever serves it`() {
        val r = request.copy(modelId = "google/gemini-embedding-2", texts = listOf("What now?"))
        assertThat(
            EmbeddingWire.texts(r.copy(question = true))
        ).containsExactly("task: search result | query: What now?")
        assertThat(EmbeddingWire.texts(r)).containsExactly("title: none | text: What now?")
        assertThat(EmbeddingWire.texts(r.copy(modelId = "embeddinggemma"))).containsExactly("What now?")
    }

    @Test
    fun `Anthropic has none, and nothing is sent`() = runTest {
        val rec = answers()
        val e = runCatching { AnthropicAdapter(rec.client).embed(ResolvedProvider(provider(), FAKE_KEY), request) }
        assertThat(e.exceptionOrNull()).isInstanceOf(LlmError.InvalidRequest::class.java)
        assertThat(rec.requests).isEmpty()
    }
}
