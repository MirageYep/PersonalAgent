package io.github.mirageyep.personalagent.data.catalog

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.LongPromptPrice
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.provider.CapabilityResolver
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
    fun `Claude Opus 5_6 and Sonnet 5_6 are known as soon as somebody adds them by their id`() {
        val prices =
            mapOf(
                "claude-opus-5-6" to ModelPricing(4.0, 20.0, 0.2, 5.0),
                "claude-sonnet-5-6" to ModelPricing(2.0, 10.0, 0.1, 2.5)
            )
        val anthropic = presets.presets.single { it.id == "anthropic" }
        val known = prices.mapValues { (id, _) -> CapabilityResolver.known(id, anthropic, models.models) }
        assertThat(known.mapValues { it.value.pricing }).isEqualTo(prices)
        assertThat(known.values.map { it.displayName }).containsExactly("Claude Opus 5.6", "Claude Sonnet 5.6")
        for ((id, info) in known) {
            val caps = info.capabilities
            assertWithMessage(id).that(info.contextWindow to info.maxOutputTokens).isEqualTo(1_000_000 to 128_000)
            assertWithMessage(id).that(caps.reasoningEfforts.joinToString(" ") { it.value })
                .isEqualTo("low medium high xhigh max")
            assertWithMessage(id).that(listOf(caps.vision, caps.pdf, caps.tools, caps.reasoning)).doesNotContain(false)
            // Their API refuses a request that turns thinking off or sets a temperature.
            assertWithMessage(id).that(caps.canDisableReasoning || caps.temperature).isFalse()
        }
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
    fun `Haiku 5_5 and every GPT-6 model have a price for long prompts, and no other`() {
        val known =
            presets.presets.flatMap { p -> p.suggestedModels.map { Triple(p.id, it.modelId, it.pricing) } } +
                models.models.map { Triple(it.presetId, it.modelId, it.pricing) }
        val haiku = LongPromptPrice(100_000, 5.0, 5.0)
        val gpt6 = LongPromptPrice(272_000, 2.0, 1.5)
        known.forEach { (provider, id, pricing) ->
            val want =
                when {
                    id == "claude-haiku-5-5" -> haiku
                    provider == "openai" -> gpt6
                    else -> null
                }
            assertWithMessage("$provider $id").that(pricing?.longPrompt).isEqualTo(want)
        }
        assertThat(models.models.filter { it.pricing?.longPrompt != null }).hasSize(9)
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

    @Test
    fun `the Gemini preset uses Google's own API, and only the old one is hidden`() {
        assertThat(presets.presets.filter { it.hidden }.map { it.id }).containsExactly("gemini-openai")
        val offered = presets.presets.filterNot { it.hidden }.map { it.name }
        assertThat(offered.filter { "Gemini" in it }).containsExactly("Google Gemini")
        val gemini = presets.presets.single { it.id == "gemini" }
        assertThat(gemini.apiFormat).isEqualTo(ApiFormat.GEMINI_INTERACTIONS)
        assertThat(gemini.auth.scheme).isEqualTo(AuthScheme.X_GOOG_API_KEY)
        assertThat(gemini.baseUrl).isEqualTo("https://generativelanguage.googleapis.com/v1beta")
        assertThat(gemini.defaultModelId to gemini.utilityModelId)
            .isEqualTo("gemini-helium" to "gemini-3.5-flash-lite")
        assertThat(gemini.suggestedModels.map { it.modelId })
            .containsExactly("gemini-helium", "gemini-4-neon", "gemini-4-carbon", "gemini-3.5-flash-lite").inOrder()
        // Providers made from the old preset keep their address and helper model.
        val old = presets.presets.single { it.id == "gemini-openai" }
        assertThat(old.baseUrl).isEqualTo("https://generativelanguage.googleapis.com/v1beta/openai")
        assertThat(old.utilityModelId).isEqualTo("gemini-3.5-flash-lite")
    }

    @Test
    fun `every Gemini model has its levels, limits and prices`() {
        val levels =
            mapOf(
                "gemini-helium" to "minimal low medium high xhigh",
                "gemini-4-neon" to "low medium high xhigh",
                "gemini-4-carbon" to "low medium high",
                "gemini-3.5-flash-lite" to "minimal low medium high",
                "gemini-4-hydrogen" to "low medium high xhigh",
                "gemini-3.8-flash" to "low medium high"
            )
        // Input, output, cache read, cache write.
        val prices =
            mapOf(
                "gemini-helium" to listOf(1.5, 7.5, 0.075, 1.875),
                "gemini-4-neon" to listOf(3.0, 15.0, 0.15, 3.75),
                "gemini-4-carbon" to listOf(4.0, 20.0, 0.2, 5.0),
                "gemini-3.5-flash-lite" to listOf(0.3, 2.5, 0.03, 0.3),
                "gemini-4-hydrogen" to listOf(1.5, 7.5, 0.075, 1.875),
                "gemini-3.8-flash" to listOf(1.5, 7.5, 0.15, 1.5)
            )
        val known = models.models.filter { "gemini" in it.modelId }
        assertThat(known.map { it.modelId }).containsExactlyElementsIn(levels.keys)
        assertThat(known.map { it.presetId }.distinct()).containsExactly("gemini")
        for (m in known) {
            val caps = m.capabilities
            val p = m.pricing!!
            assertWithMessage(m.modelId).that(m.contextWindow to m.maxOutputTokens).isEqualTo(1_048_576 to 65_536)
            assertWithMessage(m.modelId).that(caps.reasoningEfforts.joinToString(" ") { it.value })
                .isEqualTo(levels.getValue(m.modelId))
            assertWithMessage(m.modelId).that(listOf(caps.vision, caps.tools, caps.reasoning)).doesNotContain(false)
            assertWithMessage(m.modelId).that(caps.canDisableReasoning || caps.temperature).isFalse()
            assertWithMessage(m.modelId)
                .that(listOf(p.inputPerMTok, p.outputPerMTok, p.cacheReadPerMTok, p.cacheWritePerMTok))
                .isEqualTo(prices.getValue(m.modelId))
            // Only Gemini 4 charges for cache writes.
            val writeFactor = if ("gemini-3" in m.modelId) 1.0 else 1.25
            assertWithMessage(m.modelId).that(p.cacheWritePerMTok).isWithin(1e-9).of(writeFactor * p.inputPerMTok!!)
        }
        for (s in presets.presets.single { it.id == "gemini" }.suggestedModels) {
            val m = known.single { it.modelId == s.modelId }
            assertThat(listOf(s.displayName, s.contextWindow, s.maxOutputTokens, s.capabilities, s.pricing))
                .isEqualTo(listOf(m.displayName, m.contextWindow, m.maxOutputTokens, m.capabilities, m.pricing))
        }
    }
}
