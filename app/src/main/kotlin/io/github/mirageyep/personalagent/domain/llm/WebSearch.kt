package io.github.mirageyep.personalagent.domain.llm

import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.Provider
import java.net.URI
import java.net.URISyntaxException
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
 * Claude's server-side web search (PLAN §9.3.9): `web_search_20250305` (basic search) on Anthropic's API, offered when
 * the setting is on, the model can use tools and the provider allows it.
 */
object WebSearchSupport {
    const val TYPE = "web_search_20250305"
    const val TOOL_NAME = "web_search"

    /** Anthropic's price; update it if the price changes. */
    const val USD_PER_SEARCH = 0.01

    fun spec(provider: Provider, model: ModelConfig, settings: AppSettings, zone: ZoneId): WebSearchSpec? =
        if (offered(provider, model, settings)) WebSearchSpec(settings.webSearchMaxUses, zone.id) else null

    fun offered(provider: Provider, model: ModelConfig, settings: AppSettings): Boolean = settings.webSearch &&
        model.capabilities.tools && provider.apiFormat == ApiFormat.ANTHROPIC_MESSAGES &&
        (provider.options.webSearch ?: isAnthropicApi(provider))

    /** Automatic means on for Anthropic's own API only; other Anthropic-format endpoints may not have the tool. */
    fun isAnthropicApi(provider: Provider): Boolean = provider.presetId == "anthropic" || try {
        URI(provider.baseUrl.trim()).host?.lowercase() == "api.anthropic.com"
    } catch (e: URISyntaxException) {
        false
    }

    fun pricePerSearch(provider: Provider): Double? =
        USD_PER_SEARCH.takeIf { provider.apiFormat == ApiFormat.ANTHROPIC_MESSAGES }
}

/** The readable text a server tool's parts carry, sent to every other model (PLAN §9.3.9). */
object ServerToolText {
    fun call(query: String) = "[Searched the web for \"$query\"]"

    fun result(result: WebSearchResult): String = when {
        result.errorCode != null -> "[Web search failed: ${result.errorCode}]"

        result.sources.isEmpty() -> "[Web search found nothing]"

        else -> result.sources.withIndex().joinToString("\n", "[Web search results:\n", "]") { (i, s) ->
            "${i + 1}. ${s.title} — ${s.url}"
        }
    }
}
