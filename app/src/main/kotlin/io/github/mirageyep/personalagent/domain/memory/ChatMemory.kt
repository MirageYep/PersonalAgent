package io.github.mirageyep.personalagent.domain.memory

import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.domain.chat.text
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.Memory
import io.github.mirageyep.personalagent.domain.model.MemoryStatus
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.Persona
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.MemoryRepository
import io.github.mirageyep.personalagent.domain.repository.PersonaRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.first

/**
 * Memories for one request. The first question of a thread picks the ones for the system prompt, and they stay
 * there. Later questions only add what became relevant, inside that user turn. Every reply records the ids it had, so
 * the same request prefix can be built again and provider prompt caches keep working (DEC-008).
 */
data class MemoryPlan(
    val system: List<Memory> = emptyList(),
    /** User message id → memories added with that message. */
    val turns: Map<String, List<Memory>> = emptyMap(),
    /** Whether the app will learn from this thread, so the model does not promise to remember when it will not. */
    val learning: Boolean = false,
    /** Added by the newest question. */
    val added: List<Memory> = emptyList()
) {
    val all: List<Memory> get() = system + turns.values.flatten()
}

/** Connects chats with memory: what to send, and when to learn. */
class ChatMemory
@Inject
constructor(
    private val memories: MemoryRepository,
    private val conversations: ConversationRepository,
    private val personas: PersonaRepository,
    private val settings: SettingsRepository,
    private val scheduler: MemoryScheduler,
    private val vectors: MemoryVectors,
    private val clock: Clock
) {
    /** [whole] ends with the question to answer. */
    suspend fun plan(conversation: Conversation, persona: Persona?, whole: List<Message>): MemoryPlan {
        if (!isAllowed(conversation, persona)) return MemoryPlan()
        val s = settings.settings.first()
        // A chat that never ends would use up its budget, so the journal starts over after a pause.
        val own = if (conversation.taskId == null) withoutRuns(whole) else whole
        val path = if (s.isJournal(conversation.id)) sincePause(own) else own
        val all = memories.observeMemories(setOf(MemoryStatus.ACTIVE, MemoryStatus.ARCHIVED)).first()
            .associateBy { it.id }
        val firstQuestion = path.firstOrNull { it.role == MessageRole.USER }?.id
        val system = ArrayList<Memory>()
        val turns = LinkedHashMap<String, MutableList<Memory>>()
        val seen = HashSet<String>()

        fun place(questionId: String?, list: List<Memory>) {
            if (questionId == null || questionId == firstQuestion) {
                system += list
            } else if (list.isNotEmpty()) {
                turns.getOrPut(questionId) { ArrayList() } += list
            }
        }
        for (reply in path.filter { it.role == MessageRole.ASSISTANT }) {
            // Edited memories are sent as they are now, those that became one as that one; deleted ones disappear from
            // the whole thread.
            val now = reply.memoryIdsUsed.mapNotNull { current(it, all) }
            place(reply.parentId, now.filter { it.status == MemoryStatus.ACTIVE && seen.add(it.id) })
        }
        val question = path.lastOrNull { it.role == MessageRole.USER }
        val opening = question?.id == firstQuestion
        val spent = (system + turns.values.flatten()).sumOf(MemoryRanker::tokens)
        val budget =
            if (opening) {
                s.memoryBudgetTokens
            } else {
                minOf(s.memoryBudgetTokens / 4, s.memoryBudgetTokens * 2 - spent).coerceAtLeast(0)
            }
        val candidates = all.values.filter { it.status == MemoryStatus.ACTIVE && it.id !in seen }

        fun pick(meaning: Map<String, Double> = emptyMap()) = MemoryRanker.select(
            memories = candidates,
            query = question?.text().orEmpty() + " " + conversation.title.orEmpty(),
            now = clock.now(),
            budgetTokens = budget,
            onlyRelevant = !opening,
            meaning = meaning
        )
        var added = pick()
        // Only a first question is compared by meaning, and only when there is something to choose (PLAN §9.5.4).
        if (opening && added.size < candidates.size) {
            vectors.meaning(question?.text().orEmpty(), candidates)?.let { added = pick(it) }
        }
        place(question?.id, added)
        return MemoryPlan(system, turns, s.memoryEnabled, added)
    }

    suspend fun markUsed(list: List<Memory>) {
        if (list.isNotEmpty()) memories.markUsed(list.map { it.id }, clock.now())
    }

    /** Learns from the thread later, or marks what was said as not to be learned from. */
    suspend fun afterReply(conversationId: String, replyId: String) {
        val conversation = conversations.getConversation(conversationId) ?: return
        val persona = conversation.personaId?.let { personas.getPersona(it) }
        if (isAllowed(conversation, persona) && settings.settings.first().memoryEnabled) {
            scheduler.schedule(conversationId)
        } else {
            skip(conversationId, replyId)
        }
    }

    /** Marks everything up to this reply as not to be learned from. */
    private suspend fun skip(conversationId: String, replyId: String) {
        conversations.updateConversation(conversationId) { it.copy(memoryCursorMessageId = replyId) }
    }

    companion object {
        /** By then no provider has the journal in its cache any more. */
        private const val PAUSE_MS = 6 * 60 * 60 * 1000L

        /** Runs of tasks between the user's messages pick memories for themselves. */
        private fun withoutRuns(path: List<Message>): List<Message> {
            val runs = path.dropLast(1).filter { it.taskId != null }.mapTo(HashSet()) { it.id }
            return if (runs.isEmpty()) path else path.filter { it.id !in runs && it.parentId !in runs }
        }

        /** From the user's first question after the last long pause between two of them. */
        private fun sincePause(path: List<Message>): List<Message> {
            val asked = path.filter { it.role == MessageRole.USER && it.taskId == null }
            val first = asked.zipWithNext().lastOrNull { (a, b) -> b.createdAt - a.createdAt > PAUSE_MS }?.second
            return if (first == null) path else path.dropWhile { it.id != first.id }
        }

        fun isAllowed(conversation: Conversation, persona: Persona?) =
            !conversation.incognito && persona?.usesMemory != false
    }
}
