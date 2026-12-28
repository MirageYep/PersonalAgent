package io.github.mirageyep.personalagent.domain.schedule

import io.github.mirageyep.personalagent.domain.chat.GenerationCoordinator
import io.github.mirageyep.personalagent.domain.chat.RunLimits
import io.github.mirageyep.personalagent.domain.chat.StartupGate
import io.github.mirageyep.personalagent.domain.chat.ThreadPath
import io.github.mirageyep.personalagent.domain.chat.text
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.PartType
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
    val again: Boolean = false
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
    private val week: WeekDigest
) {
    /** What [run] tells, in this order. When it is cancelled, nothing more comes. */
    interface Events {
        /** Android leaves Cupcake its network. */
        fun up()

        /** A new chat was made, and its reply is being written. */
        suspend fun chat(id: String)

        /** Called while the network is still kept, because Android may freeze the process right after. */
        suspend fun ended(end: RunEnd)
    }

    /** Runs that start by themselves go one after another. */
    private val turn = Mutex()

    /** One attempt: in a new chat, or once more in [chatId]. One that the user starts [byHand] does not wait. */
    suspend fun run(task: ScheduledTask, chatId: String?, byHand: Boolean, events: Events) {
        val kept =
            work.keep(task.id) {
                events.up()
                // The reply of a process that died is marked as interrupted first.
                startup.await()
                events.ended(
                    if (byHand) attempt(task, chatId, events) else turn.withLock { attempt(task, chatId, events) }
                )
            }
        if (!kept) events.ended(RunEnd(TaskResult.REFUSED, again = true))
    }

    private suspend fun attempt(task: ScheduledTask, earlier: String?, events: Events): RunEnd {
        currentCoroutineContext().ensureActive()
        val limits = RunLimits(web = !task.withWeek)
        if (earlier != null) return again(earlier, limits)
        // Without a word from the user there is no week to talk about, so nothing is sent.
        val files = if (task.withWeek) listOf(week.file() ?: return RunEnd(TaskResult.SKIPPED)) else emptyList()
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
        events.chat(id)
        return watch(id)
    }

    private suspend fun again(chatId: String, limits: RunLimits): RunEnd {
        val last = lastReply(chatId) ?: return RunEnd(TaskResult.STOPPED, chatId)
        return when (last.status) {
            MessageStatus.ERROR, MessageStatus.INTERRUPTED ->
                if (coordinator.retry(chatId, last.id, limits)) watch(chatId) else RunEnd(TaskResult.STOPPED, chatId)

            // The process died just after the answer had come.
            MessageStatus.COMPLETE -> end(chatId, last)

            // Stopped by the user, or being written again for them.
            else -> RunEnd(TaskResult.STOPPED, chatId)
        }
    }

    /** Null when the chat is gone or the user went on in it. */
    private suspend fun lastReply(chatId: String): Message? {
        val chat = conversations.getConversation(chatId) ?: return null
        val all = conversations.observeMessages(chatId).first()
        if (all.any { it.role == MessageRole.USER && it.taskId == null }) return null
        return ThreadPath.compute(all, chat.activeLeafId).lastOrNull()?.takeIf { it.role == MessageRole.ASSISTANT }
    }

    private suspend fun watch(chatId: String): RunEnd {
        var reply: Message? = null
        val inTime =
            try {
                withTimeoutOrNull(LIMIT_MS) {
                    reply = coordinator.awaitReply(chatId)
                    true
                } == true
            } catch (e: CancellationException) {
                // The task was deleted, and its run ends with it.
                withContext(NonCancellable) { stop(chatId) }
                throw e
            }
        if (inTime) return end(chatId, reply)
        val late = end(chatId, stop(chatId))
        return if (late.result == TaskResult.STOPPED) late.copy(result = TaskResult.FAILED) else late
    }

    /** The reply with what had arrived. */
    private suspend fun stop(chatId: String): Message? {
        coordinator.stop(chatId)
        return coordinator.awaitReply(chatId)
    }

    private suspend fun end(chatId: String, reply: Message?): RunEnd {
        val chat = conversations.getConversation(chatId)
        if (chat == null || reply == null) return RunEnd(TaskResult.STOPPED)
        // That of the chat contains the attempts before.
        val cost = chat.totalCostUsd.takeIf { reply.costUsd != null }
        return when (reply.status) {
            MessageStatus.COMPLETE -> {
                val text = answer(reply)
                val result = if (text.isBlank()) TaskResult.FAILED else TaskResult.DONE
                RunEnd(result, chatId, text.takeUnless { chat.incognito || it.isBlank() }, cost)
            }

            MessageStatus.CANCELLED -> RunEnd(TaskResult.STOPPED, chatId, costUsd = cost)

            else -> RunEnd(TaskResult.FAILED, chatId, costUsd = cost, again = reply.errorCode in PASSING_ERRORS)
        }
    }

    /** What the reply says after its last tool, because before it only says what it is going to do. */
    private fun answer(reply: Message): String {
        val parts = reply.parts.sortedBy { it.idx }
        val last = parts.drop(parts.indexOfLast { it.type in TOOL_PARTS } + 1)
        return reply.copy(parts = last).text().ifBlank { reply.text() }
    }

    companion object {
        /** A run that takes longer is stopped. */
        const val LIMIT_MS = 20 * 60_000L

        /** Codes of `LlmError` that may be gone a little later. */
        private val PASSING_ERRORS =
            setOf("network", "connection_lost", "timeout", "rate_limited", "overloaded", "server_error")

        private val TOOL_PARTS =
            setOf(
                PartType.TOOL_CALL,
                PartType.TOOL_RESULT,
                PartType.SERVER_TOOL_CALL,
                PartType.SERVER_TOOL_RESULT
            )
    }
}
