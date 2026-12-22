package io.github.mirageyep.personalagent.domain.llm

enum class NetKind { DNS, REFUSED, RESET, INTERRUPTED, LAN_BLOCKED, OTHER }

/** What the provider said, kept for the error card's "Details". [rawBodySnippet] is redacted and at most 2 KB. */
data class ErrorDetails(
    val httpStatus: Int? = null,
    val providerCode: String? = null,
    val providerMessage: String? = null,
    val rawBodySnippet: String? = null
)

/**
 * Normalized provider failure (PLAN §4.5). [code] is stable and stored in `messages.error_code`; the UI maps it
 * to localized text. Retry eligibility is decided by [RetryPolicy].
 */
sealed class LlmError(val details: ErrorDetails, cause: Throwable? = null) :
    Exception(details.providerMessage ?: details.providerCode, cause) {
    abstract val code: String

    val httpStatus: Int? get() = details.httpStatus

    /**
     * The request may pass with a lower output limit (DEC-023). Some providers hold back credit (OpenRouter, relays) or
     * tokens per minute (OpenAI) for all a reply may write, and a server may allow less than the model's page says.
     */
    val mayAcceptLessOutput: Boolean
        get() = this is InsufficientQuota ||
            listOfNotNull(details.providerMessage, details.rawBodySnippet).any(OUTPUT_LIMIT::containsMatchIn)

    /** 401, or 403 permission error. */
    class Unauthorized(d: ErrorDetails) : LlmError(d) {
        override val code = "unauthorized"
    }

    /** No API key stored for a provider whose auth scheme needs one. */
    class MissingApiKey : LlmError(ErrorDetails(providerMessage = "No API key")) {
        override val code = "missing_key"
    }

    /** No usable model is configured for the conversation. */
    class NoModel : LlmError(ErrorDetails(providerMessage = "No model")) {
        override val code = "no_model"
    }

    /** 404: wrong model id or path (OpenAI-compatible base URLs usually end in /v1). */
    class NotFound(d: ErrorDetails) : LlmError(d) {
        override val code = "not_found"
    }

    class InvalidRequest(d: ErrorDetails) : LlmError(d) {
        override val code = "invalid_request"

        /**
         * A rejected thinking signature, or replayed thinking that failed Anthropic's prefix check because the history
         * before it changed ("bound to a different conversation").
         */
        val isThinkingSignatureProblem: Boolean
            get() =
                details.providerMessage.orEmpty().let {
                    (it.contains("signature", ignoreCase = true) && it.contains("thinking", ignoreCase = true)) ||
                        it.contains("bound to a different conversation", ignoreCase = true) ||
                        // OpenAI Responses: a reasoning item without its follower or an item without its reasoning
                        // (PLAN §9.4.20; community-reported wording, VERIFY).
                        (it.contains("reasoning", ignoreCase = true) && it.contains("required", ignoreCase = true)) ||
                        it.contains("encrypted content", ignoreCase = true) ||
                        it.contains("encrypted_content", ignoreCase = true)
                }

        /** OpenAI refused reasoning summaries, which need a verified organization (PLAN §9.4.20; VERIFY wording). */
        val isReasoningSummaryProblem: Boolean
            get() = details.providerMessage.orEmpty().contains("reasoning summar", ignoreCase = true)

        /** The endpoint refused prompt cache marks (PLAN §9.4.7); its message names `cache_control`. */
        val isPromptCacheProblem: Boolean
            get() = details.providerMessage.orEmpty().contains("cache_control", ignoreCase = true)
    }

    /** The provider's server-side web search is turned off for this account (an admin setting at Anthropic). */
    class WebSearchUnavailable(d: ErrorDetails) : LlmError(d) {
        override val code = "web_search_unavailable"
    }

    class ContextTooLong(d: ErrorDetails) : LlmError(d) {
        override val code = "context_too_long"
    }

    class RequestTooLarge(d: ErrorDetails) : LlmError(d) {
        override val code = "request_too_large"
    }

    class RateLimited(d: ErrorDetails, val retryAfterMs: Long?) : LlmError(d) {
        override val code = "rate_limited"
    }

    class InsufficientQuota(d: ErrorDetails) : LlmError(d) {
        override val code = "insufficient_quota"
    }

    class Overloaded(d: ErrorDetails, val retryAfterMs: Long?) : LlmError(d) {
        override val code = "overloaded"
    }

    class ServerError(d: ErrorDetails) : LlmError(d) {
        override val code = "server_error"
    }

    class Network(val kind: NetKind, cause: Throwable? = null) :
        LlmError(ErrorDetails(providerMessage = cause?.message), cause) {
        override val code =
            when (kind) {
                NetKind.LAN_BLOCKED -> "lan_blocked"
                NetKind.RESET, NetKind.INTERRUPTED -> "connection_lost"
                else -> "network"
            }
    }

    class Timeout(val lanHost: Boolean, cause: Throwable? = null) :
        LlmError(ErrorDetails(providerMessage = cause?.message ?: "Timed out"), cause) {
        override val code = "timeout"
    }

    class Tls(cause: Throwable?) : LlmError(ErrorDetails(providerMessage = cause?.message), cause) {
        override val code = "tls"
    }

    /** The base URL failed [UrlPolicy] (invalid, or plain http:// to a public host without the opt-in). */
    class BlockedUrl(val reason: UrlProblem) : LlmError(ErrorDetails(providerMessage = reason.name)) {
        override val code = "blocked_url"
    }

    class ContentFiltered(d: ErrorDetails) : LlmError(d) {
        override val code = "content_filtered"
    }

    class Parse(message: String, cause: Throwable? = null) : LlmError(ErrorDetails(providerMessage = message), cause) {
        override val code = "parse"
    }

    class Unknown(d: ErrorDetails, cause: Throwable? = null) : LlmError(d, cause) {
        override val code = "unknown"
    }

    override fun toString() =
        "LlmError.$code(${details.httpStatus ?: ""} ${details.providerCode ?: ""}: ${details.providerMessage ?: ""})"
}

