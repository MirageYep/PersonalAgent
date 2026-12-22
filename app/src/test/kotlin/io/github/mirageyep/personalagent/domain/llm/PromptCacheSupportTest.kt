package io.github.mirageyep.personalagent.domain.llm

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.PromptCacheMode
import io.github.mirageyep.personalagent.domain.model.ProviderOptions
import io.github.mirageyep.personalagent.testing.testProvider
import org.junit.Test

class PromptCacheSupportTest {
    private val anthropic = testProvider()
    private val compatible = testProvider(presetId = null).copy(baseUrl = "http://10.0.2.2:8787")
    private val openAi = testProvider().copy(apiFormat = ApiFormat.OPENAI_CHAT, baseUrl = "https://api.openai.com/v1")

    private fun settings(mode: PromptCacheMode) = AppSettings(promptCache = mode)

    @Test
    fun `on by default for Anthropic's API, with the setting's lifetime`() {
        assertThat(PromptCacheSupport.spec(anthropic, AppSettings())).isEqualTo(PromptCacheSpec(CacheLifetime.ONE_HOUR))
        assertThat(PromptCacheSupport.spec(anthropic, settings(PromptCacheMode.FIVE_MINUTES)))
            .isEqualTo(PromptCacheSpec(CacheLifetime.FIVE_MINUTES))
        assertThat(PromptCacheSupport.spec(anthropic, settings(PromptCacheMode.OFF))).isNull()
    }

    @Test
    fun `the provider option decides, and Automatic is off for other hosts`() {
        assertThat(PromptCacheSupport.spec(compatible, AppSettings())).isNull()
        val on = compatible.copy(options = ProviderOptions(promptCaching = true))
        assertThat(PromptCacheSupport.spec(on, AppSettings())).isEqualTo(PromptCacheSpec(CacheLifetime.ONE_HOUR))
        assertThat(PromptCacheSupport.spec(on, settings(PromptCacheMode.OFF))).isNull()
        val off = anthropic.copy(options = ProviderOptions(promptCaching = false))
        assertThat(PromptCacheSupport.spec(off, AppSettings())).isNull()
        val preset = compatible.copy(presetId = "anthropic")
        assertThat(PromptCacheSupport.spec(preset, AppSettings())).isNotNull()
    }

    @Test
    fun `other formats never get marks`() {
        val forced = openAi.copy(options = ProviderOptions(promptCaching = true))
        assertThat(PromptCacheSupport.spec(forced, AppSettings())).isNull()
        assertThat(PromptCacheSupport.spec(forced.copy(apiFormat = ApiFormat.OPENAI_RESPONSES), AppSettings())).isNull()
    }

    @Test
    fun `price rule by format and host`() {
        assertThat(PromptCacheSupport.priceRule(anthropic)).isEqualTo(CachePriceRule.ANTHROPIC)
        assertThat(PromptCacheSupport.priceRule(compatible)).isEqualTo(CachePriceRule.ANTHROPIC)
        assertThat(PromptCacheSupport.priceRule(openAi)).isEqualTo(CachePriceRule.OPENAI)
        assertThat(PromptCacheSupport.priceRule(openAi.copy(apiFormat = ApiFormat.OPENAI_RESPONSES)))
            .isEqualTo(CachePriceRule.OPENAI)
        val preset = openAi.copy(presetId = "openai", baseUrl = "https://relay.example.com/v1")
        assertThat(PromptCacheSupport.priceRule(preset)).isEqualTo(CachePriceRule.OPENAI)
        val router = openAi.copy(baseUrl = "https://openrouter.ai/api/v1")
        assertThat(PromptCacheSupport.priceRule(router)).isEqualTo(CachePriceRule.INPUT_PRICE)
        val local = openAi.copy(apiFormat = ApiFormat.OPENAI_RESPONSES, baseUrl = "http://10.0.2.2:8787/v1")
        assertThat(PromptCacheSupport.priceRule(local)).isEqualTo(CachePriceRule.INPUT_PRICE)
        // Google's API in both formats; its preset on another host too, any other Gemini server not.
        val google = openAi.copy(baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai")
        val gemini = google.copy(apiFormat = ApiFormat.GEMINI_INTERACTIONS)
        assertThat(PromptCacheSupport.priceRule(google)).isEqualTo(CachePriceRule.GEMINI)
        assertThat(PromptCacheSupport.priceRule(gemini)).isEqualTo(CachePriceRule.GEMINI)
        val fake = gemini.copy(baseUrl = "http://10.0.2.2:8787/v1beta")
        assertThat(PromptCacheSupport.priceRule(fake)).isEqualTo(CachePriceRule.INPUT_PRICE)
        assertThat(PromptCacheSupport.priceRule(fake.copy(presetId = "gemini"))).isEqualTo(CachePriceRule.GEMINI)
        assertThat(PromptCacheSupport.spec(gemini, AppSettings())).isNull()
    }
}
