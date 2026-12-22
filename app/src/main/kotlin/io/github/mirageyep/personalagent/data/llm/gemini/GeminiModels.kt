package io.github.mirageyep.personalagent.data.llm.gemini

import io.github.mirageyep.personalagent.data.llm.HttpSupport
import io.github.mirageyep.personalagent.data.llm.arr
import io.github.mirageyep.personalagent.data.llm.int
import io.github.mirageyep.personalagent.data.llm.obj
import io.github.mirageyep.personalagent.data.llm.parseJsonOrNull
import io.github.mirageyep.personalagent.data.llm.str
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.RemoteModel
import io.github.mirageyep.personalagent.domain.llm.ResolvedProvider
import io.github.mirageyep.personalagent.domain.llm.UrlPolicy
import io.ktor.client.HttpClient
import io.ktor.http.encodeURLParameter
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private const val PAGE_SIZE = 1_000
private const val MAX_PAGES = 5

/**
 * Google's model list, `GET {base}/models` in pages (PLAN §9.4.21). It also names embedding, image and speech models,
 * so only those that generate content are kept. Capabilities and prices come from the catalog.
 */
internal suspend fun listGeminiModels(client: HttpClient, provider: ResolvedProvider): List<RemoteModel> {
    val url = UrlPolicy.join(provider.provider.baseUrl, "models") + "?pageSize=$PAGE_SIZE"
    val items = ArrayList<JsonObject>()
    var token: String? = null
    for (page in 1..MAX_PAGES) {
        val pageUrl = token?.let { "$url&pageToken=${it.encodeURLParameter()}" } ?: url
        val root =
            parseJsonOrNull(HttpSupport.getJson(client, pageUrl, provider)).obj()
                ?: throw LlmError.Parse("Model list is not JSON")
        // Google leaves an empty list out.
        items += root.arr("models").orEmpty().mapNotNull { it.obj() }
        token = root.str("nextPageToken")?.takeIf { it.isNotEmpty() } ?: break
    }
    // VERIFY the method's name for Interactions with a live key: if it changes, every model is listed.
    val chat = items.filter { model ->
        model.arr("supportedGenerationMethods").orEmpty().any { (it as? JsonPrimitive)?.content == "generateContent" }
    }
    return chat.ifEmpty { items }.mapNotNull { model ->
        val id = model.str("name")?.removePrefix("models/")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        RemoteModel(
            id = id,
            displayName = model.str("displayName"),
            contextWindow = model.int("inputTokenLimit"),
            // Gemini 4 may name its limit for "long decode", which a streamed reply cannot use.
            maxOutput = model.int("outputTokenLimit")?.coerceAtMost(GeminiInteractionsAdapter.MAX_OUTPUT_TOKENS),
            capabilities = null,
            pricing = null
        )
    }
}
