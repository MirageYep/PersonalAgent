package io.github.mirageyep.personalagent.domain.llm

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.mirageyep.personalagent.data.catalog.CatalogParser
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import java.io.File
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test

/** Where a new level or persona can be said in the middle of a chat (PLAN §9.6.7). */
class MidChatTest {
    private val anthropic = testProvider()
    private val openAi =
        testProvider().copy(apiFormat = ApiFormat.OPENAI_RESPONSES, baseUrl = "https://api.openai.com/v1")
    private val hour = PromptCacheSpec(CacheLifetime.ONE_HOUR)

    private fun claude(id: String, cache: PromptCacheSpec? = hour) =
        MidChat.support(anthropic, testModel(modelId = id), cache)

    private fun gpt(id: String) = MidChat.support(openAi, testModel(modelId = id), null)

    private fun MidChatSupport?.short() = when {
        this == null -> "-"
        level && persona -> "level, persona, $defaultLevel"
        level -> "level, $defaultLevel"
        else -> "persona, $defaultLevel"
    }

    @Test
    fun `every Claude model that the documentation names`() {
        val expected =
            mapOf(
                "claude-fable-5-1" to "level, persona, high",
                "claude-fable-5-2" to "level, persona, high",
                "claude-mythos-5-1" to "level, persona, high",
                "claude-mythos-5-2" to "level, persona, high",
                "claude-opus-5" to "level, persona, high",
                "claude-sonnet-5-5" to "level, persona, high",
                "claude-opus-5-5" to "level, persona, medium",
                "claude-opus-5-6" to "level, persona, medium",
                "claude-haiku-5-5" to "level, persona, medium",
                "claude-sonnet-5-6" to "level, medium",
                "claude-fable-5" to "persona, high",
                "claude-mythos-5" to "persona, high",
                "claude-opus-4-8" to "persona, high"
            )
        expected.forEach { (id, support) ->
            assertWithMessage(id).that(claude(id).short()).isEqualTo(support)
            assertWithMessage("$id with a date").that(claude("$id-20260921").short()).isEqualTo(support)
        }
    }

    @Test
    fun `every Claude and GPT-6 model of the catalog is decided`() {
        val none =
            setOf("claude-sonnet-5", "claude-opus-4-7", "claude-opus-4-6", "claude-sonnet-4-6", "claude-haiku-4-5")
        val ids =
            CatalogParser.models(File("src/main/assets/catalog/models.json").readText()).models.map { it.modelId }
                .filter { it.startsWith("claude-") || it.startsWith("gpt-6") }.distinct()
        assertThat(ids).isNotEmpty()
        ids.forEach { id ->
            val support = if (id.startsWith("gpt")) gpt(id) else claude(id)
            assertWithMessage("$id: decide in MidChat what can be said").that(support == null).isEqualTo(id in none)
        }
    }

    @Test
    fun `GPT-6 with Responses, no other GPT`() {
        assertThat(gpt("gpt-6-sol").short()).isEqualTo("level, persona, medium")
        assertThat(gpt("gpt-6.3-astra").short()).isEqualTo("level, persona, medium")
        listOf("gpt-5.5", "gpt-60-sol", "gpt-7-sol", "o3").forEach { assertWithMessage(it).that(gpt(it)).isNull() }
    }

    @Test
    fun `as long as the provider keeps its cache`() {
        assertThat(claude("claude-opus-5-5")?.lifetimeMs).isEqualTo(3_600_000)
        assertThat(claude("claude-opus-5-5", PromptCacheSpec(CacheLifetime.FIVE_MINUTES))?.lifetimeMs)
            .isEqualTo(300_000)
        assertThat(gpt("gpt-6-sol")?.lifetimeMs).isEqualTo(1_800_000)
        assertThat(claude("claude-opus-5-5", cache = null)).isNull()
    }

    @Test
    fun `not on other servers or in other formats`() {
        val opus = testModel(modelId = "claude-opus-5-5")
        val sol = testModel(modelId = "gpt-6.2-sol")
        val relay = anthropic.copy(baseUrl = "https://relay.example.com")
        assertThat(MidChat.support(relay, opus, hour)).isNull()
        assertThat(MidChat.support(relay.copy(presetId = "anthropic"), opus, hour)).isNotNull()
        assertThat(MidChat.support(openAi.copy(baseUrl = "https://relay.example.com/v1"), sol, null)).isNull()
        assertThat(MidChat.support(openAi.copy(apiFormat = ApiFormat.OPENAI_CHAT), sol, null)).isNull()
        assertThat(MidChat.support(openAi.copy(apiFormat = ApiFormat.GEMINI_INTERACTIONS), sol, null)).isNull()
    }

    @Test
    fun `not next to extra fields that decide the same`() {
        val opus = testModel(modelId = "claude-opus-5-5")
        fun with(field: String) =
            MidChat.support(anthropic.copy(extraBody = JsonObject(mapOf(field to JsonPrimitive(1)))), opus, hour)
        listOf("thinking", "output_config", "reasoning", "truncation", "system", "messages", "input")
            .forEach { assertWithMessage(it).that(with(it)).isNull() }
        assertThat(with("metadata")).isNotNull()
    }

    @Test
    fun `off, auto and typed levels cannot be said`() {
        assertThat(MidChat.LEVELS.map { it.value }).containsExactly("low", "medium", "high", "xhigh", "max")
        assertThat(MidChat.LEVELS).doesNotContain(ReasoningEffort.NONE)
    }
}
