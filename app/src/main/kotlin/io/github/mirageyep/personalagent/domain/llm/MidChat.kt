package io.github.mirageyep.personalagent.domain.llm

import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort

/** How an answer is written. Always complete, so a turn that is cut off at the beginning takes nothing with it. */
data class TurnSettings(
    /** "Default" as the level it stands for. */
    val level: ReasoningEffort,
    /** The text that makes the model this persona (`PromptBuilder.personaNotice`). */
    val persona: String
)

/** For a request in which something changes further down (PLAN §9.6.7). */
data class ChatStart(
    /** What the system prompt and the level at the top stand for. */
    val settings: TurnSettings,
    /** Both as they would be with the settings of now, for a provider that refuses changes. */
    val anewSystem: String?,
    val anewEffort: ReasoningEffort?
)

/** What is new at a question. Null stays as it is. */
data class SettingsChange(val level: ReasoningEffort?, val persona: String?)

/** What to say at each of [asked]. Null in it: no question, or not known; then the settings go on. */
fun ChatStart.changes(asked: List<TurnSettings?>): List<SettingsChange?> {
    var current = settings
    return asked.map { next ->
        if (next == null || next == current) return@map null
        val change =
            SettingsChange(
                next.level.takeIf { it != current.level },
                next.persona.takeIf { it != current.persona }
            )
        current = next
        change
    }
}

/** The same request with the settings of now at the top, and no changes. */
fun ChatRequest.begunAnew(): ChatRequest = start?.let { start ->
    copy(
        system = start.anewSystem,
        reasoningEffort = start.anewEffort,
        messages = messages.map { if (it.settings == null) it else it.copy(settings = null) },
        start = null
    )
} ?: this

/** What can be said in the middle of a chat, and how long the provider's cache makes it worth saying. */
data class MidChatSupport(
    val level: Boolean,
    val persona: Boolean,
    val defaultLevel: ReasoningEffort,
    val lifetimeMs: Long
)

/**
 * Where a new level or persona can be said in the middle of a chat, so that the provider's cache keeps what came before
 * (PLAN §9.6.7): only on the vendors' own APIs, and only for models whose documentation says so. A new version of a
 * model is added here by hand; until then a change works as everywhere else.
 */
object MidChat {
    /** The levels that both vendors take there. Off, "auto" and levels typed by hand are none. */
    val LEVELS: Set<ReasoningEffort> =
        setOf(
            ReasoningEffort.LOW,
            ReasoningEffort.MEDIUM,
            ReasoningEffort.HIGH,
            ReasoningEffort.XHIGH,
            ReasoningEffort.MAX
        )

    /** Null where nothing can be said in the middle of a chat. */
    fun support(provider: Provider, model: ModelConfig, cache: PromptCacheSpec?): MidChatSupport? {
        if (provider.extraBody.orEmpty().keys.any { it in OWN_FIELDS }) return null
        return when (provider.apiFormat) {
            ApiFormat.ANTHROPIC_MESSAGES -> {
                if (cache == null || !ProviderHosts.isAnthropicApi(provider)) return null
                val claude = CLAUDE[model.modelId.replace(DATE, "")] ?: return null
                val minutes = if (cache.lifetime == CacheLifetime.ONE_HOUR) 60 else 5
                MidChatSupport(claude.level, claude.persona, claude.default, minutes * MINUTE_MS)
            }

            ApiFormat.OPENAI_RESPONSES ->
                MidChatSupport(level = true, persona = true, ReasoningEffort.MEDIUM, GPT_MINUTES * MINUTE_MS)
                    .takeIf { ProviderHosts.isOpenAiApi(provider) && ToolSupport.isGpt6(model.modelId) }

            ApiFormat.OPENAI_CHAT, ApiFormat.GEMINI_INTERACTIONS -> null
        }
    }

    private class Claude(val default: ReasoningEffort, val level: Boolean = true, val persona: Boolean = true)

    /** From Anthropic's documentation of 2026-12-28. */
    private val CLAUDE =
        mapOf(
            "claude-fable-5-2" to Claude(ReasoningEffort.HIGH),
            "claude-fable-5-1" to Claude(ReasoningEffort.HIGH),
            "claude-mythos-5-2" to Claude(ReasoningEffort.HIGH),
            "claude-mythos-5-1" to Claude(ReasoningEffort.HIGH),
            "claude-opus-5" to Claude(ReasoningEffort.HIGH),
            "claude-sonnet-5-5" to Claude(ReasoningEffort.HIGH),
            "claude-opus-5-6" to Claude(ReasoningEffort.MEDIUM),
            "claude-opus-5-5" to Claude(ReasoningEffort.MEDIUM),
            "claude-haiku-5-5" to Claude(ReasoningEffort.MEDIUM),
            // Instructions right after a question can spoil a calculation there.
            "claude-sonnet-5-6" to Claude(ReasoningEffort.MEDIUM, persona = false),
            "claude-fable-5" to Claude(ReasoningEffort.HIGH, level = false),
            "claude-mythos-5" to Claude(ReasoningEffort.HIGH, level = false),
            "claude-opus-4-8" to Claude(ReasoningEffort.HIGH, level = false)
        )
    private val DATE = Regex("""-\d{8}$""")

    /** Fields of the request that a change relies on. A provider that sets one itself gets no changes. */
    private val OWN_FIELDS =
        setOf("thinking", "output_config", "reasoning", "truncation", "system", "messages", "input")
    private const val GPT_MINUTES = 30
    private const val MINUTE_MS = 60_000L
}
