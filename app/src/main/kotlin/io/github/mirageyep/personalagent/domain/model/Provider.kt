package io.github.mirageyep.personalagent.domain.model

import io.github.mirageyep.personalagent.domain.llm.ConnectionTestResult
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonObject

/** Wire protocol a provider speaks. */
enum class ApiFormat { ANTHROPIC_MESSAGES, OPENAI_CHAT, OPENAI_RESPONSES, GEMINI_INTERACTIONS }

/** How the API key is sent. */
enum class AuthScheme { NONE, BEARER, X_API_KEY, X_GOOG_API_KEY, CUSTOM_HEADER }

/** How reasoning effort is expressed for OpenAI-compatible endpoints. */
enum class ReasoningDialect { NONE, OPENAI_EFFORT, OPENROUTER }

/**
 * How hard a model thinks: the exact value sent to the provider in the request (`reasoning_effort`,
 * `output_config.effort`, OpenRouter's `reasoning.effort`), such as "low", "high", "xhigh", "max" or "auto". Models
 * differ, so each model keeps the values it takes (`ModelCapabilities.reasoningEfforts`), which the user sets on its
 * page; any short token is allowed. [NONE] turns thinking off where the model allows it.
 *
 * Kept, shown and sent exactly as typed, "HIGH" too. Stored and exported as [stored], because older versions stored enum
 * names ("HIGH") and meant today's values ("high").
 */
@Serializable(with = ReasoningEffortSerializer::class)
@JvmInline
value class ReasoningEffort private constructor(val value: String) : Comparable<ReasoningEffort> {
    /** Known levels by strength; "auto" and custom values come after them, in their own order. */
    private val rank: Int get() = STRENGTH.indexOf(value).let { if (it < 0) STRENGTH.size else it }

    override fun compareTo(other: ReasoningEffort): Int = rank.compareTo(other.rank)

    /** [levels] with this one in its place by strength. The others stay in the order the user gave them. */
    fun addedTo(levels: List<ReasoningEffort>): List<ReasoningEffort> {
        if (this in levels) return levels
        val weaker = levels.indexOfLast { it < this && it.value in STRENGTH }
        val at =
            when {
                value !in STRENGTH -> levels.size
                weaker >= 0 -> weaker + 1
                else -> levels.indexOfFirst { it.value in STRENGTH }.coerceAtLeast(0)
            }
        return levels.take(at) + this + levels.drop(at)
    }

    /**
     * What is stored and exported: the value itself. Only one that would be taken for a name of an older version gets a
     * colon in front, which older versions accept too, as a value of its own.
     */
    val stored: String get() = if (value.trimStart(':') in LEGACY) ":$value" else value

    override fun toString(): String = value

    companion object {
        val NONE = ReasoningEffort("none")
        val MINIMAL = ReasoningEffort("minimal")
        val LOW = ReasoningEffort("low")
        val MEDIUM = ReasoningEffort("medium")
        val HIGH = ReasoningEffort("high")
        val XHIGH = ReasoningEffort("xhigh")
        val MAX = ReasoningEffort("max")
        val AUTO = ReasoningEffort("auto")

        /** Values most providers use, offered as quick picks. */
        val COMMON: List<ReasoningEffort> = listOf(NONE, MINIMAL, LOW, MEDIUM, HIGH, XHIGH, MAX, AUTO)

        private val STRENGTH = listOf("none", "minimal", "low", "medium", "high", "xhigh", "max")
        private val LEGACY = setOf("NONE", "MINIMAL", "LOW", "MEDIUM", "HIGH", "XHIGH", "MAX")

        const val MAX_LENGTH = 32

        /** Letters, digits and `_ . : -`: what providers use, and safe in the comma-separated column. */
        private val TOKEN = Regex("[A-Za-z0-9_.:-]{1,$MAX_LENGTH}")

        /** A value as typed, trimmed; null when it is not a valid token. */
        fun of(raw: String): ReasoningEffort? = raw.trim().takeIf(TOKEN::matches)?.let(::ReasoningEffort)

        /** Reads [stored], and the enum names of older versions as today's values. */
        fun ofStored(text: String): ReasoningEffort? {
            val t = text.trim()
            return of(
                if (t in LEGACY) {
                    t.lowercase()
                } else if (t.trimStart(':') in LEGACY) {
                    t.drop(1)
                } else {
                    t
                }
            )
        }
    }
}

object ReasoningEffortSerializer : KSerializer<ReasoningEffort> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("ReasoningEffort", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: ReasoningEffort) = encoder.encodeString(value.stored)

    override fun deserialize(decoder: Decoder): ReasoningEffort = decoder.decodeString().let {
        ReasoningEffort.ofStored(it) ?: throw SerializationException("Not a thinking level: $it")
    }
}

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
    /** Unused: Google needs no `Api-Revision` header (PLAN §9.4.21). Kept because backups hold it. */
    val geminiApiRevision: String = "2026-05-20",
    /** Allow plain http:// on non-LAN hosts. */
    val allowInsecureHttp: Boolean = false,
    val streamIdleTimeoutSec: Int = 300,
    /**
     * Chat Completions: send each reply's reasoning back as `reasoning_content` in requests with tools, which DeepSeek
     * requires. Null decides by provider (on for DeepSeek's preset and host).
     */
    val replayReasoning: Boolean? = null,
    /**
     * Anthropic Messages: offer Claude's server-side web search (PLAN §9.3.9). Null decides by provider (on for
     * Anthropic's preset and api.anthropic.com).
     */
    val webSearch: Boolean? = null,
    /**
     * Anthropic Messages: mark each chat's start for the prompt cache (PLAN §9.4). Null decides by provider (on for
     * Anthropic's preset and api.anthropic.com).
     */
    val promptCaching: Boolean? = null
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
