package io.github.mirageyep.personalagent.data.catalog

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import java.io.File
import org.junit.Test

/** Validates the bundled assets (PLAN §4.8): they must parse and be internally consistent. */
class CatalogTest {
    private val assets = File("src/main/assets")
    private val presetsText = assets.resolve(CatalogParser.PRESETS_ASSET).readText()
    private val presets = CatalogParser.presets(presetsText)
    private val models = CatalogParser.models(assets.resolve(CatalogParser.MODELS_ASSET).readText())

    @Test
    fun `preset ids are unique and urls are https unless local or custom`() {
        assertThat(presets.schemaVersion).isEqualTo(1)
        assertThat(presets.presets.map { it.id }).containsNoDuplicates()
        presets.presets.forEach { p ->
            when {
                p.requiresBaseUrlEdit && p.baseUrl.isEmpty() -> Unit
                p.isLocal -> assertThat(p.baseUrl).startsWith("http://")
                else -> assertWithMessage(p.id).that(p.baseUrl).startsWith("https://")
            }
            assertWithMessage(p.id).that(p.baseUrl).doesNotMatch(".*/$")
        }
    }

    @Test
    fun `default and utility models are among the suggestions`() {
        presets.presets.forEach { p ->
            val ids = p.suggestedModels.map { it.modelId }
            assertThat(ids).containsNoDuplicates()
            p.defaultModelId?.let { assertWithMessage(p.id).that(ids).contains(it) }
            p.utilityModelId?.let { assertWithMessage(p.id).that(ids).contains(it) }
        }
    }

    @Test
    fun `anthropic preset carries the verified Claude data`() {
        val anthropic = presets.presets.single { it.id == "anthropic" }
        assertThat(anthropic.apiFormat).isEqualTo(ApiFormat.ANTHROPIC_MESSAGES)
        assertThat(anthropic.auth.scheme).isEqualTo(AuthScheme.X_API_KEY)
        assertThat(anthropic.options.anthropicVersion).isEqualTo("2026-10-21")
        val byId = anthropic.suggestedModels.associateBy { it.modelId }
        assertThat(
            byId.keys
        ).containsExactly("claude-opus-5-5", "claude-sonnet-5-5", "claude-haiku-5-5", "claude-fable-5-2")
        byId.values.forEach {
            assertThat(it.contextWindow).isEqualTo(1_000_000)
            assertThat(it.maxOutputTokens).isEqualTo(128_000)
            assertWithMessage("${it.modelId} temperature").that(it.capabilities.temperature).isFalse()
            assertThat(it.capabilities.reasoningEfforts).contains(ReasoningEffort.MAX)
        }
        assertThat(byId.getValue("claude-opus-5-5").pricing!!.inputPerMTok).isEqualTo(4.0)
        assertThat(byId.getValue("claude-sonnet-5-5").pricing!!.outputPerMTok).isEqualTo(10.0)
        assertThat(byId.getValue("claude-haiku-5-5").capabilities.canDisableReasoning).isTrue()
        assertThat(byId.getValue("claude-opus-5-5").capabilities.canDisableReasoning).isFalse()
    }

    @Test
    fun `model catalog references known presets without duplicates`() {
        val presetIds = presets.presets.map { it.id }.toSet()
        assertThat(models.models.map { it.presetId + "/" + it.modelId }).containsNoDuplicates()
        models.models.forEach { assertWithMessage(it.modelId).that(it.presetId).isIn(presetIds) }
        assertThat(models.models.filter { it.presetId == "anthropic" }.map { it.modelId }).contains("claude-opus-5-5")
    }

    @Test
    fun `deepseek flash reads images and v4 pro does not`() {
        val suggested =
            presets.presets.single { it.id == "deepseek" }.suggestedModels.associate {
                it.modelId to it.capabilities.vision
            }
        val known =
            models.models.filter { it.presetId == "deepseek" }.associate { it.modelId to it.capabilities.vision }
        assertThat(suggested).containsExactly("deepseek-flash", true, "deepseek-v4-pro", false)
        assertThat(known).isEqualTo(suggested)
    }

    @Test
    fun `assets contain no key-shaped strings`() {
        assertThat(presetsText).doesNotContainMatch("sk-(ant|proj|or)-|AIza")
    }

    @Test
    fun `every Anthropic model has exact cache prices`() {
        val pricings =
            presets.presets.single { it.id == "anthropic" }.suggestedModels.map { it.modelId to it.pricing } +
                models.models.filter { it.presetId == "anthropic" }.map { it.modelId to it.pricing }
        assertThat(pricings).isNotEmpty()
        pricings.forEach { (id, pricing) ->
            val p = pricing!!
            assertWithMessage("$id write").that(p.cacheWritePerMTok).isWithin(1e-9).of(1.25 * p.inputPerMTok!!)
            assertWithMessage("$id read").that(p.cacheReadPerMTok!!).isAtMost(0.1 * p.inputPerMTok!! + 1e-9)
        }
        val haiku = models.models.single { it.modelId == "claude-haiku-5-5" }.pricing!!
        assertThat(haiku.cacheReadPerMTok to haiku.cacheWritePerMTok).isEqualTo(0.01 to 0.125)
    }

    @Test
    fun `every GPT-6 model has exact cache prices`() {
        val pricings =
            presets.presets.single { it.id == "openai" }.suggestedModels.map { it.modelId to it.pricing } +
                models.models.filter { it.presetId == "openai" }.map { it.modelId to it.pricing }
        assertThat(pricings).isNotEmpty()
        pricings.forEach { (id, pricing) ->
            val p = pricing!!
            assertWithMessage("$id write").that(p.cacheWritePerMTok).isWithin(1e-9).of(1.25 * p.inputPerMTok!!)
            assertWithMessage("$id read").that(p.cacheReadPerMTok!!).isAtMost(0.1 * p.inputPerMTok!! + 1e-9)
        }
        val sol = models.models.single { it.modelId == "gpt-6.2-sol" }.pricing!!
        assertThat(sol.cacheReadPerMTok to sol.cacheWritePerMTok).isEqualTo(0.1 to 2.5)
    }

    @Test
    fun `the OpenAI preset uses Responses, with GPT-6 limits and effort none only where it works`() {
        val openAi = presets.presets.single { it.id == "openai" }
        assertThat(openAi.apiFormat).isEqualTo(ApiFormat.OPENAI_RESPONSES)
        // Model id, context window, max output, whether effort none works.
        val gpt6 =
            openAi.suggestedModels.map {
                listOf(it.modelId, it.contextWindow, it.maxOutputTokens, it.capabilities!!.canDisableReasoning)
            } +
                models.models.filter { it.presetId == "openai" }.map {
                    listOf(it.modelId, it.contextWindow, it.maxOutputTokens, it.capabilities!!.canDisableReasoning)
                }
        val noneWorks = setOf("gpt-6-luna", "gpt-6-sol", "gpt-6.1-terra")
        gpt6.forEach { (id, window, output, canDisable) ->
            assertWithMessage("$id").that(listOf(window, output, canDisable))
                .containsExactly(1_050_000, 128_000, id in noneWorks).inOrder()
        }
        assertThat(models.models.filter { it.presetId == "openai" }.map { it.modelId })
            .containsAtLeast("gpt-6.1-terra", "gpt-6.1-sol", "gpt-6-sol", "gpt-6-astra", "gpt-6.2-astra")
    }
}
