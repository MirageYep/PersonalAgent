package io.github.mirageyep.personalagent.domain.chat

import io.github.mirageyep.personalagent.core.common.ApplicationScope
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.core.common.cutText
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.ChatStart
import io.github.mirageyep.personalagent.domain.llm.CostCalculator
import io.github.mirageyep.personalagent.domain.llm.ErrorDetails
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.LlmGateway
import io.github.mirageyep.personalagent.domain.llm.LlmMessage
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.llm.LlmRole
import io.github.mirageyep.personalagent.domain.llm.MidChat
import io.github.mirageyep.personalagent.domain.llm.MidChatSupport
import io.github.mirageyep.personalagent.domain.llm.PromptCacheSupport
import io.github.mirageyep.personalagent.domain.llm.Redactor
import io.github.mirageyep.personalagent.domain.llm.ResolvedTarget
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.llm.ToolSupport
import io.github.mirageyep.personalagent.domain.llm.TurnSettings
import io.github.mirageyep.personalagent.domain.llm.WebSearchSupport
import io.github.mirageyep.personalagent.domain.llm.changes
import io.github.mirageyep.personalagent.domain.media.Attachment
import io.github.mirageyep.personalagent.domain.media.AttachmentStore
import io.github.mirageyep.personalagent.domain.media.TextFile
import io.github.mirageyep.personalagent.domain.memory.ChatMemory
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.CodingTools
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.EverydayTools
import io.github.mirageyep.personalagent.domain.model.Memory
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.model.Persona
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.TitleSource
import io.github.mirageyep.personalagent.domain.model.ToolCatalog
import io.github.mirageyep.personalagent.domain.model.ToolKind
import io.github.mirageyep.personalagent.domain.model.ToolPolicy
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus
import io.github.mirageyep.personalagent.domain.model.UsageEvent
import io.github.mirageyep.personalagent.domain.model.UsagePurpose
import io.github.mirageyep.personalagent.domain.notify.Notifier
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.ProfileRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.domain.repository.UsageRepository
import io.github.mirageyep.personalagent.domain.tools.AskReason
import io.github.mirageyep.personalagent.domain.tools.Prepared
import io.github.mirageyep.personalagent.domain.tools.ToolCallRequest
import io.github.mirageyep.personalagent.domain.tools.ToolContext
import io.github.mirageyep.personalagent.domain.tools.ToolDecision
import io.github.mirageyep.personalagent.domain.tools.ToolDetails
import io.github.mirageyep.personalagent.domain.tools.ToolExecutor
import io.github.mirageyep.personalagent.domain.tools.ToolOutcome
import io.github.mirageyep.personalagent.domain.tools.ToolPolicies
import io.github.mirageyep.personalagent.domain.tools.ToolScope
import io.github.mirageyep.personalagent.domain.tools.ToolTranscript
import io.github.mirageyep.personalagent.domain.tools.Unattended
import io.github.mirageyep.personalagent.domain.tools.WebContent
import io.github.mirageyep.personalagent.domain.tools.Workspace
import io.github.mirageyep.personalagent.domain.tools.shell.ShellReadiness
import io.github.mirageyep.personalagent.domain.tools.web.KnownUrls
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** Set for a reply nobody watches, a scheduled task's. [web]: it may search the web and open pages (PLAN §9.5.2). */
data class RunLimits(val web: Boolean)

/**
 * Runs replies (PLAN §3.4). Work happens in the application scope, so leaving the chat screen does not stop it.
 *
 * Each turn first stores an assistant placeholder; every later outcome (missing key, network failure, stop, success)
 * ends up on that message. At most one reply per conversation is generated at a time.
 */
