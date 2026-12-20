package io.github.mirageyep.personalagent.data.llm

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.common.SystemClock
import io.github.mirageyep.personalagent.core.common.UuidGenerator
import io.github.mirageyep.personalagent.data.llm.anthropic.AnthropicAdapter
import io.github.mirageyep.personalagent.domain.llm.CacheLifetime
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.ConnectionStatus
import io.github.mirageyep.personalagent.domain.llm.LlmMessage
import io.github.mirageyep.personalagent.domain.llm.PromptCacheSpec
import io.github.mirageyep.personalagent.domain.llm.ResolvedProvider
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.UsagePurpose
import io.github.mirageyep.personalagent.domain.repository.UsageRepository
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * Optional smoke test against the real Anthropic API. Skipped unless `PA_LIVE_ANTHROPIC_KEY` is set;
 * never runs in CI. Uses Claude Haiku 5.5 with a tiny prompt (costs a fraction of a cent).
 */
class AnthropicLiveTest {
    private val key: String? = System.getenv("PA_LIVE_ANTHROPIC_KEY")

    @Before
    fun requireKey() = assumeTrue("PA_LIVE_ANTHROPIC_KEY not set", !key.isNullOrBlank())

    private fun gateway() = LlmGatewayImpl(
        adapters = listOf(AnthropicAdapter(HttpClientFactory.create(debugLogging = false))),
        lanAccess = { false },
        usage =
            object : UsageRepository {
                override suspend fun record(event: io.github.mirageyep.personalagent.domain.model.UsageEvent) = Unit

                override fun observeCostSince(sinceMillis: Long) = flowOf(0.0)
            },
        clock = SystemClock,
        ids = UuidGenerator
    )

    @Test
    fun `lists models, tests the connection and streams a reply`() = runBlocking {
        val provider = ResolvedProvider(LlmTestSupport.provider(), key)
        val gw = gateway()
        assertThat(gw.listModels(provider).map { it.id }).contains("claude-haiku-5-5")
        assertThat(gw.testConnection(provider, null).status).isEqualTo(ConnectionStatus.OK)

        val haiku = LlmTestSupport.model("claude-haiku-5-5", LlmTestSupport.claudeCaps(canDisable = true))
        val result =
            gw.complete(
                LlmTestSupport.target(model = haiku, key = key),
                ChatRequest(
                    "claude-haiku-5-5",
                    "Answer in one word.",
                    listOf(LlmMessage.user("Capital of France?")),
                    256,
                    reasoningEffort = ReasoningEffort.LOW
                ),
                UsagePurpose.TEST
            )
        assertThat(result.text).ignoringCase().contains("paris")
        assertThat(result.stopReason).isEqualTo(StopReason.END_TURN)
        assertThat(result.usage!!.outputTokens).isGreaterThan(0)
    }

    @Test
    fun `a repeated system prompt is read from the cache, written for an hour first`() = runBlocking {
        val haiku = LlmTestSupport.model("claude-haiku-5-5", LlmTestSupport.claudeCaps(canDisable = true))
        val target = LlmTestSupport.target(model = haiku, key = key)
        // About 2,000 tokens, above Haiku 5.5's 512-token minimum; random so an earlier run's entry is not reused.
        val system = "Answer in one word. Reference ${System.nanoTime()}: " + "lorem ipsum dolor sit amet ".repeat(400)
        val request =
            ChatRequest(
                "claude-haiku-5-5",
                system,
                listOf(LlmMessage.user("Capital of France?")),
                256,
                reasoningEffort = ReasoningEffort.NONE,
                cache = PromptCacheSpec(CacheLifetime.ONE_HOUR)
            )
        val first = gateway().complete(target, request, UsagePurpose.TEST).usage!!
        assertThat(first.cacheWrite1hTokens ?: 0).isGreaterThan(0)
        val second = gateway().complete(target, request, UsagePurpose.TEST).usage!!
        assertThat(second.cacheReadTokens ?: 0).isGreaterThan(0)
    }
}
