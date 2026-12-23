package io.github.mirageyep.personalagent.domain.llm

import io.github.mirageyep.personalagent.domain.model.Provider
import java.net.URI
import java.net.URISyntaxException

/** Recognizes the vendors' own APIs, for features that are automatic only there (PLAN §9.3.9, §9.4.4). */
object ProviderHosts {
    /** Preset `anthropic` or host `api.anthropic.com`. */
    fun isAnthropicApi(provider: Provider): Boolean = matches(provider, "anthropic", "api.anthropic.com")

    /** Preset `openai` or host `api.openai.com`. */
    fun isOpenAiApi(provider: Provider): Boolean = matches(provider, "openai", "api.openai.com")

    /** The address is on `api.openai.com` (for the editor's switch to OpenAI Responses). */
    fun isOpenAiHost(url: String): Boolean = host(url) == "api.openai.com"

    /** Preset `gemini` or Google's host, which also serves the OpenAI-compatible format. */
    fun isGeminiApi(provider: Provider): Boolean = matches(provider, "gemini", GEMINI_HOST)

    /** The address is on Google's Gemini API (for the editor's switch to Gemini). */
    fun isGeminiHost(url: String): Boolean = host(url) == GEMINI_HOST

    private const val GEMINI_HOST = "generativelanguage.googleapis.com"

    private fun matches(provider: Provider, preset: String, host: String): Boolean =
        provider.presetId == preset || host(provider.baseUrl) == host

    /** The host of an address in lower case; null when it is not an address. */
    fun host(url: String): String? = try {
        URI(url.trim()).host?.lowercase()
    } catch (e: URISyntaxException) {
        null
    }
}