@Singleton
class GenerationCoordinator
@Inject
constructor(
    private val conversations: ConversationRepository,
    private val settings: SettingsRepository,
    private val profile: ProfileRepository,
    private val usage: UsageRepository,
    private val resolver: TargetResolver,
    private val gateway: LlmGateway,
    private val titles: TitleGenerator,
    private val summaries: ThreadSummarizer,
    private val attachments: AttachmentStore,
    private val memory: ChatMemory,
    private val tools: ToolExecutor,
    private val notifier: Notifier,
    private val startup: StartupGate,
    private val clock: Clock,
    private val ids: IdGenerator,
    @param:ApplicationScope private val scope: CoroutineScope
) {
    /** The newest reply of a conversation in this process. */
    private class Running(val messageId: String, val questionId: String?, val job: Job)

    private val lock = Mutex()
    private val jobs = HashMap<String, Running>()

    private val _live = MutableStateFlow<Map<String, Message>>(emptyMap())

    /**
     * Latest reply per conversation, updated about every 50 ms while streaming. The final version stays until the
     * next reply starts, so a screen can show it until the database catches up.
     */
    val live: StateFlow<Map<String, Message>> = _live.asStateFlow()

    private val _windowStart = MutableStateFlow<Map<String, String>>(emptyMap())

    /** Per conversation, the first message that still fit the model in the last request, when older ones were cut. */
    val windowStart: StateFlow<Map<String, String>> = _windowStart.asStateFlow()

    private val _toolActivity = MutableStateFlow<Map<String, ToolActivity>>(emptyMap())

    /** Per conversation, the tool call that waits for approval or runs right now. */
    val toolActivity: StateFlow<Map<String, ToolActivity>> = _toolActivity.asStateFlow()

    /** The conversations whose reply is being written or runs a tool; one that waits for the user is not at work. */
    val working: Flow<Set<String>> =
        combine(_live, _toolActivity) { replies, activity ->
            replies.filterValues { it.status == MessageStatus.STREAMING }.keys
                .filterTo(HashSet()) { activity[it]?.state != ToolActivity.State.WAITING }
        }.distinctUntilChanged()

    /** Held while the journal is summed up. */
    private val folding = Mutex()

    @Volatile
    private var fold: Job? = null

    /** When summing up a chat failed last. */
    private val foldFailedAt = ConcurrentHashMap<String, Long>()

    private val approvals = ConcurrentHashMap<String, CompletableDeferred<ApprovalDecision>>()

    /** How the chats began that a provider may still have in its cache (PLAN §9.6.7). */
    private val openings = ChatOpenings()

    private data class Turn(val parentId: String, val discardId: String? = null)

    /**
     * Creates a conversation from its first message and starts the reply. Returns the conversation id. Without
     * [personaId] or [incognito] the defaults from the settings apply.
     */
    suspend fun startConversation(
        text: String,
        images: List<Attachment> = emptyList(),
        personaId: String? = null,
        incognito: Boolean? = null,
        files: List<TextFile> = emptyList(),
        /** A model ref for this thread only; null follows the persona and the settings. */
        modelRef: String? = null,
        effort: ReasoningEffort? = null,
        /** Coding tools; null follows the persona. */
        toolsEnabled: Boolean? = null,
        /** A name chosen by the user; null names the chat after its first exchange. */
        title: String? = null,
        /** The scheduled task that sends [text]. */
        taskId: String? = null,
        limits: RunLimits? = null
    ): String = withContext(NonCancellable) {
        val s = settings.settings.first()
        val now = clock.now()
        val chosenPersona = personaId ?: resolver.defaultPersona(s)?.id
        val conversation =
            Conversation(
                id = ids.newId(),
                title = title ?: TitleGenerator.fallback(text).ifEmpty { files.firstOrNull()?.name },
                titleSource = if (title != null) TitleSource.USER else TitleSource.AUTO,
                personaId = chosenPersona,
                modelOverrideRef = modelRef,
                effortOverride = effort,
                activeLeafId = null,
                pinned = false,
                archived = false,
                incognito = incognito ?: s.incognitoDefault,
                memoryCursorMessageId = null,
                createdAt = now,
                updatedAt = now,
                lastMessageAt = now,
                // A persona such as Coder starts its threads with coding tools on.
                toolsEnabled = toolsEnabled ?: (resolver.persona(chosenPersona, s)?.toolsEnabled == true),
                taskId = taskId
            )
        conversations.saveConversation(conversation)
        ask(conversation.id, text, images, files, taskId, limits)
        conversation.id
    }

    /** Adds a user message to the active branch and starts the reply. False when a reply is already running. */
    suspend fun send(
        conversationId: String,
        text: String,
        images: List<Attachment> = emptyList(),
        files: List<TextFile> = emptyList()
    ): Boolean = ask(conversationId, text, images, files, null, null) != null

    /**
     * Sends [text] for a scheduled task in a chat that exists, the journal. The run sees nothing else of that chat.
     * Returns the id of the message, or null when a reply is already running.
     */
    suspend fun sendTask(
        conversationId: String,
        text: String,
        files: List<TextFile>,
        taskId: String,
        limits: RunLimits
    ): String? = ask(conversationId, text, emptyList(), files, taskId, limits)

    /** A request as far as it is known before the images are read. */
    private class Plan(
        /** The first entry that fits. */
        val first: Int,
        val memories: List<Memory>,
        val system: String,
        val head: String,
        val budgetText: String
    )

    /** What a chat that goes on as it began has to say further down. [texts]: by the id of the persona. */
    private class Said(
        val opening: ChatOpenings.Opening,
        private val now: ChatOpenings.Choice,
        /** The persona in the system prompt. */
        val start: Persona?,
        private val texts: Map<String?, String>
    ) {
        val settings = settings(opening.start)

        /** Counted like the system prompt. */
        val notices = texts.filterKeys { it != opening.start.personaId }.values.joinToString("")

        private fun settings(choice: ChatOpenings.Choice) = TurnSettings(choice.level, texts.getValue(choice.personaId))

        /** Gives each question the settings of the answer that follows it, the last one those of now. */
        fun settle(sent: List<Pair<Message, LlmMessage>>, answerTo: Map<String, String>): List<LlmMessage> {
            val last = sent.lastOrNull { it.first.role == MessageRole.USER }?.first?.id
            return sent.map { (m, llm) ->
                if (m.role != MessageRole.USER) return@map llm
                val choice = if (m.id == last) now else answerTo[m.id]?.let(opening.answers::get)
                if (choice == null) llm else llm.copy(settings = settings(choice))
            }
        }
    }

    /** The id of the message, or null when nothing was sent. */
    private suspend fun ask(
        conversationId: String,
        text: String,
        images: List<Attachment>,
        files: List<TextFile>,
        /** The scheduled task that sends [text], in place of the user. */
        taskId: String?,
        limits: RunLimits?
    ): String? {
        if (text.isBlank() && images.isEmpty() && files.isEmpty()) return null
        val id = ids.newId()
        val begun = begin(conversationId, limits) { conversation, all ->
            conversations.saveMessage(
                Message(
                    id = id,
                    conversationId = conversationId,
                    parentId = ThreadPath.compute(all, conversation.activeLeafId).lastOrNull()?.id,
                    seq = conversations.nextSeq(conversationId),
                    role = MessageRole.USER,
                    status = MessageStatus.COMPLETE,
                    createdAt = clock.now(),
                    parts = userParts(id, text, images, files),
                    taskId = taskId
                )
            )
            Turn(parentId = id)
        }
        return id.takeIf { begun }
    }

    private fun userParts(
        messageId: String,
        text: String,
        images: List<Attachment>,
        files: List<TextFile>
    ): List<MessagePart> {
        val pictures =
            images.mapIndexed { i, it ->
                MessagePart(
                    ids.newId(),
                    messageId,
                    i,
                    PartType.IMAGE,
                    mimeType = it.mimeType,
                    localPath = it.path,
                    width = it.width,
                    height = it.height
                )
            }
        val attached =
            files.mapIndexed { i, it ->
                MessagePart(
                    ids.newId(),
                    messageId,
                    pictures.size + i,
                    PartType.FILE,
                    text = it.text,
                    mimeType = it.mimeType,
                    fileName = it.name
                )
            }
        val before = pictures + attached
        if (text.isBlank()) return before
        return before + MessagePart(ids.newId(), messageId, before.size, PartType.TEXT, text.trim())
    }

    /** Asks again with a changed question. The old question and its replies stay as another variant. */
    suspend fun edit(conversationId: String, messageId: String, text: String): Boolean =
        begin(conversationId) { _, all ->
            val old = all.firstOrNull { it.id == messageId && it.role == MessageRole.USER } ?: return@begin null
            if (text.isBlank() && old.images().isEmpty() && old.files().isEmpty()) return@begin null
            val id = ids.newId()
            conversations.saveMessage(
                Message(
                    id = id,
                    conversationId = conversationId,
                    parentId = old.parentId,
                    seq = conversations.nextSeq(conversationId),
                    role = MessageRole.USER,
                    status = MessageStatus.COMPLETE,
                    createdAt = clock.now(),
                    parts = userParts(id, text, old.images(), old.files())
                )
            )
            Turn(parentId = id)
        }

    /**
     * Answers the same user message again, for any reply in the thread. The old reply stays as a sibling variant,
     * except a failed one without any text or tool work, which is replaced.
     */
    suspend fun retry(conversationId: String, messageId: String, limits: RunLimits? = null): Boolean =
        begin(conversationId, limits) { _, all ->
            val message = all.firstOrNull { it.id == messageId && it.role == MessageRole.ASSISTANT }
            message?.parentId?.let { parent ->
                val empty = message.text().isBlank() && !ToolTranscript.hasToolParts(message)
                Turn(parent, discardId = messageId.takeIf { empty })
            }
        }

    /**
     * Goes on with a paused, stopped, interrupted or failed reply that used tools ([canContinue]): a step that broke
     * off is dropped, open calls are asked about again, then the model is called. The same message grows.
     */
    suspend fun continueReply(conversationId: String, messageId: String): Boolean {
        startup.await()
        return withContext(NonCancellable) {
            lock.withLock {
                if (!awaitIdle(conversationId)) return@withLock false
                val conversation = conversations.getConversation(conversationId) ?: return@withLock false
                val message =
                    conversations.observeMessages(conversationId).first().firstOrNull { it.id == messageId }
                        ?: return@withLock false
                if (conversation.activeLeafId != messageId) return@withLock false
                val resumed =
                    message.copy(
                        status = MessageStatus.STREAMING,
                        errorCode = null,
                        errorMessage = null,
                        completedAt = null,
                        parts = finishedParts(message) ?: return@withLock false
                    )
                conversations.saveMessage(resumed)
                _live.update { it + (conversationId to resumed) }
                jobs[conversationId] =
                    Running(messageId, message.parentId, scope.launch { Reply(resumed, resumed = true).run() })
                true
            }
        }
    }

    /** Answers the approval card of [callId]. False when nothing waits for it. */
    fun decide(conversationId: String, callId: String, decision: ApprovalDecision): Boolean =
        approvals[approvalKey(conversationId, callId)]?.complete(decision) == true

    /** Stops the running reply, keeping what has arrived. With [to], only a reply to that message. */
    suspend fun stop(conversationId: String, to: String? = null) {
        running(conversationId, to)?.job?.cancel()
    }

    /**
     * Waits until the newest reply of this process has ended, and returns it as it was saved. Null when there is none,
     * or it or its chat is gone. With [to] it is the newest reply to that message, also when the chat has gone on.
     */
    suspend fun awaitReply(conversationId: String, to: String? = null): Message? {
        val running = running(conversationId, to)
        if (running == null && to == null) return null
        running?.job?.join()
        if (conversations.getConversation(conversationId) == null) return null
        val all = conversations.observeMessages(conversationId).first()
        return if (running != null) all.firstOrNull { it.id == running.messageId } else ThreadPath.newestReply(all, to)
    }

    private suspend fun running(conversationId: String, to: String?): Running? =
        lock.withLock { jobs[conversationId] }?.takeIf { to == null || it.questionId == to }

    /**
     * Sums up older entries of the journal, when it has become long (PLAN §9.5.3). A long backlog takes several calls,
     * each of which is saved. [chat] answered last, and has [room] tokens for messages.
     */
    private suspend fun foldJournal(conversationId: String, chat: ResolvedTarget, room: Int) {
        if (!folding.tryLock()) return
        try {
            fold = currentCoroutineContext().job
            if (foldFailedAt[conversationId]?.let { clock.now() - it < FOLD_AGAIN_MS } == true) return
            var until: String? = null
            while (true) {
                if (!settings.settings.first().isJournal(conversationId)) return
                val now = conversations.getConversation(conversationId) ?: return
                val path = ThreadPath.compute(conversations.observeMessages(conversationId).first(), now.activeLeafId)
                val entries =
                    if (until == null) {
                        SummaryCut.toFold(path, now.summaryThroughId, room)
                    } else {
                        // The user may have gone to another branch meanwhile.
                        if (path.none { it.id == until }) return
                        val rest = SummaryCut.after(path, now.summaryThroughId)
                        rest.take(rest.indexOfFirst { it.id == until } + 1)
                    }
                if (entries.isEmpty()) return
                until = entries.last().id
                // A summary of another branch says nothing about this one.
                val before = now.summary.takeIf { path.any { it.id == now.summaryThroughId } }
                val new = summaries.fold(chat, before, entries)
                if (new == null) {
                    foldFailedAt[conversationId] = clock.now()
                    return
                }
                foldFailedAt.remove(conversationId)
                if (!saveFold(now, new)) return
            }
        } finally {
            fold = null
            folding.unlock()
        }
    }

    /** False when the user has changed the summary meanwhile, or deleted what the new one covers. */
    private suspend fun saveFold(before: Conversation, new: ThreadSummarizer.Fold): Boolean =
        withContext(NonCancellable) {
            lock.withLock {
                val now = conversations.getConversation(before.id)
                val same = now?.summary == before.summary && now?.summaryThroughId == before.summaryThroughId
                val there = conversations.observeMessages(before.id).first().any { it.id == new.throughId }
                if (now == null || !same || !there) return@withLock false
                conversations.updateConversation(before.id) {
                    it.copy(summary = new.text, summaryThroughId = new.throughId)
                }
                true
            }
        }

    /** The user's correction. Empty means that the model knows nothing of those entries. */
    suspend fun correctSummary(conversationId: String, text: String) = lock.withLock {
        conversations.updateConversation(conversationId) {
            if (it.summaryThroughId == null) it else it.copy(summary = cutText(text.trim(), ThreadSummarizer.MAX_CHARS))
        }
    }

    /** Stops every running reply and waits until the last of them has been saved. */
    suspend fun stopAll() {
        val running = lock.withLock { jobs.values.map { it.job } }
        running.forEach { it.cancel() }
        running.forEach { it.join() }
        fold?.cancelAndJoin()
        openings.clear()
        _live.value = emptyMap()
        _toolActivity.value = emptyMap()
    }

    /** Shows another variant of a message, with its newest continuation. False while a reply is running. */
    suspend fun showVariant(conversationId: String, siblingId: String): Boolean = whenIdle(conversationId) { _, all ->
        if (all.none { it.id == siblingId }) return@whenIdle false
        val leaf = ThreadPath.switchVariant(all, siblingId)
        conversations.updateConversation(conversationId) { it.copy(activeLeafId = leaf) }
        true
    }

    /** Deletes a message and everything below it, with their images. False while a reply is running. */
    suspend fun deleteMessage(conversationId: String, messageId: String): Boolean =
        whenIdle(conversationId) { conversation, all ->
            if (all.none { it.id == messageId }) return@whenIdle false
            // Another variant at the same place is a better next view than a question without an answer.
            val sibling = ThreadPath.siblings(all, messageId).lastOrNull { it.id != messageId }?.id
            val leaf =
                ThreadPath.activeLeafAfterDeletion(all, messageId, conversation.activeLeafId).let { after ->
                    if (after == conversation.activeLeafId || sibling == null) {
                        after
                    } else {
                        ThreadPath.leafFrom(all, sibling)
                    }
                }
            val before = conversations.attachmentPaths(conversationId)
            val gone = ThreadPath.descendants(all, messageId)
            conversations.updateConversation(conversationId) {
                // Nothing deleted stays in a summary.
                val summed = it.summaryThroughId?.takeIf { id -> id !in gone }
                it.copy(
                    activeLeafId = leaf,
                    memoryCursorMessageId = cursorWithout(gone, all, it.memoryCursorMessageId),
                    summary = it.summary.takeIf { summed != null },
                    summaryThroughId = summed
                )
            }
            conversations.deleteMessage(messageId)
            // An edited question shares its images with the original, so only delete what nobody uses now.
            attachments.delete(before - conversations.attachmentPaths(conversationId))
            true
        }

    /** Keeps the place up to which the app has learned when that message is deleted. */
    private fun cursorWithout(gone: Set<String>, all: List<Message>, cursor: String?): String? {
        if (cursor == null || cursor !in gone) return cursor
        val seq = all.firstOrNull { it.id == cursor }?.seq ?: return null
        return all.filter { it.id !in gone && it.seq < seq }.maxByOrNull { it.seq }?.id
    }

    private suspend fun whenIdle(conversationId: String, block: suspend (Conversation, List<Message>) -> Boolean) =
        withContext(NonCancellable) {
            lock.withLock {
                if (!awaitIdle(conversationId)) return@withLock false
                val conversation = conversations.getConversation(conversationId) ?: return@withLock false
                block(conversation, conversations.observeMessages(conversationId).first())
            }
        }

    /** False when a reply is streaming. A stopped or finished one may still be saving, which is waited for. */
    private suspend fun awaitIdle(conversationId: String): Boolean {
        val job = jobs[conversationId]?.job ?: return true
        if (job.isActive && _live.value[conversationId]?.status == MessageStatus.STREAMING) return false
        job.join()
        return true
    }

    private suspend fun begin(
        conversationId: String,
        limits: RunLimits? = null,
        prepare: suspend (Conversation, List<Message>) -> Turn?
    ) = withContext(NonCancellable) {
        lock.withLock {
            if (!awaitIdle(conversationId)) return@withLock false
            val conversation = conversations.getConversation(conversationId) ?: return@withLock false
            val all = conversations.observeMessages(conversationId).first()
            val turn = prepare(conversation, all) ?: return@withLock false
            val now = clock.now()
            val placeholder =
                Message(
                    id = ids.newId(),
                    conversationId = conversationId,
                    parentId = turn.parentId,
                    seq = conversations.nextSeq(conversationId),
                    role = MessageRole.ASSISTANT,
                    status = MessageStatus.STREAMING,
                    personaIdSnapshot = conversation.personaId,
                    createdAt = now
                )
            conversations.saveMessage(placeholder)
            _live.update { it + (conversationId to placeholder) }
            conversations.updateConversation(conversationId) {
                it.copy(activeLeafId = placeholder.id, lastMessageAt = now, updatedAt = now, archived = false)
            }
            turn.discardId?.let { conversations.deleteMessage(it) }
            jobs[conversationId] =
                Running(placeholder.id, turn.parentId, scope.launch { Reply(placeholder, limits = limits).run() })
            true
        }
    }

    /**
     * One running reply. It takes one or more steps (model calls); between steps the tool calls the model asked for are
     * run, after approval when their policy asks (PLAN §9.2.5). Every call gets exactly one result.
     *
     * With [limits] nobody watches: it only reads, never waits for an approval and is not learned from (PLAN §9.5.2).
     */
    private inner class Reply(
        private val placeholder: Message,
        private val resumed: Boolean = false,
        private val limits: RunLimits? = null
    ) {
        private val conversationId = placeholder.conversationId
        private val startedAt = clock.now()
        private val received = ResponseAccumulator(placeholder.id, ids)

        /** [placeholder] plus the provider and model, once they are known. */
        private var base = placeholder
        private var chat: ChatTarget? = null
        private var userText = ""
        private var firstExchange = false
        private var finished = false
        private var cost: Double? = if (resumed) placeholder.costUsd else null
        private var steps = 0

        private var template: ChatRequest? = null

        /** What this chat's record says once the provider begins to answer; null where nothing is recorded. */
        private var opening: ChatOpenings.Opening? = null
        private var history: List<LlmMessage> = emptyList()
        private var budgetText = ""

        /** Stands before the first message, in place of the entries that were summed up. */
        private var earlier = ""

        /** The window to plan with (smaller while OpenAI's web search is offered). */
        private var contextWindow: Int? = null
        private var toolContext: ToolContext? = null

        /** Decides about tools in place of the user; null while the user is there. */
        private var unattended: Unattended? = null
        private val purpose = if (limits != null) UsagePurpose.TASK else UsagePurpose.CHAT

        /** Tools or web search are offered, or it is Gemini: thinking and provider blocks go back (PLAN §9.3.10). */
        private var replay = false
        private var pauses = 0
        private var path: List<Message> = emptyList()
        private var threadTitle: String? = null
        private val grants = HashSet<String>()
        private var maxSteps = AppSettings().toolMaxSteps

        init {
            if (resumed) received.seed(placeholder.parts, placeholder.usage)
        }

        suspend fun run() {
            try {
                prepare()
                val target = checkNotNull(chat).target
                coroutineScope {
                    val ticker = launch { publishWhileStreaming() }
                    loop(target)
                    ticker.cancel()
                }
                finish(MessageStatus.COMPLETE)
            } catch (e: CancellationException) {
                finish(MessageStatus.CANCELLED)
                throw e
            } catch (e: LlmError) {
                finish(MessageStatus.ERROR, e)
            } catch (e: Exception) {
                finish(MessageStatus.ERROR, LlmError.Unknown(ErrorDetails(providerMessage = e.message), e))
            }
        }

        private suspend fun loop(target: ResolvedTarget) {
            // A continued reply first answers the calls it left open.
            if (received.unansweredCalls().isNotEmpty() && !runCalls()) return
            while (true) {
                steps++
                val sentAt = clock.now()
                gateway.stream(target, request(), purpose).collect {
                    if (it is StreamEvent.Started) recordOpening(target, sentAt)
                    received.add(it, clock.now())
                }
                recordStep()
                // A long turn paused by the provider resumes with nothing added (PLAN §9.3.10).
                if (received.stopReason == StopReason.PAUSED && pauses < MAX_PAUSES && steps < maxSteps) {
                    pauses++
                    continue
                }
                if (received.unansweredCalls().isEmpty()) return
                if (!runCalls()) return
                // Paused; Continue starts a fresh budget.
                if (steps >= maxSteps) return
            }
        }

        /** A request that was refused or never arrived changes nothing, so this waits for the answer to begin. */
        private fun recordOpening(target: ResolvedTarget, sentAt: Long) {
            opening?.let { openings.put(conversationId, target.model.id, it.copy(sentAt = sentAt)) }
        }

        /** Runs the open calls in order. False when the reply must stop here (tools off, Termux unreachable). */
        private suspend fun runCalls(): Boolean {
            val calls = received.unansweredCalls()
            val context = toolContext
            if (context == null) {
                calls.forEach { put(it, ToolOutcome.error(TOOLS_OFF)) }
                persist(snapshot())
                return false
            }
            val current = settings.settings.first()
            var declined = false
            for (call in calls) {
                if (declined) {
                    put(call, ToolOutcome(ToolRunStatus.SKIPPED, SKIPPED))
                    continue
                }
                val policy = ToolCatalog.policy(current, call.name)
                val alone = unattended
                val known =
                    when {
                        call.name != EverydayTools.WEB_FETCH -> emptySet()

                        alone != null && policy != ToolPolicy.AUTO -> alone.asked

                        // Addresses found so far, also in this reply's results (PLAN §9.3.4).
                        else -> KnownUrls.of(path, received.parts())
                    }
                val prepared = tools.prepare(call, context.copy(knownUrls = known))
                if (prepared is Prepared.Invalid) {
                    val cutOff =
                        received.stopReason == StopReason.MAX_TOKENS && "not valid JSON" in prepared.outcome.content
                    val outcome = if (cutOff) ToolOutcome(ToolRunStatus.NOT_RUN, CUT_OFF) else prepared.outcome
                    put(call, outcome)
                    persist(snapshot())
                    if (outcome.details.failure != null) return false
                    continue
                }
                val ready = prepared as Prepared.Ready
                val gate =
                    alone?.gate(call.name, policy, ready.askReason) ?: ToolPolicies.gate(
                        policy,
                        call.name in grants,
                        ToolCatalog.kind(call.name) ?: ToolKind.RUN,
                        webInContext = WebContent.inMessages(path) || WebContent.inParts(received.parts()),
                        forced = ready.askReason
                    )
                when (gate.decision) {
                    ToolDecision.BLOCKED -> {
                        put(call, ToolOutcome.error(TOOL_OFF))
                        continue
                    }

                    ToolDecision.ASK -> {
                        if (alone != null) {
                            put(call, ToolOutcome(ToolRunStatus.NOT_RUN, Unattended.NOBODY_HERE))
                            persist(snapshot())
                            continue
                        }
                        when (awaitApproval(call, ready, gate.reason, current.approvalNotifications)) {
                            ApprovalDecision.DENY -> {
                                put(call, ToolOutcome(ToolRunStatus.DENIED, DENIED))
                                declined = true
                                persist(snapshot())
                                continue
                            }

                            // A call that asks for a reason is allowed once: the reason may come up again.
                            ApprovalDecision.ALLOW_IN_THREAD -> if (gate.reason == null) grant(call.name)

                            ApprovalDecision.ALLOW_ONCE -> Unit
                        }
                    }

                    ToolDecision.RUN -> Unit
                }
                if (execute(call, ready).details.failure != null) return false
            }
            return true
        }

        private suspend fun awaitApproval(
            call: ToolCallRequest,
            ready: Prepared.Ready,
            reason: AskReason?,
            notify: Boolean
        ): ApprovalDecision {
            val answer = CompletableDeferred<ApprovalDecision>()
            val key = approvalKey(conversationId, call.callId)
            approvals[key] = answer
            // A Stop can come at any of these steps.
            try {
                showActivity(call, ready, ToolActivity.State.WAITING, reason)
                persist(snapshot())
                // Shown only while Cupcake is in the background (PLAN §9.3.8).
                if (notify) notifier.approvalWaiting(conversationId, call.callId, threadTitle, ready.preview)
                return answer.await()
            } finally {
                approvals.remove(key)
                _toolActivity.update { it - conversationId }
                notifier.approvalEnded(conversationId)
            }
        }

        private suspend fun execute(call: ToolCallRequest, ready: Prepared.Ready): ToolOutcome {
            received.putResult(call, ToolRunStatus.RUNNING, "")
            showActivity(call, ready, ToolActivity.State.RUNNING)
            persist(snapshot())
            val outcome =
                try {
                    ready.job.execute()
                } catch (e: CancellationException) {
                    withContext(NonCancellable) {
                        put(call, ready.job.stop())
                        persist(snapshot())
                    }
                    throw e
                } catch (e: Exception) {
                    ToolOutcome.error("the tool failed: ${e.message.orEmpty().take(MAX_ERROR_CHARS)}")
                } finally {
                    _toolActivity.update { it - conversationId }
                }
            put(call, outcome)
            persist(snapshot())
            return outcome
        }

        private fun showActivity(
            call: ToolCallRequest,
            ready: Prepared.Ready,
            state: ToolActivity.State,
            reason: AskReason? = null
        ) {
            val activity =
                ToolActivity(
                    placeholder.id,
                    call.callId,
                    call.name,
                    ready.kind,
                    state,
                    ready.preview,
                    clock.now(),
                    reason
                )
            _toolActivity.update { it + (conversationId to activity) }
        }

        private fun put(call: ToolCallRequest, outcome: ToolOutcome) {
            val details = outcome.details.takeIf { it != ToolDetails() }?.let { detailsJson.encodeToString(it) }
            received.putResult(call, outcome.status, outcome.content, details)
        }

        private suspend fun grant(name: String) {
            grants += name
            conversations.updateConversation(conversationId) { it.copy(toolGrants = (it.toolGrants + name).distinct()) }
        }

        private suspend fun prepare() {
            val conversation = conversations.getConversation(conversationId) ?: throw LlmError.NoModel()
            threadTitle = conversation.title
            val resolved = resolver.resolve(conversation)
            chat = resolved
            val model = resolved.target.model
            val s = settings.settings.first()
            maxSteps = s.toolMaxSteps
            grants += conversation.toolGrants
            val workspace = Workspace(s.termuxWorkspace, conversation.workspaceDir)
            path = ThreadPath.compute(conversations.observeMessages(conversationId).first(), placeholder.parentId)
            // A run in the journal does not see the journal (PLAN §9.5.3).
            if (limits != null) path = path.takeLast(1)
            val ownChat = conversation.taskId != null
            val known = memory.plan(conversation, resolved.persona, path)
            val about = profile.profile.first()
            val zone = PromptBuilder.zone(about)

            val alone = limits?.let { Unattended(it.web, KnownUrls.inText(path.lastOrNull()?.text().orEmpty())) }
            unattended = alone

            // PLAN §9.3.1. Termux is asked only when coding tools could be offered.
            val canUseTools = ToolSupport.canUseTools(resolved.target.provider.provider, model)
            val wantsCoding =
                conversation.toolsEnabled && canUseTools && alone == null &&
                    CodingTools.names.any { ToolCatalog.policy(s, it) != ToolPolicy.OFF }
            val scope =
                ToolScope(
                    coding = wantsCoding && tools.status().readiness == ShellReadiness.READY,
                    everyday = s.everydayTools && canUseTools,
                    notes = !conversation.incognito,
                    memory = known.learning
                )
            val offered =
                tools.specs(s, scope).filter { alone == null || alone.offers(it.name, ToolCatalog.policy(s, it.name)) }
            val coding = offered.any { it.name in CodingTools.kinds }
            toolContext =
                if (offered.isEmpty()) {
                    null
                } else {
                    ToolContext(
                        conversationId,
                        workspace,
                        s.toolTimeoutSec,
                        offered = offered.mapTo(HashSet()) { it.name },
                        replyMessageId = placeholder.id,
                        questionMessageId = placeholder.parentId,
                        zone = zone,
                        memoryReviewMode = s.memoryReviewMode,
                        webLocalAddresses = s.webFetchLocalNetwork
                    )
                }
            val active = toolContext != null
            val webSearch =
                WebSearchSupport.spec(resolved.target.provider.provider, model, s, zone).takeIf { limits?.web != false }
            // Gemini 3 and 4 think on every reply, and Google asks for every thought back (PLAN §9.4.21).
            val gemini = resolved.target.provider.provider.apiFormat == ApiFormat.GEMINI_INTERACTIONS
            replay = active || webSearch != null || gemini
            contextWindow = WebSearchSupport.contextWindow(resolved.target.provider.provider, model, webSearch)
            base =
                placeholder.copy(
                    memoryIdsUsed = known.all.map { it.id },
                    providerId = model.providerId,
                    modelRef = model.id,
                    modelIdSnapshot = model.modelId,
                    providerNameSnapshot = resolved.target.provider.provider.name,
                    personaIdSnapshot = resolved.persona?.id
                )
            _live.update { it + (conversationId to snapshot()) }

            memory.markUsed(known.added)

            userText = path.lastOrNull()?.text().orEmpty()
            firstExchange = path.size == 1 && !resumed && limits == null

            val locale = Locale.getDefault().toLanguageTag()

            fun system(persona: Persona?, memories: List<Memory>) = PromptBuilder.system(
                PromptContext(
                    persona,
                    about,
                    zone,
                    locale,
                    conversation.incognito,
                    memories,
                    known.learning,
                    workspace.takeIf { coding },
                    everydayTools = offered.any { it.name in EverydayTools.names },
                    rememberTool = offered.any { it.name == EverydayTools.REMEMBER }
                )
            )
            // A reply with tool parts becomes several messages; a cut never starts inside one (it starts at a user
            // turn).
            val sent = SummaryCut.after(path, conversation.summaryThroughId)
            val folded = path.take(path.size - sent.size)
            earlier =
                conversation.summary?.takeIf { folded.isNotEmpty() && it.isNotBlank() }
                    ?.let { ThreadSummarizer.block(it, folded.last().createdAt, zone) }.orEmpty()
            val entries =
                (if (ownChat) sent else shortRuns(sent)).filter {
                    it.text().isNotBlank() || it.images().isNotEmpty() || it.files().isNotEmpty() ||
                        ToolTranscript.needsTranscript(it)
                }
                    .flatMap { m ->
                        when {
                            m.role == MessageRole.USER -> listOf(
                                m to userMessage(
                                    m,
                                    PromptBuilder.userTurn(
                                        PromptBuilder.withFiles(m.text(), m.files()),
                                        m.createdAt,
                                        zone,
                                        known.turns[m.id].orEmpty(),
                                        scheduled = m.taskId != null,
                                        past = !ownChat && m.id != path.last().id
                                    ),
                                    model
                                )
                            )

                            // With tools, every reply carries its thinking: DeepSeek requires each turn's reasoning
                            // back, and Anthropic's adapter keeps only the current turn's (PLAN §9.3.10).
                            replay || ToolTranscript.needsTranscript(m) ->
                                ToolTranscript.toLlmMessages(m.parts, replayThinking = replay, replayCalls = active)
                                    .map { m to it }

                            else -> listOf(m to LlmMessage.assistant(m.text()))
                        }
                    }
            val maxOutput = ContextWindowPlanner.maxOutputTokens(model, contextWindow)
            val specsText = offered.joinToString("") { it.name + it.description + it.parametersJson }
            // Chat replies only: titles, memory and tests never repeat a prompt (PLAN §9.4.4).
            val cache = PromptCacheSupport.spec(resolved.target.provider.provider, s)

            /** What is sent with [persona] in the system prompt and [notices] further down. Changes nothing. */
            fun build(persona: Persona?, notices: String): Plan {
                val first =
                    ContextWindowPlanner.firstIncluded(
                        entries.map { it.second },
                        // An upper bound: memories of cut turns move to the system prompt.
                        system(persona, known.all) + specsText + earlier + notices,
                        contextWindow,
                        maxOutput,
                        modelId = model.modelId
                    )
                val cut =
                    (folded + entries.take(first).map { it.first }).flatMap { known.turns[it.id].orEmpty() }
                        .distinctBy { it.id }
                val memories = known.system + cut
                val text = system(persona, memories)
                val head =
                    ChatOpenings.hash(
                        model.modelId,
                        model.capabilities.toString(),
                        text,
                        offered.toString(),
                        webSearch.toString(),
                        earlier,
                        entries.getOrNull(first)?.first?.id.orEmpty()
                    )
                return Plan(first, memories, text, head, text + specsText + earlier + notices)
            }

            // A new level or persona is said at the question where it begins, if the chat so far may still be in the
            // provider's cache. Otherwise the request begins with those of now (PLAN §9.6.7).
            val support =
                if (limits == null) MidChat.support(resolved.target.provider.provider, model, cache) else null
            val now = support?.let { choice(resolved.persona, resolved.effort ?: it.defaultLevel) }
            val said = if (support != null && now != null) said(support, now, resolved.persona, s) else null
            val goingOn =
                said?.let { build(it.start, it.notices) }?.takeIf { it.head == said.opening.head }
            val plan = goingOn ?: build(resolved.persona, "")
            val before = said.takeIf { goingOn != null }
            opening =
                now?.let {
                    val begun = before?.opening ?: ChatOpenings.Opening(plan.head, resolved.effort, it, emptyMap(), 0)
                    begun.copy(answers = begun.answers + (placeholder.id to it))
                }

            // A run says nothing about what the user's own messages take along.
            if (limits == null || ownChat) {
                _windowStart.update {
                    if (plan.first > 0) {
                        it + (conversationId to entries[plan.first].first.id)
                    } else {
                        it - conversationId
                    }
                }
            }
            val messages = loadImages(entries.drop(plan.first))
            val answerTo =
                path.mapNotNull { m -> m.parentId?.takeIf { m.role == MessageRole.ASSISTANT }?.let { it to m.id } }
            history = mergeSameRole(before?.settle(messages, answerTo.toMap()) ?: messages.map { it.second })
            val start =
                before?.let { ChatStart(it.settings, system(resolved.persona, plan.memories), resolved.effort) }
                    ?.takeIf { start -> start.changes(history.map { it.settings }).any { it != null } }
            // Nothing new: the same bytes as ever.
            if (start == null) history = history.map { if (it.settings == null) it else it.copy(settings = null) }
            budgetText = plan.budgetText
            template =
                ChatRequest(
                    modelId = model.modelId,
                    system = plan.system,
                    messages = history,
                    maxOutputTokens = maxOutput,
                    temperature = model.defaults.temperature.takeIf { model.capabilities.temperature },
                    reasoningEffort = if (before != null) before.opening.effort else resolved.effort,
                    includeThinking = s.showThinking && model.defaults.showThinking,
                    tools = offered,
                    // Tool loops need it (DEC-014); Anthropic gets only the current turn's (PLAN §9.3.10). Plain chat
                    // leaves it out, so edits, trimming and persona changes do not invalidate it (DEC-008), except
                    // on Gemini.
                    replayThinking = replay,
                    webSearch = webSearch,
                    cache = cache,
                    start = start
                )
        }

        private fun choice(persona: Persona?, level: ReasoningEffort) =
            ChatOpenings.Choice(persona?.id, ChatOpenings.hash(PromptBuilder.personaNotice(persona)), level)

        /**
         * What has to be said in this chat to go on as it began. Null when it begins anew: nothing is known of its
         * beginning, a change cannot be said, or a persona of it was edited or deleted.
         */
        private suspend fun said(
            support: MidChatSupport,
            now: ChatOpenings.Choice,
            persona: Persona?,
            settings: AppSettings
        ): Said? {
            val model = checkNotNull(chat).target.model
            val answers = path.filter { it.role == MessageRole.ASSISTANT }.map { it.id }
            val opening =
                openings.of(conversationId, model.id)
                    ?.takeIf { it.goesOn(now, answers, placeholder.id.takeIf { resumed }, support, clock.now()) }
                    ?: return null
            val choices = (opening.choices(answers) + opening.start + now).distinct()
            val personas = choices.map { it.personaId }.distinct().associateWith { resolver.persona(it, settings) }
            if (choices.any { choice(personas[it.personaId], it.level) != it }) return null
            val first = personas[opening.start.personaId]
            // No memory goes to a persona that must not have any.
            if (first?.usesMemory != persona?.usesMemory) return null
            return Said(opening, now, first, personas.mapValues { PromptBuilder.personaNotice(it.value) })
        }

        /**
         * What tasks sent and found between the user's messages, in short: no files, and only the text of the answer.
         * One without an answer is left out. The question to answer stays whole.
         */
        private fun shortRuns(path: List<Message>): List<Message> {
            val runs = path.dropLast(1).filter { it.taskId != null }.mapTo(HashSet()) { it.id }
            if (runs.isEmpty()) return path
            val answers = path.filter { it.parentId in runs }.associate { it.parentId to it.answer() }
            return path.mapNotNull { m ->
                val answer = answers[
                    if (m.id in
                        runs
                    ) {
                        m.id
                    } else {
                        m.parentId?.takeIf { it in runs } ?: return@mapNotNull m
                    }
                ]
                val text = if (m.id in runs) m.text() else answer
                if (answer.isNullOrBlank() || text == null) return@mapNotNull null
                m.copy(parts = listOf(MessagePart("${m.id}-short", m.id, 0, PartType.TEXT, text)))
            }
        }

        /** The history plus this reply so far. The current turn is never cut; old tool output is dropped if needed. */
        private fun request(): ChatRequest {
            val request = checkNotNull(template)
            val current =
                ToolTranscript.toLlmMessages(
                    received.parts(),
                    replayThinking = replay,
                    replayCalls = toolContext != null,
                    // Paused content goes back unchanged, open search included.
                    keepOpenServerCalls = true
                )
            if (current.isEmpty()) return request.copy(messages = withEarlier(history))
            val messages = history + current
            val first =
                ContextWindowPlanner.firstIncluded(
                    messages,
                    budgetText,
                    contextWindow,
                    request.maxOutputTokens,
                    keepFrom = history.lastIndex.coerceAtLeast(0),
                    modelId = request.modelId
                )
            val budget = ContextWindowPlanner.budget(budgetText, contextWindow, request.maxOutputTokens)
            return request.copy(
                messages = withEarlier(compactToolResults(messages.drop(first), budget, request.modelId))
            )
        }

        /** After the window's cut, so that a small window never drops the summary. */
        private fun withEarlier(messages: List<LlmMessage>): List<LlmMessage> {
            val i = messages.indexOfFirst { it.role == LlmRole.USER }
            if (earlier.isEmpty() || i < 0) return messages
            val parts = messages[i].parts
            val images = parts.filter { it !is LlmPart.Text }
            val text = parts.filterIsInstance<LlmPart.Text>().joinToString("\n\n") { it.text }
            return messages.toMutableList()
                .also { it[i] = messages[i].copy(parts = images + LlmPart.Text(earlier + text)) }
        }

        /** Images as empty parts, which are enough to plan the window; [loadImages] fills in the ones that are sent. */
        private fun userMessage(m: Message, text: String, model: ModelConfig): LlmMessage {
            val images = m.images()
            if (images.isEmpty()) return LlmMessage.user(text)
            if (!model.capabilities.vision) return LlmMessage.user(PromptBuilder.imagesOmitted(images.size) + text)
            return LlmMessage(LlmRole.USER, images.map { LlmPart.Image(it.mimeType, "") } + LlmPart.Text(text))
        }

        private suspend fun loadImages(history: List<Pair<Message, LlmMessage>>): List<Pair<Message, LlmMessage>> {
            var budget = MAX_IMAGES
            return history.asReversed().map { (m, llm) ->
                if (llm.parts.none { it is LlmPart.Image }) return@map m to llm
                val loaded =
                    m.images().mapNotNull { image ->
                        if (budget == 0) return@mapNotNull null
                        attachments.readBase64(image.path)?.let {
                            budget--
                            LlmPart.Image(image.mimeType, it)
                        }
                    }
                val missing = m.images().size - loaded.size
                val text = llm.parts.filterIsInstance<LlmPart.Text>().single().text
                val note = if (missing > 0) PromptBuilder.imagesOmitted(missing) else ""
                m to llm.copy(parts = loaded + LlmPart.Text(note + text))
            }.asReversed()
        }

        private suspend fun publishWhileStreaming() {
            var published = 0
            var saved = 0
            var tick = 0
            while (true) {
                delay(UI_INTERVAL_MS)
                tick++
                val version = received.version
                if (version != published) {
                    published = version
                    _live.update { it + (conversationId to snapshot()) }
                }
                if (tick % DB_EVERY_TICKS == 0 && version != saved) {
                    saved = version
                    persist(snapshot())
                }
            }
        }

        private fun snapshot() = base.copy(
            parts = received.parts(),
            ttftMs = received.firstTextAt?.let { it - startedAt } ?: base.ttftMs,
            usage = received.usage,
            costUsd = cost
        )

        /** Usage of the step that just ended: one usage event per step, also without counts, and the thread's totals. */
        private suspend fun recordStep() {
            val tokens = received.finishStep() ?: return
            val target = chat?.target ?: return
            val stepCost =
                CostCalculator.cost(
                    tokens,
                    target.model.pricing,
                    WebSearchSupport.pricePerSearch(target.provider.provider),
                    PromptCacheSupport.priceRule(target.provider.provider)
                )
            if (stepCost != null) cost = (cost ?: 0.0) + stepCost
            usage.record(
                UsageEvent(
                    id = ids.newId(),
                    at = clock.now(),
                    purpose = purpose,
                    providerId = target.provider.provider.id,
                    modelIdSnapshot = target.model.modelId,
                    conversationId = conversationId,
                    usage = tokens,
                    costUsd = stepCost
                )
            )
            conversations.updateConversation(conversationId) {
                it.copy(
                    totalInTokens = it.totalInTokens + (tokens.inputTokens ?: 0),
                    totalOutTokens = it.totalOutTokens + (tokens.outputTokens ?: 0),
                    totalCostUsd = it.totalCostUsd + (stepCost ?: 0.0)
                )
            }
        }

        /** Runs once, to the end, even when the job was cancelled. */
        private suspend fun finish(status: MessageStatus, error: LlmError? = null) = withContext(NonCancellable) {
            if (finished) return@withContext
            finished = true
            // A step cut short by Stop or an error still used tokens.
            recordStep()
            val now = clock.now()
            val target = chat?.target
            val message =
                snapshot().copy(
                    status = status,
                    completedAt = now,
                    durationMs = (if (resumed) placeholder.durationMs ?: 0 else 0) + (now - startedAt),
                    stopReason = received.stopReason,
                    errorCode = error?.code,
                    errorMessage = error?.details?.providerMessage?.let { Redactor.redact(it).take(MAX_ERROR_CHARS) }
                )
            persist(message)
            _live.update { it + (conversationId to message) }
            _toolActivity.update { it - conversationId }
            conversations.updateConversation(conversationId) { it.copy(lastMessageAt = now, updatedAt = now) }
            // What a task asked for and found is not something the user said. It is passed over when their next words
            // are read, and those from before the run are still read.
            if (limits == null) memory.afterReply(conversationId, message.id)
            val reply = message.text()
            if (status == MessageStatus.COMPLETE && limits == null && target != null) {
                val maxOutput = ContextWindowPlanner.maxOutputTokens(target.model, contextWindow)
                val room = ContextWindowPlanner.budget(budgetText, contextWindow, maxOutput)
                scope.launch { foldJournal(conversationId, target, room) }
            }
            if (status == MessageStatus.COMPLETE && firstExchange && target != null && reply.isNotBlank()) {
                scope.launch { titles.generate(conversationId, target, userText, reply) }
            }
        }

        /**
         * Saving fails when the provider, model or whole conversation was deleted while the reply streamed (foreign
         * keys). Keep the text without the links when possible; otherwise there is nothing left to save to.
         */
        private suspend fun persist(message: Message) {
            for (candidate in listOf(message, message.copy(providerId = null, modelRef = null))) {
                try {
                    return conversations.saveMessage(candidate)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    continue
                }
            }
        }
    }

    companion object {
        const val UI_INTERVAL_MS = 50L
        const val DB_INTERVAL_MS = 300L

        /** After summing up failed, how long until a later reply tries it again. */
        const val FOLD_AGAIN_MS = 60 * 60_000L
        private const val DB_EVERY_TICKS = (DB_INTERVAL_MS / UI_INTERVAL_MS).toInt()
        private const val MAX_ERROR_CHARS = 500

        /** Newest images win; more would make requests slow and expensive. */
        const val MAX_IMAGES = 20

        /** Provider pauses (`pause_turn`) one reply may resume. */
        const val MAX_PAUSES = 5

        const val TOOLS_OFF = "tools are off in this thread, so this call was not run."
        const val TOOL_OFF = "this tool is turned off by the user."
        const val SKIPPED = "Skipped: the user declined an earlier call in this step."
        const val DENIED = "The user declined this call. Do not retry it; ask the user how to proceed."
        const val CUT_OFF =
            "Not run: the arguments were cut off at the output limit. Use smaller steps, for example edit_file " +
                "instead of rewriting a whole file."
        const val OUTPUT_REMOVED = "[Output removed to save space. Run the tool again if you need it.]"

        private val detailsJson = Json { explicitNulls = false }

        private fun approvalKey(conversationId: String, callId: String) = "$conversationId/$callId"

        /** Whether [continueReply] can go on with this reply, instead of starting over and running its tools again. */
        fun canContinue(message: Message): Boolean = finishedParts(message) != null

        /**
         * The parts a reply goes on from; null when it has to start over. Text and thinking after the last tool call
         * or result belong to a step that broke off, and the model writes that step again. After an error this
         * includes calls without a result: their arguments may be cut off.
         */
        private fun finishedParts(message: Message): List<MessagePart>? {
            if (message.role != MessageRole.ASSISTANT) return null
            val parts = message.parts.sortedBy { it.idx }
            val lastTool = parts.indexOfLast { it.type == PartType.TOOL_CALL || it.type == PartType.TOOL_RESULT }
            val end =
                when (message.status) {
                    // Paused at the step limit or by a tool that cannot run; anything else has its answer.
                    MessageStatus.COMPLETE -> lastTool.takeIf { it == parts.lastIndex } ?: -1

                    MessageStatus.CANCELLED, MessageStatus.INTERRUPTED -> lastTool

                    MessageStatus.ERROR -> parts.indexOfLast { it.type == PartType.TOOL_RESULT }

                    MessageStatus.PENDING, MessageStatus.STREAMING -> -1
                }
            return parts.take(end + 1).ifEmpty { null }
        }

        /**
         * When the current turn alone does not fit, the oldest tool results in it are replaced by a short note. The
         * last two steps are always kept whole.
         */
        internal fun compactToolResults(
            messages: List<LlmMessage>,
            budget: Int,
            modelId: String? = null
        ): List<LlmMessage> {
            var total = messages.sumOf { ContextWindowPlanner.estimate(it, modelId) }
            if (total <= budget) return messages
            val out = messages.toMutableList()
            val toolTurns = out.indices.filter { out[it].role == LlmRole.TOOL }.dropLast(2)
            for (i in toolTurns) {
                if (total <= budget) break
                val before = ContextWindowPlanner.estimate(out[i])
                out[i] =
                    LlmMessage(
                        LlmRole.TOOL,
                        out[i].parts.map { p ->
                            if (p is LlmPart.ToolResult) p.copy(content = OUTPUT_REMOVED) else p
                        }
                    )
                total -= before - ContextWindowPlanner.estimate(out[i])
            }
            return out
        }

        private fun LlmMessage.isPlain() = parts.all { it is LlmPart.Text || it is LlmPart.Image }

        /** Failed replies leave user messages back to back; some local chat templates reject that. */
        private fun mergeSameRole(messages: List<LlmMessage>): List<LlmMessage> {
            val out = ArrayList<LlmMessage>()
            for (m in messages) {
                val last = out.lastOrNull()
                if (last != null && last.role == m.role && m.role != LlmRole.TOOL && last.isPlain() && m.isPlain()) {
                    val text = (last.parts + m.parts).filterIsInstance<LlmPart.Text>().joinToString("\n\n") { it.text }
                    val rest = (last.parts + m.parts).filter { it !is LlmPart.Text }
                    out[out.lastIndex] =
                        last.copy(parts = rest + LlmPart.Text(text), settings = m.settings ?: last.settings)
                } else {
                    out += m
                }
            }
            return out
        }
    }
}

