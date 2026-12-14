package io.github.mirageyep.personalagent.domain.llm

import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort

/** Unified request/stream types shared by every adapter (PLAN §4.1). */

enum class LlmRole { USER, ASSISTANT, TOOL }

/**
 * Opaque provider data (thinking signatures, redacted thinking, tool-call blocks) that must be resent verbatim.
 * **Replay rule:** adapters resend it only when [apiFormat] and [modelId] match the current request; otherwise
 * thinking is dropped and tool calls are flattened to text. This keeps model switching mid-thread safe.
 */
data class ProviderReplay(val apiFormat: ApiFormat, val modelId: String, val json: String) {
    fun matches(format: ApiFormat, model: String) = apiFormat == format && modelId == model
}

sealed interface LlmPart {
    data class Text(val text: String) : LlmPart

    data class Image(val mimeType: String, val base64: String) : LlmPart {
        override fun toString() = "Image($mimeType, ${base64.length} chars)"
    }

    data class Thinking(val text: String, val signature: String?, val replay: ProviderReplay?) : LlmPart

    data class ToolCall(val id: String, val name: String, val argumentsJson: String, val replay: ProviderReplay?) :
        LlmPart

    data class ToolResult(val callId: String, val content: String, val isError: Boolean) : LlmPart
}

data class LlmMessage(val role: LlmRole, val parts: List<LlmPart>) {
    companion object {
        fun user(text: String) = LlmMessage(LlmRole.USER, listOf(LlmPart.Text(text)))

        fun assistant(text: String) = LlmMessage(LlmRole.ASSISTANT, listOf(LlmPart.Text(text)))
    }
}

/** A function tool. [parametersJson] is a JSON Schema object. */
data class ToolSpec(val name: String, val description: String, val parametersJson: String)

data class ChatRequest(
    val modelId: String,
    val system: String?,
    val messages: List<LlmMessage>,
    val maxOutputTokens: Int,
    val temperature: Double? = null,
    /** Null uses the provider default; [ReasoningEffort.NONE] asks for no thinking where the model allows it. */
    val reasoningEffort: ReasoningEffort? = null,
    /** Ask the provider to return (summarized) thinking text. */
    val includeThinking: Boolean = true,
    val tools: List<ToolSpec> = emptyList(),
    val stop: List<String> = emptyList(),
    /** False drops replayed thinking blocks (used after history was trimmed or a signature was rejected). */
    val replayThinking: Boolean = true
)

sealed interface StreamEvent {
    data class Started(val responseId: String?, val model: String?) : StreamEvent

    data class TextDelta(val text: String) : StreamEvent

    data class ThinkingDelta(val text: String) : StreamEvent

    data class ThinkingComplete(val signature: String?, val replay: ProviderReplay?) : StreamEvent

    data class ToolCallStart(val index: Int, val id: String, val name: String) : StreamEvent

    data class ToolCallDelta(val index: Int, val argumentsDelta: String) : StreamEvent

    data class ToolCallComplete(
        val index: Int,
        val id: String,
        val name: String,
        val argumentsJson: String,
        val replay: ProviderReplay? = null
    ) : StreamEvent

    data class UsageUpdate(val usage: TokenUsage) : StreamEvent

    data class Completed(val stopReason: StopReason, val usage: TokenUsage?) : StreamEvent
}

/** True for events that carry model output; retries are allowed only before the first one. */
val StreamEvent.isContent: Boolean
    get() =
        this is StreamEvent.TextDelta || this is StreamEvent.ThinkingDelta || this is StreamEvent.ThinkingComplete ||
            this is StreamEvent.ToolCallStart || this is StreamEvent.ToolCallDelta ||
            this is StreamEvent.ToolCallComplete

data class CompletedToolCall(val id: String, val name: String, val argumentsJson: String)

/** Aggregated result of a non-streaming call (titles, memory extraction, test prompts). */
data class CompletionResult(
    val text: String,
    val thinking: String,
    val toolCalls: List<CompletedToolCall>,
    val stopReason: StopReason,
    val usage: TokenUsage?,
    val costUsd: Double?,
    val ttftMs: Long?,
    val durationMs: Long,
    val responseModel: String?
)

/** A model as listed by a provider's `/models` endpoint. Null fields are unknown. */
data class RemoteModel(
    val id: String,
    val displayName: String?,
    val contextWindow: Int?,
    val maxOutput: Int?,
    val capabilities: ModelCapabilities?,
    val pricing: ModelPricing?,
    val deprecated: Boolean = false,
    /** Reads images, for lists that name the input types but not the other [capabilities]. */
    val vision: Boolean? = null
)

/** A provider with its secrets loaded for one call. Never log or persist it. */
data class ResolvedProvider(
    val provider: Provider,
    val apiKey: String?,
    val secretHeaders: Map<String, String> = emptyMap(),
    /** A key is stored but cannot be decrypted (Keystore reset): ask the user to enter it again. */
    val keyUnavailable: Boolean = false
) {
    override fun toString() = "ResolvedProvider(${provider.id}, key=${if (apiKey.isNullOrEmpty()) "none" else "***"})"
}

data class ResolvedTarget(val provider: ResolvedProvider, val model: ModelConfig)
