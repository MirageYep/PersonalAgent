package io.github.mirageyep.personalagent.domain.chat

import io.github.mirageyep.personalagent.domain.llm.LlmMessage
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.llm.LlmRole
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Sliding window over the history: keeps as many recent messages as fit the model (PLAN §9, Phase 5). */
object ContextWindowPlanner {
    /** Assumed when a model's context window is unknown (typical for local servers). */
    const val UNKNOWN_CONTEXT = 32_768

    /** For models whose own limit is unknown, and when a provider refuses more. */
    const val DEFAULT_MAX_OUTPUT = 16_000
    const val IMAGE_TOKENS = 1_600

    /** What one set of web search results is counted as. */
    const val SEARCH_RESULT_TOKENS = 2_000
    private const val PER_MESSAGE = 4
    private const val CHARS_PER_TOKEN = 3.5
    private const val SAFETY_MARGIN = 0.10

    /** `ceil(chars / 3.5)`, except that CJK characters count as one token each. */
    fun estimateText(text: String): Int {
        val cjk = text.count(::isCjk)
        return ceil((text.length - cjk) / CHARS_PER_TOKEN + cjk).toInt()
    }

    /** [modelId]: the model the request goes to. */
    fun estimate(message: LlmMessage, modelId: String? = null): Int = PER_MESSAGE + message.parts.sumOf { part ->
        when (part) {
            is LlmPart.Text -> estimateText(part.text)

            is LlmPart.Image -> IMAGE_TOKENS

            // Only passed when it is replayed, which tool threads do (DEC-014). A Gemini model gets all its thoughts
            // back, and their size shows only in the encrypted steps (PLAN §9.4.21).
            is LlmPart.Thinking -> {
                val step =
                    part.replay?.takeIf { modelId != null && it.matches(ApiFormat.GEMINI_INTERACTIONS, modelId) }
                estimateText(step?.json ?: part.text)
            }

            is LlmPart.ToolCall -> estimateText(part.name + part.argumentsJson)

            is LlmPart.ToolResult -> estimateText(part.content)

            is LlmPart.ServerToolCall -> estimateText(part.flat)

            // Encrypted search results cannot be measured; they are counted as a typical result set.
            is LlmPart.ServerToolResult -> estimateText(part.flat) + SEARCH_RESULT_TOKENS
        }
    }

    /**
     * How much a reply may write, thinking included: the model's limit, which its page can change (DEC-023), but at
     * most a quarter of [contextWindow], so that the chat still fits.
     */
    fun maxOutputTokens(model: ModelConfig, contextWindow: Int? = model.contextWindow): Int {
        val limit = model.maxOutputTokens
        model.defaults.maxOutputTokens?.let { return min(it, limit ?: Int.MAX_VALUE) }
        return min(limit ?: DEFAULT_MAX_OUTPUT, max(1, (contextWindow ?: UNKNOWN_CONTEXT) / 4))
    }

    /** Tokens left for messages: context − output − 10% − system prompt (and tool definitions). */
    fun budget(system: String, contextWindow: Int?, maxOutput: Int): Int {
        val context = contextWindow ?: UNKNOWN_CONTEXT
        return context - maxOutput - ceil(context * SAFETY_MARGIN).toInt() - estimateText(system)
    }

    /**
     * Index of the first message to send. The budget is context − output − 10% − system prompt. Messages from
     * [keepFrom] on are always kept (by default the newest), and a trimmed window starts at a user message.
     */
    fun firstIncluded(
        messages: List<LlmMessage>,
        system: String,
        contextWindow: Int?,
        maxOutput: Int,
        keepFrom: Int = messages.lastIndex,
        modelId: String? = null
    ): Int {
        if (messages.isEmpty()) return 0
        var left = budget(system, contextWindow, maxOutput)
        var first = messages.size
        while (first > 0) {
            left -= estimate(messages[first - 1], modelId)
            if (left < 0 && first <= keepFrom) break
            first--
        }
        if (first == 0) return 0
        while (first < keepFrom && messages[first].role != LlmRole.USER) first++
        return first
    }

    /** Kana, CJK ideographs (with extension A), Hangul syllables and compatibility ideographs. */
    fun isCjk(c: Char): Boolean = when (c.code) {
        in 0x3040..0x30FF, in 0x3400..0x9FFF, in 0xAC00..0xD7AF, in 0xF900..0xFAFF -> true
        else -> false
    }
}
