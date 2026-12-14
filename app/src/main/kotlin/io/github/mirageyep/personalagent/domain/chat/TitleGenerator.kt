package io.github.mirageyep.personalagent.domain.chat

import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.LlmGateway
import io.github.mirageyep.personalagent.domain.llm.LlmMessage
import io.github.mirageyep.personalagent.domain.llm.ResolvedTarget
import io.github.mirageyep.personalagent.domain.model.TitleSource
import io.github.mirageyep.personalagent.domain.model.UsagePurpose
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

/** Names a conversation after its first exchange. Any failure keeps the fallback title. */
class TitleGenerator
@Inject
constructor(
    private val gateway: LlmGateway,
    private val conversations: ConversationRepository,
    private val utility: UtilityModel
) {
    suspend fun generate(conversationId: String, chat: ResolvedTarget, userText: String, reply: String) {
        try {
            if (conversations.getConversation(conversationId)?.titleSource != TitleSource.AUTO) return
            val target = utility.targetFor(chat)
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
                        reasoningEffort = UtilityModel.lowestEffort(target.model),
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
