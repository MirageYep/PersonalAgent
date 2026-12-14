package io.github.mirageyep.personalagent.domain.chat

import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.LlmGateway
import io.github.mirageyep.personalagent.domain.llm.LlmMessage
import io.github.mirageyep.personalagent.domain.llm.ResolvedTarget
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.TitleSource
import io.github.mirageyep.personalagent.domain.model.UsagePurpose
import io.github.mirageyep.personalagent.domain.repository.CatalogRepository
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/** Names a conversation after its first exchange. Any failure keeps the fallback title. */
class TitleGenerator
@Inject
constructor(
    private val gateway: LlmGateway,
    private val conversations: ConversationRepository,
    private val providers: ProviderRepository,
    private val models: ModelRepository,
    private val settings: SettingsRepository,
    private val catalog: CatalogRepository
) {
    suspend fun generate(conversationId: String, chat: ResolvedTarget, userText: String, reply: String) {
        try {
            if (conversations.getConversation(conversationId)?.titleSource != TitleSource.AUTO) return
            val target = utilityTarget(chat)
            val efforts = target.model.capabilities.reasoningEfforts.filter { it != ReasoningEffort.NONE }
            val result =
                gateway.complete(
                    target,
                    ChatRequest(
                        modelId = target.model.modelId,
                        system = SYSTEM,
                        messages =
                            listOf(
                                LlmMessage.user(
                                    "<user>${userText.take(
                                        EXCERPT
                                    )}</user>\n<assistant>${reply.take(EXCERPT)}</assistant>"
                                )
                            ),
                        maxOutputTokens = minOf(MAX_OUTPUT, target.model.maxOutputTokens ?: MAX_OUTPUT),
                        reasoningEffort = efforts.minOrNull(),
                        includeThinking = false
                    ),
                    UsagePurpose.TITLE
                )
            val title = clean(result.text) ?: return
            conversations.updateConversation(conversationId) {
                if (it.titleSource == TitleSource.AUTO) it.copy(title = title) else it
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Best effort: the conversation keeps its fallback title.
        }
    }

    /**
     * The user's utility model, else the cheap model the chat provider's preset suggests, else the chat model.
     * Without an explicit setting the text never goes to a provider other than the one already used.
     */
    private suspend fun utilityTarget(chat: ResolvedTarget): ResolvedTarget {
        settings.settings.first().utilityModelRef?.let { models.getModel(it) }?.takeIf { it.enabled }?.let { model ->
            providers.resolve(model.providerId)?.takeIf { it.provider.enabled }
                ?.let { return ResolvedTarget(it, model) }
        }
        val provider = chat.provider.provider
        val suggested = catalog.presets().presets.firstOrNull { it.id == provider.presetId }?.utilityModelId
        val model = suggested?.let { models.findModel(provider.id, it) }?.takeIf { it.enabled }
        return if (model != null) ResolvedTarget(chat.provider, model) else chat
    }

    companion object {
        const val FALLBACK_LENGTH = 40
        private const val MAX_TITLE = 60
        private const val EXCERPT = 1_500

        /** Room for models that think before answering. */
        private const val MAX_OUTPUT = 1_024
        const val SYSTEM =
            "Write a 2–6 word title for this conversation, in the language the user writes in. " +
                "No quotes or trailing punctuation. Reply with the title only."

        /** Used until (or instead of) a generated title: the start of the first message, on one line. */
        fun fallback(text: String): String {
            val line = text.trim().replace(Regex("\\s+"), " ")
            if (line.length <= FALLBACK_LENGTH) return line
            // Do not cut a surrogate pair (emoji) in half.
            val end = if (line[FALLBACK_LENGTH - 1].isHighSurrogate()) FALLBACK_LENGTH - 1 else FALLBACK_LENGTH
            return line.substring(0, end).trimEnd() + "…"
        }

        /** First non-blank line without quotes, Markdown markers or a trailing period; null if nothing is left. */
        fun clean(raw: String): String? = raw.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
            ?.trim('"', '\'', '“', '”', '‘', '’', '「', '」', '《', '》', '*', '#', '`', ' ')
            ?.trimEnd('.', '。', ' ')
            ?.take(MAX_TITLE)
            ?.takeIf { it.isNotBlank() }
    }
}