/** Retry rules (PLAN §4.6): up to 3 attempts, only before any content was emitted. */
object RetryPolicy {
    const val MAX_ATTEMPTS = 3
    const val MAX_RETRY_AFTER_MS = 20_000L
    private val BACKOFF_MS = longArrayOf(1_000L, 3_000L)

    /** Delay before the next attempt after [error] ended attempt number [attempt] (1-based), or null to give up. */
    fun delayBeforeRetry(error: LlmError, attempt: Int): Long? {
        if (attempt >= MAX_ATTEMPTS || !isRetryable(error)) return null
        val hinted = (error as? LlmError.RateLimited)?.retryAfterMs ?: (error as? LlmError.Overloaded)?.retryAfterMs
        val backoff = BACKOFF_MS[(attempt - 1).coerceIn(0, BACKOFF_MS.lastIndex)]
        return hinted?.coerceIn(0, MAX_RETRY_AFTER_MS) ?: backoff
    }

    fun isRetryable(error: LlmError): Boolean = when (error) {
        is LlmError.RateLimited, is LlmError.Overloaded, is LlmError.ServerError -> true
        is LlmError.Network -> error.kind != NetKind.LAN_BLOCKED && error.kind != NetKind.DNS
        is LlmError.Timeout -> !error.lanHost
        else -> false
    }
}

/** `max_tokens` in all its spellings, OpenAI's and vLLM's wordings, and the codes of common relays (one-api). */
private val OUTPUT_LIMIT =
    Regex(
        "max_?(completion|output)?_?tokens|tokens per min|in the completion|" +
            "insufficient_user_quota|pre_consume_token_quota",
        RegexOption.IGNORE_CASE
    )

private val KEY_PATTERNS =
    listOf(
        Regex("sk-[A-Za-z0-9_\\-]{6,}"),
        Regex("AIza[0-9A-Za-z_\\-]{10,}"),
        // Google's newer keys; VERIFY the prefix, which its docs do not name.
        Regex("AQ\\.[0-9A-Za-z_\\-]{10,}"),
        Regex("(?i)(bearer\\s+)[A-Za-z0-9._\\-]{8,}"),
        Regex("(?i)(\"?(?:api[_-]?key|x-api-key|authorization|key)\"?\\s*[:=]\\s*\"?)[^\"&\\s,}]{6,}")
    )

/** Removes key-shaped strings before anything reaches logs or the error "Details" view. */
object Redactor {
    fun redact(text: String): String = KEY_PATTERNS.fold(text) { acc, re ->
        re.replace(acc) { m ->
            if (m.groupValues.size > 1 &&
                m.groupValues[1].isNotEmpty()
            ) {
                m.groupValues[1] + "***"
            } else {
                "***"
            }
        }
    }

    fun snippet(body: String?, maxChars: Int = 2_048): String? = body?.take(maxChars)?.let(::redact)
}
