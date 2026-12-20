package io.github.mirageyep.personalagent.domain.memory

import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.model.Memory
import io.github.mirageyep.personalagent.domain.model.MemoryAction
import io.github.mirageyep.personalagent.domain.model.MemoryEvent
import io.github.mirageyep.personalagent.domain.model.MemoryReviewMode
import io.github.mirageyep.personalagent.domain.model.MemorySource
import io.github.mirageyep.personalagent.domain.model.MemoryStatus
import io.github.mirageyep.personalagent.domain.model.MemoryType
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.MemoryRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Every change to long-term memory goes through here, so each one leaves a [MemoryEvent] that can be undone. */
@Singleton
class MemoryManager
@Inject
constructor(
    private val memories: MemoryRepository,
    private val conversations: ConversationRepository,
    private val scheduler: MemoryScheduler,
    private val clock: Clock,
    private val ids: IdGenerator
) {
    private val lock = Mutex()

    private suspend fun <T> change(block: suspend () -> T): T =
        withContext(NonCancellable) { lock.withLock { block() } }

    private suspend fun log(m: Memory, action: MemoryAction, old: String?, new: String?, conversationId: String?) =
        memories.addEvent(MemoryEvent(ids.newId(), m.id, action, old, new, conversationId, clock.now()))

    /**
     * Applies what the model proposed. Safe to repeat: known statements are skipped, also ones the user rejected or
     * archived. With [MemoryReviewMode.ASK], new and changed items wait for review; forgetting happens at once,
     * because it was the user's own request. Returns the number of changes.
     */
    suspend fun apply(ops: List<MemoryOp>, mode: MemoryReviewMode, conversationId: String): Int = change {
        val all = memories.observeMemories(MemoryStatus.entries.toSet()).first().associateBy { it.id }.toMutableMap()
        val known = all.values.map { MemoryText.key(it.content) }.toMutableSet()
        ops.count { op ->
            when (op) {
                is MemoryOp.Add -> {
                    val content = accept(op.content, known) ?: return@count false
                    val m =
                        newMemory(content, op.type, conversationId, op.evidence).copy(
                            importance = op.importance,
                            status = if (mode == MemoryReviewMode.ASK) MemoryStatus.PENDING else MemoryStatus.ACTIVE,
                            sensitive = op.sensitive
                        )
                    memories.saveMemory(m)
                    log(m, MemoryAction.CREATED, null, content, conversationId)
                }

                is MemoryOp.Update -> {
                    val old = all[op.id]?.takeIf { it.status in LIVE } ?: return@count false
                    val content = accept(op.content, known) ?: return@count false
                    if (mode == MemoryReviewMode.ASK && old.status == MemoryStatus.ACTIVE) {
                        proposeReplacement(old, content, conversationId, op.evidence)
                    } else {
                        val m =
                            old.copy(
                                content = content,
                                updatedAt = clock.now(),
                                sourceConversationId = conversationId,
                                sourceMessageId = op.evidence ?: old.sourceMessageId
                            )
                        memories.saveMemory(m)
                        all[m.id] = m
                        log(m, MemoryAction.UPDATED, old.content, content, conversationId)
                    }
                }

                is MemoryOp.Delete -> {
                    val old = all[op.id]?.takeIf { it.status in LIVE } ?: return@count false
                    val m = old.copy(status = MemoryStatus.ARCHIVED, updatedAt = clock.now())
                    memories.saveMemory(m)
                    all[m.id] = m
                    log(m, MemoryAction.DELETED, old.content, null, conversationId)
                }
            }
            true
        }
    }

    private fun accept(raw: String, known: MutableSet<String>): String? {
        val content = MemoryText.clean(raw)
        if (SensitiveContentFilter.isSensitive(content)) return null
        val key = MemoryText.key(content)
        return content.takeIf { key.isNotEmpty() && known.add(key) }
    }

    /** A pending replacement; [approve] archives the old statement. */
    private suspend fun proposeReplacement(old: Memory, content: String, conversationId: String, evidence: String?) {
        old.supersededById?.let { memories.deleteMemory(it) } // an earlier proposal nobody looked at
        val m =
            newMemory(content, old.type, conversationId, evidence).copy(
                importance = old.importance,
                sensitive = old.sensitive,
                status = MemoryStatus.PENDING
            )
        memories.saveMemory(m)
        memories.saveMemory(old.copy(supersededById = m.id))
        log(m, MemoryAction.CREATED, old.content, content, conversationId)
    }

    /** What became of a statement the `remember` tool proposed. */
    sealed interface Proposal {
        data class Saved(val memory: Memory, val pending: Boolean) : Proposal

        /** Already ACTIVE or PENDING. */
        data class Known(val existing: Memory) : Proposal

        /** The user rejected it before. */
        data class Declined(val existing: Memory) : Proposal

        /** The user archived ("forgot") it before. */
        data class Forgotten(val existing: Memory) : Proposal

        data object Sensitive : Proposal

        data object Empty : Proposal
    }

    /**
     * Saves one statement the user asked a chat to remember (PLAN §9.3.7), the way an extracted ADD is saved: cleaned,
     * filtered, deduplicated over every status, PENDING in Ask mode, with a CREATED event that shows the "Remembered"
     * chip with Undo below the reply. Importance 4, because the user asked for it.
     */
    suspend fun propose(
        content: String,
        type: MemoryType,
        mode: MemoryReviewMode,
        conversationId: String,
        questionMessageId: String?
    ): Proposal = change {
        val clean = MemoryText.clean(content)
        val key = MemoryText.key(clean)
        if (key.isEmpty()) return@change Proposal.Empty
        if (SensitiveContentFilter.isSensitive(clean)) return@change Proposal.Sensitive
        val existing =
            memories.observeMemories(MemoryStatus.entries.toSet()).first().firstOrNull {
                MemoryText.key(it.content) ==
                    key
            }
        when (existing?.status) {
            MemoryStatus.ACTIVE, MemoryStatus.PENDING -> Proposal.Known(existing)

            MemoryStatus.REJECTED -> Proposal.Declined(existing)

            MemoryStatus.ARCHIVED -> Proposal.Forgotten(existing)

            null -> {
                val pending = mode == MemoryReviewMode.ASK
                val m =
                    newMemory(clean, type, conversationId, questionMessageId).copy(
                        importance = USER_ASKED_IMPORTANCE,
                        status = if (pending) MemoryStatus.PENDING else MemoryStatus.ACTIVE
                    )
                memories.saveMemory(m)
                log(m, MemoryAction.CREATED, null, clean, conversationId)
                Proposal.Saved(m, pending)
            }
        }
    }

    private fun newMemory(content: String, type: MemoryType, conversationId: String?, messageId: String?): Memory {
        val now = clock.now()
        return Memory(
            id = ids.newId(),
            content = content,
            type = type,
            importance = 3,
            status = MemoryStatus.ACTIVE,
            source = MemorySource.EXTRACTED,
            sourceConversationId = conversationId,
            sourceMessageId = messageId,
            createdAt = now,
            updatedAt = now
        )
    }

    suspend fun approve(id: String) = change {
        val m = memories.getMemory(id)?.takeIf { it.status == MemoryStatus.PENDING } ?: return@change
        val old = replacedBy(id)
        memories.saveMemory(
            m.copy(
                status = MemoryStatus.ACTIVE,
                pinned = m.pinned || old?.pinned == true,
                useCount = old?.useCount ?: m.useCount,
                updatedAt = clock.now()
            )
        )
        if (old != null) memories.saveMemory(old.copy(status = MemoryStatus.ARCHIVED, updatedAt = clock.now()))
        log(m, MemoryAction.APPROVED, old?.content, m.content, m.sourceConversationId)
    }

    /** Kept as rejected, so the same statement is not proposed again. */
    suspend fun reject(id: String) = change {
        val m = memories.getMemory(id)?.takeIf { it.status == MemoryStatus.PENDING } ?: return@change
        replacedBy(id)?.let { memories.saveMemory(it.copy(supersededById = null)) }
        memories.saveMemory(m.copy(status = MemoryStatus.REJECTED, updatedAt = clock.now()))
        log(m, MemoryAction.REJECTED, m.content, null, m.sourceConversationId)
    }

    private suspend fun replacedBy(id: String) =
        memories.observeMemories(setOf(MemoryStatus.ACTIVE)).first().firstOrNull { it.supersededById == id }

    /** Takes back the newest change of a memory. Older events cannot be undone. */
    suspend fun undo(event: MemoryEvent) = change {
        val m = memories.getMemory(event.memoryId) ?: return@change
        if (memories.eventsFor(m.id).lastOrNull()?.id != event.id) return@change
        when (event.action) {
            MemoryAction.CREATED -> {
                replacedBy(m.id)?.let { memories.saveMemory(it.copy(supersededById = null)) }
                memories.saveMemory(m.copy(status = MemoryStatus.REJECTED, updatedAt = clock.now()))
                log(m, MemoryAction.REJECTED, m.content, null, event.conversationId)
            }

            MemoryAction.UPDATED -> {
                val old = event.oldContent ?: return@change
                memories.saveMemory(m.copy(content = old, updatedAt = clock.now()))
                log(m, MemoryAction.RESTORED, m.content, old, event.conversationId)
            }

            MemoryAction.DELETED -> {
                memories.saveMemory(m.copy(status = MemoryStatus.ACTIVE, updatedAt = clock.now()))
                log(m, MemoryAction.RESTORED, null, m.content, event.conversationId)
            }

            else -> Unit
        }
    }

    /** Written or picked by the user, so it skips review. */
    suspend fun add(
        content: String,
        type: MemoryType,
        conversationId: String? = null,
        messageId: String? = null
    ): Boolean = change {
        val text = MemoryText.clean(content)
        if (text.isEmpty()) return@change false
        val m = newMemory(text, type, conversationId, messageId).copy(source = MemorySource.USER)
        memories.saveMemory(m)
        log(m, MemoryAction.CREATED, null, text, conversationId)
        true
    }

    suspend fun edit(id: String, content: String, type: MemoryType) = change {
        val old = memories.getMemory(id) ?: return@change
        val text = MemoryText.clean(content)
        if (text.isEmpty() || (text == old.content && type == old.type)) return@change
        memories.saveMemory(old.copy(content = text, type = type, updatedAt = clock.now()))
        if (text != old.content) log(old, MemoryAction.UPDATED, old.content, text, null)
    }

    suspend fun setPinned(id: String, pinned: Boolean) =
        change { memories.getMemory(id)?.let { memories.saveMemory(it.copy(pinned = pinned)) } ?: Unit }

    suspend fun setArchived(id: String, archived: Boolean) = change {
        val m = memories.getMemory(id) ?: return@change
        memories.saveMemory(m.copy(status = if (archived) MemoryStatus.ARCHIVED else MemoryStatus.ACTIVE))
        log(m, if (archived) MemoryAction.DELETED else MemoryAction.RESTORED, m.content, m.content, null)
    }

    /** Deletes for good, with its history. Returns what [restore] needs to bring it back. */
    suspend fun delete(id: String): Memory? = change { memories.getMemory(id)?.also { memories.deleteMemory(id) } }

    suspend fun restore(memory: Memory) = change {
        memories.saveMemory(memory.copy(supersededById = null))
        log(memory, MemoryAction.RESTORED, null, memory.content, null)
    }

    /** Deletes every memory, and makes sure old messages are not learned from again. */
    suspend fun forgetEverything() {
        scheduler.cancelAll()
        change {
            conversations.markAllLearned()
            memories.deleteAll()
        }
    }

    private companion object {
        val LIVE = setOf(MemoryStatus.ACTIVE, MemoryStatus.PENDING)
        const val USER_ASKED_IMPORTANCE = 4
    }
}

/** Runs [MemoryExtractor] for a thread once it has been quiet for a while. */
interface MemoryScheduler {
    /** Starts the waiting time again when one is already running. */
    fun schedule(conversationId: String)

    fun cancelAll()
}
