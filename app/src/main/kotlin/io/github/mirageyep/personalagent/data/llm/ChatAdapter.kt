package io.github.mirageyep.personalagent.data.llm

import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.EmbeddingRequest
import io.github.mirageyep.personalagent.domain.llm.EmbeddingResult
import io.github.mirageyep.personalagent.domain.llm.ErrorDetails
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.RemoteModel
import io.github.mirageyep.personalagent.domain.llm.ResolvedProvider
import io.github.mirageyep.personalagent.domain.llm.ResolvedTarget
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonObject

/** One wire protocol (PLAN §4.2). Implementations throw [LlmError] for HTTP and in-band failures. */
interface ChatAdapter {
    val format: ApiFormat

    /** Cold stream of normalized events; cancelling the collector cancels the HTTP call. */
    fun stream(target: ResolvedTarget, request: ChatRequest): Flow<StreamEvent>

    suspend fun listModels(provider: ResolvedProvider): List<RemoteModel>

    suspend fun embed(provider: ResolvedProvider, request: EmbeddingRequest): EmbeddingResult =
        throw LlmError.InvalidRequest(ErrorDetails(providerMessage = "$format has no embedding models"))
}

/** Shared HTTP plumbing for adapters. */
internal object HttpSupport {
    /** Auth header plus the provider's extra headers (secret values come from the resolved secrets). */
    fun HttpRequestBuilder.applyProviderHeaders(resolved: ResolvedProvider) {
        val p = resolved.provider
        val key = resolved.apiKey?.trim()
        if (p.authScheme != AuthScheme.NONE && key.isNullOrEmpty()) throw LlmError.MissingApiKey()
        when (p.authScheme) {
            AuthScheme.NONE -> Unit
            AuthScheme.BEARER -> header("Authorization", "Bearer $key")
            AuthScheme.X_API_KEY -> header("x-api-key", key)
            AuthScheme.X_GOOG_API_KEY -> header("x-goog-api-key", key)
            AuthScheme.CUSTOM_HEADER -> header(p.authHeaderName?.takeIf { it.isNotBlank() } ?: "Authorization", key)
        }
        for (h in p.headers) {
            val value = if (h.secret) resolved.secretHeaders[h.name] else h.value
            if (!value.isNullOrEmpty()) header(h.name, value)
        }
    }

    /**
     * POSTs [body] and streams the response. Non-2xx responses become [LlmError] (body read for details).
     * The call stays open only while [block] runs, so collector cancellation closes the connection.
     */
    fun <T> postStreaming(
        client: HttpClient,
        url: String,
        resolved: ResolvedProvider,
        body: JsonObject,
        idleTimeoutMs: Long,
        extraHeaders: Map<String, String> = emptyMap(),
        block: suspend FlowCollector<T>.(HttpResponse) -> Unit
    ): Flow<T> = flow {
        val statement =
            client.prepareRequest {
                method = HttpMethod.Post
                url(url)
                applyProviderHeaders(resolved)
                extraHeaders.forEach { (k, v) -> header(k, v) }
                header("Accept", "text/event-stream")
                contentType(ContentType.Application.Json)
                setBody(body.toString())
                timeout {
                    requestTimeoutMillis = null
                    socketTimeoutMillis = idleTimeoutMs
                }
            }
        statement.execute { response ->
            if (!response.status.isSuccess()) throw httpError(response)
            block(response)
        }
    }

    suspend fun getJson(
        client: HttpClient,
        url: String,
        resolved: ResolvedProvider,
        extraHeaders: Map<String, String> = emptyMap()
    ): String {
        val statement =
            client.prepareRequest {
                method = HttpMethod.Get
                url(url)
                applyProviderHeaders(resolved)
                extraHeaders.forEach { (k, v) -> header(k, v) }
                header("Accept", "application/json")
                timeout {
                    requestTimeoutMillis = LlmTimeouts.SHORT_REQUEST_MS
                    socketTimeoutMillis = LlmTimeouts.SHORT_REQUEST_MS
                }
            }
        return statement.execute { response ->
            if (!response.status.isSuccess()) throw httpError(response)
            response.bodyAsText()
        }
    }

    /** One answer that comes as a whole. */
    suspend fun postJson(client: HttpClient, url: String, resolved: ResolvedProvider, body: JsonObject): String {
        val statement =
            client.prepareRequest {
                method = HttpMethod.Post
                url(url)
                applyProviderHeaders(resolved)
                header("Accept", "application/json")
                contentType(ContentType.Application.Json)
                setBody(body.toString())
                timeout {
                    requestTimeoutMillis = LlmTimeouts.EMBEDDING_MS
                    socketTimeoutMillis = LlmTimeouts.EMBEDDING_MS
                }
            }
        return statement.execute { response ->
            if (!response.status.isSuccess()) throw httpError(response)
            response.bodyAsText()
        }
    }

    private suspend fun httpError(response: HttpResponse): LlmError {
        val text = runCatching { response.bodyAsText().take(16 * 1024) }.getOrNull()
        return ErrorMapper.fromHttp(
            status = response.status.value,
            body = text,
            retryAfter = response.headers["retry-after"],
            retryAfterMs = response.headers["retry-after-ms"]
        )
    }

    suspend fun HttpResponse.channel() = bodyAsChannel()
}
