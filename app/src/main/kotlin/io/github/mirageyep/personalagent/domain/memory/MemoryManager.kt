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

/** These memories become this one statement. */
data class MemoryMerge(val ids: List<String>, val content: String)

/** What [MemoryManager.merge] did: changes made at once, and proposals that wait for the user. */
data class Merged(val applied: Int = 0, val waiting: Int = 0)

/** What [MemoryManager.restore] needs: the memory first, then the archived ones it had replaced, and their history. */
data class DeletedMemory(val memories: List<Memory>, val events: List<MemoryEvent>)

/**
 * Every change to long-term memory goes through here, so each one leaves a [MemoryEvent] that can be undone.
 *
 * `supersededById` of an ARCHIVED memory is what replaced it. That of an ACTIVE one is a PENDING proposal to replace
 * it, and nothing else.
 */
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

    private suspend fun log(
        m: Memory,
        action: MemoryAction,
        old: String?,
        new: String?,
        conversationId: String?,
        runId: String? = null
    ) = memories.addEvent(MemoryEvent(ids.newId(), m.id, action, old, new, conversationId, clock.now(), runId))

    private suspend fun everything() = memories.observeMemories(MemoryStatus.entries.toSet()).first()

    /**
     * Applies what the model proposed. Safe to repeat: known statements are skipped, also ones the user rejected or
     * archived, but not those a newer one replaced: they can be true again. With [MemoryReviewMode.ASK], new and changed items wait for review; forgetting happens at once,
     * because it was the user's own request. Returns the number of changes.
     */
    suspend fun apply(ops: List<MemoryOp>, mode: MemoryReviewMode, conversationId: String): Int = change {
        val all = everything().associateBy { it.id }.toMutableMap()
        val known = all.values.filterNot(::gaveWay).map { MemoryText.key(it.content) }.toMutableSet()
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
                    val old = all[op.id]?.takeIf { it.status in LIVE || gaveWay(it) } ?: return@count false
                    val content = accept(op.content, known) ?: return@count false
                    if (gaveWay(old)) {
                        // Joined with others after the model was asked: what it says now is a statement of its own.
                        val m =
                            newMemory(content, old.type, conversationId, op.evidence).copy(
                                importance = old.importance,
                                status = if (mode == MemoryReviewMode.ASK) MemoryStatus.PENDING else MemoryStatus.ACTIVE
                            )
                        memories.saveMemory(m)
                        log(m, MemoryAction.CREATED, null, content, conversationId)
                    } else if (mode == MemoryReviewMode.ASK && old.status == MemoryStatus.ACTIVE) {
                        proposeReplacement(old, content, conversationId, op.evidence)
                    } else {
                        val m =
                            withoutProposal(old).copy(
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
                    val old = current(op.id, all)?.takeIf { it.status in LIVE } ?: return@count false
                    if (old.status == MemoryStatus.PENDING) release(old.id)
                    val m = withoutProposal(old).copy(status = MemoryStatus.ARCHIVED, updatedAt = clock.now())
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
        withoutProposal(old) // an earlier one nobody looked at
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
            everything().filterNot(::gaveWay).firstOrNull { MemoryText.key(it.content) == key }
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
        val olds = waitingFor(id)
        val run = runOf(id)
        if (run != null) return@change approveMerge(m, olds, run)
        memories.saveMemory(
            m.copy(
                status = MemoryStatus.ACTIVE,
                pinned = m.pinned || olds.any { it.pinned },
                useCount = olds.maxOfOrNull { it.useCount } ?: m.useCount,
                updatedAt = clock.now()
            )
        )
        for (old in olds) memories.saveMemory(old.copy(status = MemoryStatus.ARCHIVED, updatedAt = clock.now()))
        log(m, MemoryAction.APPROVED, olds.firstOrNull()?.content, m.content, m.sourceConversationId)
    }

    private suspend fun approveMerge(proposal: Memory, olds: List<Memory>, runId: String) {
        val same = keeper(olds, proposal.content)
        val kept =
            (same ?: proposal).copy(
                status = MemoryStatus.ACTIVE,
                supersededById = null,
                pinned = olds.any { it.pinned },
                source = if (olds.any { it.source == MemorySource.USER }) MemorySource.USER else proposal.source
            )
        memories.saveMemory(kept)
        log(kept, MemoryAction.APPROVED, null, kept.content, null, runId)
        giveWay(olds.filter { it.id != kept.id }, kept, runId)
        if (same != null) memories.deleteMemory(proposal.id) // only now, or the links to it would be gone too early
    }

    /** Kept as rejected, so the same statement is not proposed again. */
    suspend fun reject(id: String) = change {
        val m = memories.getMemory(id)?.takeIf { it.status == MemoryStatus.PENDING } ?: return@change
        val run = runOf(id)
        val olds = release(id)
        if (run != null) for (old in olds) log(old, MemoryAction.RESTORED, null, old.content, null, run)
        if (keeper(olds, m.content) != null) {
            memories.deleteMemory(id) // a copy of a statement that is true
        } else {
            memories.saveMemory(m.copy(status = MemoryStatus.REJECTED, updatedAt = clock.now()))
            log(m, MemoryAction.REJECTED, m.content, null, m.sourceConversationId, run)
        }
    }

    /**
     * Several memories become one statement (PLAN §9.5.4). Skips what changed since it was [sent], and a statement
     * that another memory says or that the user rejected or archived. Protected memories wait for a review.
     */
    suspend fun merge(merges: List<MemoryMerge>, sent: List<Memory>, mode: MemoryReviewMode, runId: String): Merged =
        change {
            val before = sent.associateBy { it.id }
            var result = Merged()
            for (merge in merges) {
                val all = everything().associateBy { it.id }
                val olds = merge.ids.distinct().mapNotNull { id -> all[id]?.takeIf { unchanged(it, before[id]) } }
                if (olds.size < 2 || olds.size != merge.ids.size) continue
                val content = MemoryText.clean(merge.content)
                val key = MemoryText.key(content)
                val others = all.values.filter { it.id !in merge.ids && !gaveWay(it) }
                if (key.isEmpty() || others.any { MemoryText.key(it.content) == key }) continue
                val same = keeper(olds, content)
                val losers = olds.filter { it.id != same?.id }
                if (mode == MemoryReviewMode.ASK || losers.any { it.isProtected }) {
                    val proposal = joined(olds, content).copy(status = MemoryStatus.PENDING)
                    memories.saveMemory(proposal)
                    log(proposal, MemoryAction.CREATED, null, content, null, runId)
                    for (old in olds) memories.saveMemory(old.copy(supersededById = proposal.id))
                    result = result.copy(waiting = result.waiting + 1)
                } else {
                    val kept = same ?: joined(olds, content)
                    if (same == null) {
                        memories.saveMemory(kept)
                        log(kept, MemoryAction.CREATED, null, content, null, runId)
                    }
                    giveWay(losers, kept, runId)
                    result = result.copy(applied = result.applied + 1)
                }
            }
            result
        }

    /** Looks neither new nor fresher than what it is made of, so no later run looks at it again for nothing. */
    private fun joined(olds: List<Memory>, content: String): Memory {
        val newest = olds.maxBy { it.updatedAt }
        return newest.copy(
            id = ids.newId(),
            content = content,
            importance = olds.maxOf { it.importance },
            pinned = false,
            supersededById = null,
            createdAt = olds.minOf { it.createdAt },
            lastUsedAt = olds.mapNotNull { it.lastUsedAt }.maxOrNull(),
            useCount = olds.maxOf { it.useCount }
        )
    }

    private suspend fun giveWay(olds: List<Memory>, to: Memory, runId: String) {
        for (old in olds) {
            memories.saveMemory(old.copy(status = MemoryStatus.ARCHIVED, supersededById = to.id))
            log(old, MemoryAction.DELETED, old.content, null, null, runId)
        }
    }

    /** The one that says [content] already; a protected one before others, then the newest. */
    private fun keeper(olds: List<Memory>, content: String): Memory? {
        val key = MemoryText.key(content)
        return olds.filter { MemoryText.key(it.content) == key }
            .maxWithOrNull(compareBy<Memory> { it.isProtected }.thenBy { it.updatedAt })
    }

    /**
     * Takes back what a run of tidying up changed, or only what [memoryId] replaced. What was joined is ACTIVE again
     * with its old date, and a statement the run wrote is deleted. A change stays if its memory has changed since;
     * returns how many did.
     */
    suspend fun undoRun(runId: String, memoryId: String? = null): Int = change {
        val made = changesOf(runId).filter { memoryId == null || it.memory.id == memoryId }
        made.count { change ->
            val now = change.memory
            val asWritten =
                now.updatedAt == change.replaced.maxOf { it.updatedAt } &&
                    now.pinned == change.replaced.any { it.pinned }
            val untouched = now.status == MemoryStatus.ACTIVE && (!change.written || asWritten)
            if (untouched) {
                for (old in change.replaced) {
                    memories.saveMemory(old.copy(status = MemoryStatus.ACTIVE, supersededById = null))
                    log(old, MemoryAction.RESTORED, null, old.content, null, runId)
                }
                if (change.written) {
                    withoutProposal(now)
                    memories.deleteMemory(now.id)
                }
            }
            !untouched
        }
    }

    /** One change of a run that still stands: [memory] took the place of [replaced]. [written]: by the run itself. */
    data class Change(val memory: Memory, val replaced: List<Memory>, val written: Boolean)

    suspend fun changesOf(runId: String): List<Change> = changes(memories.eventsOfRun(runId), everything())

    /** What the run with these [events] changed, as far as it still stands. */
    fun changes(events: List<MemoryEvent>, memories: List<Memory>): List<Change> {
        val written = events.filter { it.action == MemoryAction.CREATED }.mapTo(HashSet()) { it.memoryId }
        val all = memories.associateBy { it.id }
        return events.filter { it.action == MemoryAction.DELETED }.map { it.memoryId }.distinct()
            .mapNotNull { all[it]?.takeIf(::gaveWay) }
            .groupBy { it.supersededById!! }
            .mapNotNull { (id, olds) -> all[id]?.let { Change(it, olds, id in written) } }
    }

    private suspend fun runOf(id: String) =
        memories.eventsFor(id).firstOrNull { it.action == MemoryAction.CREATED }?.runId

    /** The ACTIVE memories the proposal [id] would replace. */
    private suspend fun waitingFor(id: String) =
        memories.observeMemories(setOf(MemoryStatus.ACTIVE)).first().filter { it.supersededById == id }

    /** Takes the links to the proposal [id] away. Returns the memories that had one. */
    private suspend fun release(id: String): List<Memory> =
        waitingFor(id).map { old -> old.copy(supersededById = null).also { memories.saveMemory(it) } }

    /** Drops the proposal that waits for [m], which is about to change: **Keep** must not archive newer words. */
    private suspend fun withoutProposal(m: Memory): Memory {
        if (m.status != MemoryStatus.ACTIVE) return m
        val proposal = m.supersededById?.let { memories.getMemory(it) }
        if (proposal?.status == MemoryStatus.PENDING) {
            release(proposal.id)
            memories.deleteMemory(proposal.id)
        }
        return m.copy(supersededById = null)
    }

    /** Takes back the newest change of a memory. Older events cannot be undone. */
    suspend fun undo(event: MemoryEvent) = change {
        val m = memories.getMemory(event.memoryId) ?: return@change
        if (memories.eventsFor(m.id).lastOrNull()?.id != event.id) return@change
        when (event.action) {
            MemoryAction.CREATED -> {
                release(m.id)
                memories.saveMemory(m.copy(status = MemoryStatus.REJECTED, updatedAt = clock.now()))
                log(m, MemoryAction.REJECTED, m.content, null, event.conversationId)
            }

            MemoryAction.UPDATED -> {
                val old = event.oldContent ?: return@change
                memories.saveMemory(withoutProposal(m).copy(content = old, updatedAt = clock.now()))
                log(m, MemoryAction.RESTORED, m.content, old, event.conversationId)
            }

            MemoryAction.DELETED -> {
                val again = m.copy(status = MemoryStatus.ACTIVE, supersededById = null, updatedAt = clock.now())
                memories.saveMemory(again)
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
        memories.saveMemory(
            withoutProposal(old)
                .copy(content = text, type = type, source = MemorySource.USER, updatedAt = clock.now())
        )
        log(old, MemoryAction.UPDATED, old.content, text, null)
    }

    suspend fun setPinned(id: String, pinned: Boolean) =
        change { memories.getMemory(id)?.let { memories.saveMemory(it.copy(pinned = pinned)) } ?: Unit }

    /** An archived memory that is used again stands for itself, whatever replaced it. */
    suspend fun setArchived(id: String, archived: Boolean) = change {
        val m = memories.getMemory(id) ?: return@change
        if (archived == (m.status == MemoryStatus.ARCHIVED)) return@change
        if (archived) {
            memories.saveMemory(withoutProposal(m).copy(status = MemoryStatus.ARCHIVED))
            log(m, MemoryAction.DELETED, m.content, null, null)
        } else {
            // With the run that archived it, so that the next one leaves it alone.
            val run = memories.eventsFor(id).lastOrNull()?.takeIf { it.action == MemoryAction.DELETED }?.runId
            memories.saveMemory(m.copy(status = MemoryStatus.ACTIVE, supersededById = null))
            log(m, MemoryAction.RESTORED, null, m.content, null, run)
        }
    }

    /**
     * Deletes for good, with its history. The archived memories it replaced go too, or the archive would keep what the
     * user wanted gone. Returns what [restore] needs to bring all of it back.
     */
    suspend fun delete(id: String): DeletedMemory? = change {
        val m = memories.getMemory(id)?.let { withoutProposal(it) } ?: return@change null
        val archived = everything().filter(::gaveWay).groupBy { it.supersededById }
        val gone = LinkedHashMap<String, Memory>()
        gone[m.id] = m
        var next = listOf(m)
        while (next.isNotEmpty()) {
            next = next.flatMap { archived[it.id].orEmpty() }.filter { gone.putIfAbsent(it.id, it) == null }
        }
        val events = gone.keys.flatMap { memories.eventsFor(it) }
        gone.keys.forEach { memories.deleteMemory(it) }
        DeletedMemory(gone.values.toList(), events)
    }

    suspend fun restore(deleted: DeletedMemory) = change {
        deleted.memories.forEach { memories.saveMemory(it) }
        deleted.events.forEach { memories.addEvent(it) }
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

    /** Tidies up soon, unless that is planned or under way already. */
    fun scheduleTidy()

    fun cancelAll()
}
