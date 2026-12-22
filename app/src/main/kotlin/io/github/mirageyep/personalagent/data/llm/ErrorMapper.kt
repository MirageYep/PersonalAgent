package io.github.mirageyep.personalagent.data.llm

import io.github.mirageyep.personalagent.domain.llm.ErrorDetails
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.NetKind
import io.github.mirageyep.personalagent.domain.llm.Redactor
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.utils.io.ClosedByteChannelException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Duration
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject

/** Maps HTTP statuses, provider error bodies, in-band stream errors and exceptions to [LlmError] (PLAN §4.5). */
object ErrorMapper {
    private val CONTEXT_PATTERNS =
        listOf(
            "prompt is too long",
            "context_length_exceeded",
            "maximum context length",
            "context window",
            "too many tokens",
            // The wording of Google's older API; VERIFY it for Interactions with a live key (PLAN §9.4.21).
            "exceeds the maximum number of tokens"
        )

    fun fromHttp(
        status: Int,
        body: String?,
        retryAfter: String? = null,
        retryAfterMs: String? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): LlmError {
        val (code, message) = parseErrorBody(body)
        val d = ErrorDetails(status, code, message, Redactor.snippet(body))
        val retry = retryAfterMs?.trim()?.toLongOrNull() ?: parseRetryAfter(retryAfter, nowMillis)
        // Match keywords on the whole body: providers put the useful word in `type`, `code` or the message.
        val text = "${code.orEmpty()} ${message.orEmpty()} ${body.orEmpty().take(4_096)}".lowercase()
        return when {
            status == 401 -> LlmError.Unauthorized(d)

            status == 403 -> LlmError.Unauthorized(d)

            status == 404 -> LlmError.NotFound(d)

            status == 413 -> LlmError.RequestTooLarge(d)

            status == 402 -> LlmError.InsufficientQuota(d)

            status == 429 && ("insufficient_quota" in text || code == "quota_exceeded") -> LlmError.InsufficientQuota(d)

            status == 429 -> LlmError.RateLimited(d, retry)

            status == 529 || status == 503 -> LlmError.Overloaded(d, retry)

            status == 400 || status == 416 || status == 422 ->
                when {
                    CONTEXT_PATTERNS.any { it in text } -> LlmError.ContextTooLong(d)

                    // Google's older API, which its model list belongs to; VERIFY with a live key (PLAN §9.4.21).
                    "api_key_invalid" in text || "api key not valid" in text -> LlmError.Unauthorized(d)

                    // VERIFY the wording with a live key (PLAN §9.3.9); otherwise it is an invalid request.
                    "web search" in text && ("not enabled" in text || "disabled" in text) ->
                        LlmError.WebSearchUnavailable(d)

                    // VERIFY OpenAI's wording with a live key (PLAN §9.4.20).
                    "web_search" in text && ("not supported" in text || "unsupported" in text) ->
                        LlmError.WebSearchUnavailable(d)

                    else -> LlmError.InvalidRequest(d)
                }

            status >= 500 -> LlmError.ServerError(d)

            else -> LlmError.Unknown(d)
        }
    }

    /** Error reported inside a 200 stream (`event: error` or a chunk with an `error` object). */
    fun fromStreamError(error: JsonObject): LlmError {
        val type = error.str("type")
        val code = error.str("code") ?: error.num("code")?.toInt()?.toString()
        val message = error.str("message")
        val d =
            ErrorDetails(
                error.num("code")?.toInt()?.takeIf {
                    it in 400..599
                },
                type ?: code,
                message,
                Redactor.snippet(error.toString())
            )
        val text = "${type.orEmpty()} ${code.orEmpty()} ${message.orEmpty()}".lowercase()
        val tooLong = CONTEXT_PATTERNS.any { it in text }
        val google = googleError(code, d)
        return when {
            google != null -> if (google is LlmError.InvalidRequest && tooLong) LlmError.ContextTooLong(d) else google

            "overloaded" in text -> LlmError.Overloaded(d, null)

            "rate_limit" in text -> LlmError.RateLimited(d, null)

            "insufficient_quota" in text || "billing" in text -> LlmError.InsufficientQuota(d)

            "authentication" in text || "permission" in text -> LlmError.Unauthorized(d)

            tooLong -> LlmError.ContextTooLong(d)

            "invalid_request" in text -> LlmError.InvalidRequest(d)

            // OpenAI Responses `response.error.code`: invalid_prompt, image_* and the *_policy* family.
            code?.startsWith("invalid_") == true || code?.startsWith("image_") == true -> LlmError.InvalidRequest(d)

            "content_filter" in text || "safety" in text || "policy" in text -> LlmError.ContentFiltered(d)

            "api_error" in text || "server" in text || d.httpStatus?.let {
                it >= 500
            } == true -> LlmError.ServerError(d)

            else -> LlmError.Unknown(d)
        }
    }

