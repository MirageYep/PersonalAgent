package io.github.mirageyep.personalagent.domain.chat

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.llm.CacheLifetime
import io.github.mirageyep.personalagent.domain.llm.PromptCacheSpec
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.PromptCacheMode
import io.github.mirageyep.personalagent.domain.tools.shell.ShellReadiness
import io.github.mirageyep.personalagent.domain.tools.shell.ShellStatus
import io.github.mirageyep.personalagent.testing.ChatWorld
import io.github.mirageyep.personalagent.testing.testConversation
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Prompt caching in the coordinator (PLAN §9.4.8). */
class GenerationCoordinatorCacheTest {
    private lateinit var w: ChatWorld

    private fun cacheTest(
        settings: AppSettings = AppSettings(activeModelRef = "m1"),
        block: suspend TestScope.() -> Unit
    ) = runTest {
        w = ChatWorld(this, settings) { currentTime }
        w.models.rows.value =
            listOf(
                testModel(
                    capabilities = ModelCapabilities(tools = true),
                    pricing = ModelPricing(inputPerMTok = 2.0, outputPerMTok = 10.0)
                )
            )
        w.shell.status = ShellStatus(ShellReadiness.NOT_INSTALLED, null)
        w.conversations.saveConversation(testConversation("c1", 0))
        block()
    }

    @Test
    fun `chat steps on Anthropic's API carry the cache spec, titles do not`() = cacheTest {
        var step = 0
        w.gateway.reply = {
            if (step++ == 0) {
                emit(StreamEvent.ToolCallStart(0, "t1", "get_time"))
                emit(StreamEvent.ToolCallComplete(0, "t1", "get_time", "{}", null))
                emit(StreamEvent.Completed(StopReason.TOOL_USE, TokenUsage(inputTokens = 100, outputTokens = 10)))
            } else {
                emit(StreamEvent.TextDelta("It is noon."))
                emit(StreamEvent.Completed(StopReason.END_TURN, TokenUsage(inputTokens = 200, outputTokens = 20)))
            }
        }
        w.coordinator.send("c1", "What time is it?")
        advanceUntilIdle()
        val requests = w.gateway.streamed.map { it.second }
        assertThat(requests).hasSize(2)
        assertThat(requests.map { it.cache }.distinct()).containsExactly(PromptCacheSpec(CacheLifetime.ONE_HOUR))
        assertThat(w.gateway.completed.map { it.second.cache }.distinct()).containsExactly(null)
    }

    @Test
    fun `no spec with the setting Off, another format or a custom host on Automatic`() =
        cacheTest(AppSettings(activeModelRef = "m1", promptCache = PromptCacheMode.OFF)) {
            w.coordinator.send("c1", "Hi")
            advanceUntilIdle()
            assertThat(w.gateway.streamed.last().second.cache).isNull()

            w.settings.update { it.copy(promptCache = PromptCacheMode.FIVE_MINUTES) }
            w.coordinator.send("c1", "Again")
            advanceUntilIdle()
            assertThat(w.gateway.streamed.last().second.cache).isEqualTo(PromptCacheSpec(CacheLifetime.FIVE_MINUTES))

            w.providers.rows.value = listOf(testProvider().copy(baseUrl = "http://10.0.2.2:8787"))
            w.coordinator.send("c1", "Custom")
            advanceUntilIdle()
            assertThat(w.gateway.streamed.last().second.cache).isNull()

            w.providers.rows.value =
                listOf(testProvider().copy(apiFormat = ApiFormat.OPENAI_CHAT, baseUrl = "https://api.openai.com/v1"))
            w.coordinator.send("c1", "OpenAI")
            advanceUntilIdle()
            assertThat(w.gateway.streamed.last().second.cache).isNull()
        }

    @Test
    fun `cache usage is stored and priced with Anthropic's rule`() = cacheTest {
        val usage =
            TokenUsage(
                inputTokens = 3_640,
                outputTokens = 120,
                cacheReadTokens = 3_000,
                cacheWriteTokens = 600,
                cacheWrite1hTokens = 400
            )
        w.gateway.reply = {
            emit(StreamEvent.TextDelta("Hello"))
            emit(StreamEvent.Completed(StopReason.END_TURN, usage))
        }
        w.coordinator.send("c1", "Hi")
        advanceUntilIdle()
        val event = w.usage.events.single()
        assertThat(event.usage.cacheWrite1hTokens).isEqualTo(400)
        // 40×2 + 3,000×0.2 + 200×2.5 + 400×4 + 120×10, over a million.
        val expected = (40 * 2 + 3_000 * 0.2 + 200 * 2.5 + 400 * 4 + 120 * 10) / 1e6
        assertThat(event.costUsd).isWithin(1e-12).of(expected)
        val reply = w.conversations.observeMessages("c1").first().single { it.role == MessageRole.ASSISTANT }
        assertThat(reply.usage!!.cacheWrite1hTokens).isEqualTo(400)
        assertThat(reply.costUsd).isWithin(1e-12).of(expected)
    }
}
