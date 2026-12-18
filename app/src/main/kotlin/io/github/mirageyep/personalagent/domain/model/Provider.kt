package io.github.mirageyep.personalagent.domain.model

import io.github.mirageyep.personalagent.domain.llm.ConnectionTestResult
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** Wire protocol a provider speaks. */
enum class ApiFormat { ANTHROPIC_MESSAGES, OPENAI_CHAT, OPENAI_RESPONSES, GEMINI_INTERACTIONS }

/** How the API key is sent. */
enum class AuthScheme { NONE, BEARER, X_API_KEY, X_GOOG_API_KEY, CUSTOM_HEADER }

/** How reasoning effort is expressed for OpenAI-compatible endpoints. */
enum class ReasoningDialect { NONE, OPENAI_EFFORT, OPENROUTER }

/**
 * How hard a model thinks, lowest first. Which levels a model takes differs by model and provider, so each model keeps
 * its own list (`ModelCapabilities.reasoningEfforts`), which the user can change on the model's page. Stored by name.
 */
enum class ReasoningEffort { NONE, MINIMAL, LOW, MEDIUM, HIGH, XHIGH, MAX }

/** The value providers use in their APIs ("xhigh"), which the app also shows next to its own words. */
val ReasoningEffort.code: String get() = name.lowercase()

/** Per-provider protocol knobs (the provider editor's "Advanced" section). */
@Serializable
data class ProviderOptions(
    /** Anthropic `anthropic-version`; compatible third-party endpoints usually need "2023-06-01". */
    val anthropicVersion: String = "2026-10-21",
    val chatPath: String = "/chat/completions",
    val modelsPath: String = "/models",
    /** "system" or "developer" (OpenAI). */
    val systemRole: String = "system",
    /** "max_tokens" or "max_completion_tokens" (OpenAI). */
    val maxTokensField: String = "max_tokens",
    /** Send `stream_options.include_usage`. */
    val sendStreamUsage: Boolean = true,
    val reasoningDialect: ReasoningDialect = ReasoningDialect.OPENAI_EFFORT,
    val geminiApiRevision: String = "2026-05-20",
    /** Allow plain http:// on non-LAN hosts. */
    val allowInsecureHttp: Boolean = false,
    val streamIdleTimeoutSec: Int = 300,
    /**
     * Chat Completions: send each reply's reasoning back as `reasoning_content` in requests with tools, which DeepSeek
     * requires. Null decides by provider (on for DeepSeek's preset and host).
     */
    val replayReasoning: Boolean? = null
)

/**
 * An extra HTTP header. Secret headers keep their value in the SecretStore; here [value] is then null.
 */
@Serializable
data class HeaderSpec(val name: String, val value: String?, val secret: Boolean = false)

data class Provider(
    val id: String,
    val name: String,
    val presetId: String?,
    val apiFormat: ApiFormat,
    val baseUrl: String,
    val authScheme: AuthScheme,
    /** Header name for [AuthScheme.CUSTOM_HEADER]. */
    val authHeaderName: String?,
    val headers: List<HeaderSpec>,
    val options: ProviderOptions,
    /** Merged into every request body. */
    val extraBody: JsonObject?,
    val enabled: Boolean,
    val sortOrder: Int,
    /** True when an API key is stored for this provider (the key itself never leaves the SecretStore). */
    val hasApiKey: Boolean,
    val lastTest: ConnectionTestResult?,
    val createdAt: Long,
    val updatedAt: Long
)