    /** Google's Interactions codes (PLAN §9.4.21). `invalid_request` is left to the rules that read the message. */
    private fun googleError(code: String?, d: ErrorDetails): LlmError? = when (code) {
        "rate_limit_exceeded", "too_many_requests" -> LlmError.RateLimited(d, null)

        "quota_exceeded", "payment_required" -> LlmError.InsufficientQuota(d)

        "service_unavailable" -> LlmError.Overloaded(d, null)

        "api_error", "deadline_exceeded", "gateway_timeout", "aborted", "malformed_function_call",
        "malformed_tool_call", "unexpected_tool_call", "too_many_tool_calls" -> LlmError.ServerError(d)

        "authentication", "permission_denied" -> LlmError.Unauthorized(d)

        "not_found", "model_not_found" -> LlmError.NotFound(d)

        "failed_precondition", "parameter_unknown", "out_of_range", "missing_thought_signature" ->
            LlmError.InvalidRequest(d)

        "safety", "recitation", "language", "prohibited_content", "spii", "blocklist", "content_blocked" ->
            LlmError.ContentFiltered(d)

        else -> null
    }

    /** Maps a thrown exception; [lanHost] marks private-network targets (timeouts there are not retried). */
    fun fromThrowable(t: Throwable, lanHost: Boolean): LlmError {
        if (t is CancellationException) throw t
        if (t !is LlmError && isTimeout(t)) return LlmError.Timeout(lanHost, t)
        return when (t) {
            is LlmError -> t

            is UnknownHostException -> LlmError.Network(NetKind.DNS, t)

            is ConnectException, is NoRouteToHostException -> LlmError.Network(NetKind.REFUSED, t)

            is SSLException -> LlmError.Tls(t)

            // Ktor throws the second one, whatever the socket reported, when an answer breaks off while it is read.
            is SocketException, is ClosedByteChannelException -> LlmError.Network(NetKind.RESET, t)

            is IOException -> LlmError.Network(NetKind.OTHER, t)

            is SerializationException, is IllegalArgumentException -> LlmError.Parse(
                t.message ?: "Malformed response",
                t
            )

            else -> LlmError.Unknown(ErrorDetails(providerMessage = t.javaClass.simpleName), t)
        }
    }

    /**
     * Ktor wraps engine timeouts in its own exception types (not `java.net.SocketTimeoutException`), so the whole
     * cause chain is checked by type and, as a fallback, by class name.
     */
    private fun isTimeout(t: Throwable): Boolean = generateSequence(t) { it.cause }.take(8).any {
        it is ConnectTimeoutException ||
            it is HttpRequestTimeoutException ||
            it is SocketTimeoutException ||
            it.javaClass.name.endsWith("SocketTimeoutException")
    }

    /** `Retry-After` as delta-seconds or an HTTP-date. */
    fun parseRetryAfter(value: String?, nowMillis: Long): Long? {
        val v = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        v.toDoubleOrNull()?.let { return (it * 1000).toLong().coerceAtLeast(0) }
        return try {
            val at = ZonedDateTime.parse(v, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
            Duration.ofMillis(at - nowMillis).toMillis().coerceAtLeast(0)
        } catch (e: DateTimeParseException) {
            null
        }
    }

    /** Extracts (code/type, message) from Anthropic, OpenAI, OpenRouter and Gemini-style error bodies. */
    internal fun parseErrorBody(body: String?): Pair<String?, String?> {
        if (body.isNullOrBlank()) return null to null
        val root = parseJsonOrNull(body) ?: return null to body.take(300)
        val obj = root.obj() ?: root.arr()?.firstOrNull()?.obj() ?: return null to null
        val err = obj.obj("error")
        if (err != null) {
            val code = err.str("type") ?: err.str("code") ?: err.str("status") ?: err.num("code")?.toInt()?.toString()
            return code to (err.str("message") ?: obj.str("message"))
        }
        return (obj.str("type") ?: obj.str("code")) to (obj.str("message") ?: obj.str("error") ?: obj.str("detail"))
    }
}
