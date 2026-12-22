package io.github.mirageyep.personalagent.domain.llm

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.testing.testProvider
import org.junit.Test

class ProviderHostsTest {
    private fun at(url: String, preset: String? = null) = testProvider(presetId = preset).copy(baseUrl = url)

    @Test
    fun `presets and hosts are recognized`() {
        assertThat(ProviderHosts.isAnthropicApi(at("https://example.com", "anthropic"))).isTrue()
        assertThat(ProviderHosts.isAnthropicApi(at(" https://API.anthropic.com:443/ "))).isTrue()
        assertThat(ProviderHosts.isOpenAiApi(at("https://example.com", "openai"))).isTrue()
        assertThat(ProviderHosts.isOpenAiApi(at("https://api.openai.com/v1"))).isTrue()
    }

    @Test
    fun `other hosts and malformed addresses are not`() {
        assertThat(ProviderHosts.isAnthropicApi(at("http://10.0.2.2:8787"))).isFalse()
        assertThat(ProviderHosts.isAnthropicApi(at("https://api.anthropic.com.evil.example"))).isFalse()
        assertThat(ProviderHosts.isOpenAiApi(at("https://api.openai.com/v1", "openrouter"))).isTrue()
        assertThat(ProviderHosts.isOpenAiApi(at("ht tp://api.openai.com"))).isFalse()
        assertThat(ProviderHosts.isOpenAiApi(at("https://api.anthropic.com"))).isFalse()
    }

    @Test
    fun `the editor's switch looks at the address only`() {
        assertThat(ProviderHosts.isOpenAiHost("https://api.openai.com/v1")).isTrue()
        assertThat(ProviderHosts.isOpenAiHost(" https://API.openai.com ")).isTrue()
        assertThat(ProviderHosts.isOpenAiHost("https://api.openai.com.evil.example/v1")).isFalse()
        assertThat(ProviderHosts.isOpenAiHost("http://10.0.2.2:8787/v1")).isFalse()
        assertThat(ProviderHosts.isOpenAiHost("not a url")).isFalse()
    }

    @Test
    fun `Google's API is known by its host in either format, a look-alike is not`() {
        val google = "https://generativelanguage.googleapis.com/v1beta"
        assertThat(ProviderHosts.isGeminiApi(at(google))).isTrue()
        assertThat(ProviderHosts.isGeminiApi(at("$google/openai", "gemini-openai"))).isTrue()
        assertThat(ProviderHosts.isGeminiApi(at("https://relay.example.com", "gemini"))).isTrue()
        assertThat(ProviderHosts.isGeminiApi(at("https://relay.example.com", "gemini-openai"))).isFalse()
        assertThat(ProviderHosts.isGeminiHost(" https://GenerativeLanguage.googleapis.com:443/v1beta/ ")).isTrue()
        assertThat(ProviderHosts.isGeminiHost("https://generativelanguage.googleapis.com.evil.example")).isFalse()
        assertThat(ProviderHosts.isGeminiHost("https://aiplatform.googleapis.com/v1")).isFalse()
        assertThat(ProviderHosts.isGeminiHost("http://10.0.2.2:8787/v1beta")).isFalse()
        assertThat(ProviderHosts.isGeminiHost("not a url")).isFalse()
    }
}