/**
 * The visible answer (or question) text, without thinking: adjacent text parts (the blocks of one cited answer) are joined as they are, text parts with other
 * parts between them by a blank line.
 */
fun Message.text(): String = parts.text()

fun List<MessagePart>.text(): String {
    val sb = StringBuilder()
    var textSeen = false
    var previousWasText = false
    for (part in this) {
        if (part.type == PartType.TEXT) {
            if (textSeen && !previousWasText) sb.append("\n\n")
            sb.append(part.text.orEmpty())
            textSeen = true
            previousWasText = true
        } else {
            previousWasText = false
        }
    }
    return sb.toString()
}

/** Text files attached to a user message, in order. */
fun Message.files(): List<TextFile> = parts.filter { it.type == PartType.FILE && it.text != null }.sortedBy { it.idx }
    .map { TextFile(it.fileName ?: "file", it.mimeType ?: "text/plain", it.text!!) }

/** Images attached to a message. */
fun Message.images(): List<Attachment> = parts.filter { it.type == PartType.IMAGE && it.localPath != null }
    .map { Attachment(it.localPath!!, it.mimeType ?: "image/jpeg", it.width ?: 0, it.height ?: 0) }

private val TOOL_PARTS =
    setOf(PartType.TOOL_CALL, PartType.TOOL_RESULT, PartType.SERVER_TOOL_CALL, PartType.SERVER_TOOL_RESULT)

/** What a reply says after its last tool, because before it only says what it is going to do. */
fun Message.answer(): String {
    val sorted = parts.sortedBy { it.idx }
    val last = sorted.drop(sorted.indexOfLast { it.type in TOOL_PARTS } + 1)
    return copy(parts = last).text().ifBlank { text() }
}
