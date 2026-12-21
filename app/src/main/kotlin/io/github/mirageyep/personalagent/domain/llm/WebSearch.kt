package io.github.mirageyep.personalagent.domain.llm

import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.Provider
import java.time.ZoneId
import kotlinx.serialization.Serializable

/** What a request offers of the server-side web search: at most [maxUses] searches; the user's time zone. */
data class WebSearchSpec(val maxUses: Int, val timezone: String?)

@Serializable
data class WebSource(val url: String, val title: String, val pageAge: String? = null)

/** Stored as a result part's `tool_result_json`. */
@Serializable
data class WebSearchResult(val sources: List<WebSource> = emptyList(), val errorCode: String? = null)

/** A web search citation on a text block. Stored as a list in `citations_json`. */
@Serializable
data class Citation(val url: String, val title: String, val citedText: String = "")

/**
 * The provider's server-side web search, offered when the setting is on, the model can use tools and the provider
 * allows it: Claude's `web_search_20250305` (basic search) on Anthropic Messages (PLAN §9.3.9), and OpenAI's
 * `web_search` on OpenAI Responses (PLAN §9.4.20). Automatic means on for the vendor's own API only.
 */
object WebSearchSupport {
    const val TYPE = "web_search_20250305"
    const val TOOL_NAME = "web_search"

    /** Anthropic's and OpenAI's price; update it if a price changes. */
    const val USD_PER_SEARCH = 0.01

    /** OpenAI limits a request with web search to this many tokens of context, whatever the model's window. */
    const val OPENAI_CONTEXT_TOKENS = 128_000

    fun spec(provider: Provider, model: ModelConfig, settings: AppSettings, zone: ZoneId): WebSearchSpec? =
        if (offered(provider, model, settings)) WebSearchSpec(settings.webSearchMaxUses, zone.id) else null

    fun offered(provider: Provider, model: ModelConfig, settings: AppSettings): Boolean {
        if (!settings.webSearch || !model.capabilities.tools) return false
        // Automatic means on for the vendor's own API only; other endpoints of the format may not have the tool.
        return when (provider.apiFormat) {
            ApiFormat.ANTHROPIC_MESSAGES -> provider.options.webSearch ?: ProviderHosts.isAnthropicApi(provider)
            ApiFormat.OPENAI_RESPONSES -> provider.options.webSearch ?: ProviderHosts.isOpenAiApi(provider)
            else -> false
        }
    }

    fun pricePerSearch(provider: Provider): Double? = USD_PER_SEARCH.takeIf {
        provider.apiFormat == ApiFormat.ANTHROPIC_MESSAGES || provider.apiFormat == ApiFormat.OPENAI_RESPONSES
    }

    /** The window to plan with: at most [OPENAI_CONTEXT_TOKENS] while OpenAI's search is offered. */
    fun contextWindow(provider: Provider, model: ModelConfig, spec: WebSearchSpec?): Int? =
        if (spec != null && provider.apiFormat == ApiFormat.OPENAI_RESPONSES) {
            minOf(model.contextWindow ?: OPENAI_CONTEXT_TOKENS, OPENAI_CONTEXT_TOKENS)
        } else {
            model.contextWindow
        }
}

/** The readable text a server tool's parts carry, sent to every other model (PLAN §9.3.9). */
object ServerToolText {
    fun call(query: String) = "[Searched the web for \"$query\"]"

    /** An opened page (OpenAI's `open_page` and `find_in_page` actions). */
    fun page(url: String) = "[Opened the web page $url]"

    fun result(result: WebSearchResult): String = when {
        result.errorCode != null -> "[Web search failed: ${result.errorCode}]"

        result.sources.isEmpty() -> "[Web search found nothing]"

        else -> result.sources.withIndex().joinToString("\n", "[Web search results:\n", "]") { (i, s) ->
            if (s.title.isBlank()) "${i + 1}. ${s.url}" else "${i + 1}. ${s.title} — ${s.url}"
        }
    }
}
