package io.github.mirageyep.personalagent.domain.schedule

import io.github.mirageyep.personalagent.domain.chat.GenerationCoordinator
import io.github.mirageyep.personalagent.domain.chat.RunLimits
import io.github.mirageyep.personalagent.domain.chat.StartupGate
import io.github.mirageyep.personalagent.domain.chat.ThreadPath
import io.github.mirageyep.personalagent.domain.chat.answer
import io.github.mirageyep.personalagent.domain.journal.Journal
import io.github.mirageyep.personalagent.domain.media.TextFile
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.ScheduledTask
import io.github.mirageyep.personalagent.domain.model.TaskResult
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** How one attempt of a run ended. */
data class RunEnd(
    val result: TaskResult,
    /** Null when no chat was made, or the user deleted it. */
    val chatId: String? = null,
    /** The answer, for a notification; null for an incognito chat. */
    val text: String? = null,
    /** Null when it is not known. */
    val costUsd: Double? = null,
    /** Another attempt may go better. */
    val again: Boolean = false,
    /** Its prompt, when that is in the journal, so that the chat opens there. */
    val messageId: String? = null
)

/**
 * Sends the prompt of a [ScheduledTask] and waits for the reply (PLAN §9.5.2). Nothing is sent before Android leaves
 * Cupcake its network, and the reply only reads, because nobody watches it ([RunLimits]).
 */
@Singleton
class TaskRunner
@Inject
constructor(
    private val work: BackgroundWork,
    private val startup: StartupGate,
    private val coordinator: GenerationCoordinator,
    private val conversations: ConversationRepository,
    private val week: WeekDigest,
    private val journal: Journal
) {
    /** What [run] tells, in this order. When it is cancelled, nothing more comes. */
    interface Events {
        /** Android leaves Cupcake its network. */
        fun up()

        /** The chat for it: a new one, or the journal, where it may still have to wait. */
        fun opens(chatId: String)

        /** Its prompt was sent, and the reply is being written. */
        suspend fun sent(chatId: String, promptId: String)

        /** Called while the network is still kept, because Android may freeze the process right after. */
        suspend fun ended(end: RunEnd)
    }

    /** Runs that start by themselves go one after another. */
    private val turn = Mutex()

    /**
     * One attempt: a new prompt, or once more the one with [promptId] in [chatId]. One that the user starts [byHand]
     * does not wait for other runs.
     */
    suspend fun run(task: ScheduledTask, chatId: String?, byHand: Boolean, events: Events, promptId: String? = null) {
        val kept =
            work.keep(task.id) {
                events.up()
                // The reply of a process that died is marked as interrupted first.
                startup.await()
                val attempt = Attempt(task, events)
                events.ended(
                    if (byHand) attempt.run(chatId, promptId) else turn.withLock { attempt.run(chatId, promptId) }
                )
            }
        if (!kept) events.ended(RunEnd(TaskResult.REFUSED, again = true))
    }

    private inner class Attempt(private val task: ScheduledTask, private val events: Events) {
        private val limits = RunLimits(web = !task.withWeek)

        suspend fun run(chatId: String?, promptId: String?): RunEnd {
            currentCoroutineContext().ensureActive()
            return if (chatId == null) anew() else again(chatId, promptId)
        }

        private suspend fun anew(): RunEnd {
            // Without a word from the user there is no week to talk about, so nothing is sent.
            val files = if (task.withWeek) listOf(week.file() ?: return RunEnd(TaskResult.SKIPPED)) else emptyList()
            // It is off or its chat is gone: a chat of its own.
            val journal = if (task.inJournal) journal.state.first().chat?.id else null
            if (journal != null) return inJournal(journal, files)
            val id =
                coordinator.startConversation(
                    task.prompt,
                    personaId = task.personaId,
                    files = files,
                    modelRef = task.modelRef,
                    effort = task.effort,
                    toolsEnabled = false,
                    title = task.name,
                    taskId = task.id,
                    limits = limits
                )
            events.opens(id)
            val prompt = prompt(id) ?: return RunEnd(TaskResult.STOPPED)
            events.sent(id, prompt)
            return watch(id, prompt)
        }

        private suspend fun inJournal(journal: String, files: List<TextFile>): RunEnd {
            events.opens(journal)
            repeat(TRIES) {
                if (!untilFree(journal)) return busy(journal)
                val prompt = coordinator.sendTask(journal, task.prompt, files, task.id, limits)
                if (prompt != null) {
                    events.sent(journal, prompt)
                    return watch(journal, prompt)
                }
                // The user was faster, or the chat has just been deleted.
                if (conversations.getConversation(journal) == null) return RunEnd(TaskResult.STOPPED)
            }
            return busy(journal)
        }

        private fun busy(journal: String) = RunEnd(TaskResult.FAILED, journal, again = true)

        /** Goes on after an attempt that failed or whose process died, without hiding what came since. */
        private suspend fun again(chatId: String, promptId: String?): RunEnd {
            repeat(TRIES) {
                val chat = conversations.getConversation(chatId) ?: return RunEnd(TaskResult.STOPPED, chatId)
                val own = chat.taskId != null
                if (!own && !untilFree(chatId)) return busy(chatId)
                val all = conversations.observeMessages(chatId).first()
                val prompt = promptId ?: prompt(chatId)
                val reply =
                    prompt?.let { ThreadPath.newestReply(all, it) } ?: return RunEnd(TaskResult.STOPPED, chatId)
                when (reply.status) {
                    // The process died just after the answer had come.
                    MessageStatus.COMPLETE -> return end(chatId, prompt, reply)

                    MessageStatus.ERROR, MessageStatus.INTERRUPTED -> Unit

                    // Stopped by the user, or being written again for them.
                    else -> return RunEnd(TaskResult.STOPPED, chatId)
                }
                val current = conversations.getConversation(chatId)?.activeLeafId
                if (ThreadPath.compute(all, current).lastOrNull()?.id == reply.id) {
                    if (coordinator.retry(chatId, reply.id, limits)) return watch(chatId, prompt)
                } else {
                    // Another version of the reply would take the place of what the user wrote after it.
                    return if (own) RunEnd(TaskResult.STOPPED, chatId) else anew()
                }
                if (own) return RunEnd(TaskResult.STOPPED, chatId)
            }
            return busy(chatId)
        }
    }

    /** The task's message in a chat of its own. */
    private suspend fun prompt(chatId: String): String? =
        conversations.observeMessages(chatId).first().firstOrNull { it.taskId != null }?.id

    /** Waits for a reply of the user's that is being written or needs an approval. False when that takes too long. */
    private suspend fun untilFree(chatId: String): Boolean = withTimeoutOrNull(BUSY_MS) {
        coordinator.live.first { it[chatId]?.status != MessageStatus.STREAMING }
    } != null

    private suspend fun watch(chatId: String, promptId: String): RunEnd {
        var reply: Message? = null
        val inTime =
            try {
                withTimeoutOrNull(LIMIT_MS) {
                    reply = coordinator.awaitReply(chatId, promptId)
                    true
                } == true
            } catch (e: CancellationException) {
                // The task was deleted, and its run ends with it.
                withContext(NonCancellable) { stop(chatId, promptId) }
                throw e
            }
        if (inTime) return end(chatId, promptId, reply)
        val late = end(chatId, promptId, stop(chatId, promptId))
        return if (late.result == TaskResult.STOPPED) late.copy(result = TaskResult.FAILED) else late
    }

    /** The reply with what had arrived. */
    private suspend fun stop(chatId: String, promptId: String): Message? {
        coordinator.stop(chatId, promptId)
        return coordinator.awaitReply(chatId, promptId)
    }

    private suspend fun end(chatId: String, promptId: String, reply: Message?): RunEnd {
        val chat = conversations.getConversation(chatId)
        if (chat == null || reply == null) return RunEnd(TaskResult.STOPPED)
        val inJournal = chat.taskId == null
        // That of a chat of its own contains the attempts before, also those that left no reply.
        val spent =
            if (inJournal) {
                conversations.observeMessages(chatId).first().filter { it.parentId == promptId }
                    .sumOf { it.costUsd ?: 0.0 }
            } else {
                chat.totalCostUsd
            }
        val cost = spent.takeIf { reply.costUsd != null }
        val end = RunEnd(TaskResult.STOPPED, chatId, costUsd = cost, messageId = promptId.takeIf { inJournal })
        return when (reply.status) {
            MessageStatus.COMPLETE -> {
                val text = reply.answer()
                val result = if (text.isBlank()) TaskResult.FAILED else TaskResult.DONE
                end.copy(result = result, text = text.takeUnless { chat.incognito || it.isBlank() })
            }

            MessageStatus.CANCELLED -> end

            else -> end.copy(result = TaskResult.FAILED, again = reply.errorCode in PASSING_ERRORS)
        }
    }

    companion object {
        /** A run that takes longer is stopped. */
        const val LIMIT_MS = 20 * 60_000L

        /** How long a run waits for another reply in the journal. */
        const val BUSY_MS = 2 * 60_000L

        /** The user may write just when the journal is free. */
        private const val TRIES = 3

        /** Codes of `LlmError` that may be gone a little later. */
        private val PASSING_ERRORS =
            setOf("network", "connection_lost", "timeout", "rate_limited", "overloaded", "server_error")
    }
}
