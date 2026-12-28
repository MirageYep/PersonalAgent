package io.github.mirageyep.personalagent.feature.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.common.DefaultDispatcher
import io.github.mirageyep.personalagent.domain.chat.ApprovalDecision
import io.github.mirageyep.personalagent.domain.chat.ChatDrafts
import io.github.mirageyep.personalagent.domain.chat.GenerationCoordinator
import io.github.mirageyep.personalagent.domain.chat.TargetSelection
import io.github.mirageyep.personalagent.domain.chat.ThreadPath
import io.github.mirageyep.personalagent.domain.chat.defaultFor
import io.github.mirageyep.personalagent.domain.chat.files
import io.github.mirageyep.personalagent.domain.chat.images
import io.github.mirageyep.personalagent.domain.chat.text
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.ToolSupport
import io.github.mirageyep.personalagent.domain.media.AttachmentStore
import io.github.mirageyep.personalagent.domain.media.TextFile
import io.github.mirageyep.personalagent.domain.media.TextFileReader
import io.github.mirageyep.personalagent.domain.memory.MemoryManager
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.CodingTools
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.Memory
import io.github.mirageyep.personalagent.domain.model.MemoryAction
import io.github.mirageyep.personalagent.domain.model.MemoryEvent
import io.github.mirageyep.personalagent.domain.model.MemoryStatus
import io.github.mirageyep.personalagent.domain.model.MemoryType
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.model.Persona
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.model.ToolCatalog
import io.github.mirageyep.personalagent.domain.model.ToolPolicy
import io.github.mirageyep.personalagent.domain.notify.Notifier
import io.github.mirageyep.personalagent.domain.reminders.RemindersManager
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.MemoryRepository
import io.github.mirageyep.personalagent.domain.repository.ModeRepository
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.PersonaRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.ReminderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.domain.repository.TaskRepository
import io.github.mirageyep.personalagent.domain.speech.Dictation
import io.github.mirageyep.personalagent.domain.threads.ThreadActions
import io.github.mirageyep.personalagent.domain.threads.ThreadMarkdown
import io.github.mirageyep.personalagent.domain.tools.ToolBlock
import io.github.mirageyep.personalagent.domain.tools.ToolExecutor
import io.github.mirageyep.personalagent.domain.tools.shell.ShellReadiness
import io.github.mirageyep.personalagent.domain.tools.shell.ShellStatus
import io.github.mirageyep.personalagent.feature.attachments.AttachmentDraft
import io.github.mirageyep.personalagent.feature.attachments.DraftFiles
import io.github.mirageyep.personalagent.feature.attachments.DraftImages
import io.github.mirageyep.personalagent.feature.attachments.FileDraft
import io.github.mirageyep.personalagent.feature.attachments.ImageUi
import io.github.mirageyep.personalagent.feature.attachments.toUi
import io.github.mirageyep.personalagent.feature.memory.MemoryUi
import io.github.mirageyep.personalagent.feature.memory.RememberedKind
import io.github.mirageyep.personalagent.feature.memory.RememberedUi
import io.github.mirageyep.personalagent.feature.modes.ModeUi
import io.github.mirageyep.personalagent.feature.modes.modeCatalog
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ChatMessageUi(
    val id: String,
    val fromUser: Boolean,
    val text: String,
    val status: MessageStatus = MessageStatus.COMPLETE,
    val thinking: String = "",
    /** Time until the answer started (or the reply ended without one). */
    val thinkingMs: Long? = null,
    val modelName: String? = null,
    val providerId: String? = null,
    val inputTokens: Int? = null,
    val outputTokens: Int? = null,
    val costUsd: Double? = null,
    /** Server-side web searches this reply made. */
    val webSearches: Int? = null,
    val stopReason: StopReason? = null,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val images: List<ImageUi> = emptyList(),
    /** The text files sent with a user message. */
    val files: List<TextFile> = emptyList(),
    /** The scheduled task that sent it, not the user. */
    val taskId: String? = null,
    /** Its name; null when the task is gone. */
    val taskName: String? = null,
    val variants: Variants = Variants(),
    /** Replies only. */
    val details: MessageDetails? = null,
    /** Memories that were sent along and still exist. */
    val usedMemories: List<MemoryUi> = emptyList(),
    /** What the app learned because of this exchange. */
    val remembered: List<RememberedUi> = emptyList(),
    /** Replies that used tools, in order; empty for plain replies. */
    val blocks: List<ReplyBlock> = emptyList(),
    val paused: PauseReason? = null,
    /** The reply can go on where it stopped ([GenerationCoordinator.continueReply]). */
    val canContinue: Boolean = false,
    /** Model calls this reply made. */
    val steps: Int = 1,
    /** A tool of this reply changed files or ran a command; regenerating does not undo that. */
    val changedThings: Boolean = false,
    /** Input tokens read from the prompt cache. */
    val cachedTokens: Int? = null,
    val sentAt: Long = 0,
    /** In the journal, on the first message of a day. */
    val day: LocalDate? = null
) {
    val streaming: Boolean get() = status == MessageStatus.STREAMING || status == MessageStatus.PENDING
}

/** Position among the alternatives for the same place in the thread. */
data class Variants(val index: Int = 0, val count: Int = 1, val previousId: String? = null, val nextId: String? = null)

data class MessageDetails(
    val createdAt: Long,
    val modelId: String? = null,
    val providerName: String? = null,
    val cacheReadTokens: Int? = null,
    val cacheWriteTokens: Int? = null,
    val reasoningTokens: Int? = null,
    val ttftMs: Long? = null,
    val durationMs: Long? = null,
    val cacheWrite1hTokens: Int? = null
)

/** What stands for the older entries of the journal. */
data class SummaryUi(
    val text: String,
    /** When the last message was written that it covers. */
    val through: Long,
    /** The first message that is sent whole. */
    val beforeId: String?
)

data class ChatUiState(
    val loading: Boolean = true,
    /** The conversation was deleted. */
    val missing: Boolean = false,
    val title: String = "",
    val pinned: Boolean = false,
    val incognito: Boolean = false,
    /** The message to open it at does not exist (any more). */
    val focusGone: Boolean = false,
    /** Could not be sent and belongs back into the composer. */
    val unsent: String? = null,
    /** The chat for all days, which shows dates and cannot be pinned. */
    val journal: Boolean = false,
    /** Set while the model gets a summary in place of older entries, also after the journal was switched off. */
    val summary: SummaryUi? = null,
    val persona: Persona? = null,
    val personas: List<Persona> = emptyList(),
    val modes: List<ModeUi> = emptyList(),
    /** The model that will answer next; null when none is usable. */
    val modelName: String? = null,
    /** Whether that model accepts images. */
    val vision: Boolean = false,
    val draftImages: DraftImages = DraftImages(),
    val draftFiles: DraftFiles = DraftFiles(),
    val messages: List<ChatMessageUi> = emptyList(),
    /** Older messages than this one were not sent with the last request. */
    val windowStartId: String? = null,
    val generating: Boolean = false,
    val showThinking: Boolean = true,
    val showUsage: Boolean = true,
    val enterToSend: Boolean = false,
    val textScale: Float = 1f,
    /** Coding tools are on in this thread. */
    val toolsOn: Boolean = false,
    /** Why they cannot be used right now, if they cannot. */
    val toolBlock: ToolBlock? = null,
    val termux: ShellStatus? = null,
    val workspaceRoot: String = AppSettings.DEFAULT_WORKSPACE,
    val workspaceDir: String? = null,
    /** Tools allowed without asking in this thread. */
    val toolGrants: List<String> = emptyList(),
    /** The reminders this chat set, by id. */
    val reminders: Map<String, Reminder> = emptyMap(),
    /** Cupcake may post notifications. */
    val notificationsOn: Boolean = true
)

@HiltViewModel(assistedFactory = ChatViewModel.Factory::class)
class ChatViewModel
@AssistedInject
constructor(
    @Assisted("conversation") private val conversationId: String,
    /** Message to show first, for example a search result. It may be on another branch. */
    @Assisted("focus") private val focusMessageId: String?,
    private val conversations: ConversationRepository,
    providers: ProviderRepository,
    models: ModelRepository,
    personas: PersonaRepository,
    private val modes: ModeRepository,
    private val settings: SettingsRepository,
    private val coordinator: GenerationCoordinator,
    private val threads: ThreadActions,
    private val attachments: AttachmentStore,
    textFiles: TextFileReader,
    memories: MemoryRepository,
    private val memory: MemoryManager,
    private val tools: ToolExecutor,
    reminderRows: ReminderRepository,
    private val reminders: RemindersManager,
    tasks: TaskRepository,
    private val notifier: Notifier,
    private val drafts: ChatDrafts,
    @DefaultDispatcher dispatcher: CoroutineDispatcher
) : ViewModel() {
    /** What was begun here and not sent. */
    val begunText: String get() = drafts.of(conversationId)

    fun keepDraft(text: String) = drafts.keep(conversationId, text)

    /** The last words, spoken while the chat was being left. */
    fun addToDraft(spoken: String) = keepDraft(begunText + Dictation.join(begunText, spoken, ""))

    @AssistedFactory
    interface Factory {
        fun create(
            @Assisted("conversation") conversationId: String,
            @Assisted("focus") focusMessageId: String?
        ): ChatViewModel
    }

    private data class Thread(
        val conversation: Conversation?,
        val path: List<Message> = emptyList(),
        val variants: Map<String, Variants> = emptyMap(),
        val memories: Map<String, Memory> = emptyMap(),
        /** Message id → what was learned there. */
        val remembered: Map<String, List<RememberedUi>> = emptyMap(),
        /** The message to show first was deleted. */
        val focusGone: Boolean = false
    )

    private val events = MutableStateFlow<List<MemoryEvent>>(emptyList())

    private val thread =
        combine(
            // Null at once when it is deleted, also from the list beside it.
            threads.observeChat(conversationId),
            conversations.observeMessages(conversationId),
            memories.observeMemories(MemoryStatus.entries.toSet()),
            memories.observeEvents(conversationId)
        ) { c, all, known, e ->
            if (c == null) return@combine Thread(null)
            val path = ThreadPath.compute(all, c.activeLeafId)
            val byId = known.associateBy { it.id }
            events.value = e
            val gone = focusMessageId != null && all.none { it.id == focusMessageId }
            Thread(c, path, variantsOf(all, path), byId, rememberedIn(path, byId, e), gone)
        }

    private val catalog = modeCatalog(modes, providers, models, personas)

    private val draft = AttachmentDraft(attachments, viewModelScope)
    private val fileDraft = FileDraft(textFiles, viewModelScope)

    private val termux = MutableStateFlow<ShellStatus?>(null)

    private val notificationsOn = MutableStateFlow(true)

    private val replies = combine(coordinator.live, coordinator.toolActivity, termux, ::Triple)

    private val chatReminders =
        combine(reminderRows.observeForConversation(conversationId), notificationsOn) { list, on ->
            list.associateBy { it.id } to on
        }

    private val taskNames = tasks.observeTasks().map { all -> all.associate { it.id to it.name } }

    private val chat =
        combine(thread, replies, coordinator.windowStart, catalog, settings.settings) {
                t,
                (live, activities, shell),
                window,
                c,
                s
            ->
            val conversation = t.conversation ?: return@combine ChatUiState(loading = false, missing = true)
            val reply = live[conversationId]
            val names = c.models.associate { it.id to it.displayName }
            val persona = c.personas.firstOrNull { it.id == conversation.personaId } ?: c.personas.defaultFor(s)
            val model = TargetSelection.pickModel(conversation.modelOverrideRef, persona, s, c.models, c.providers)
            val next =
                c.next(conversation.personaId, conversation.modelOverrideRef, conversation.effortOverride, s)
            val activity = activities[conversationId]
            ChatUiState(
                loading = false,
                title = conversation.title.orEmpty(),
                pinned = conversation.pinned,
                incognito = conversation.incognito,
                journal = s.isJournal(conversationId),
                focusGone = t.focusGone,
                summary = summaryOf(conversation, t.path),
                persona = persona,
                personas = c.personas,
                modes = c.rows(s, now = next),
                modelName = model?.displayName,
                vision = model?.capabilities?.vision == true,
                messages =
                    t.path.map { saved ->
                        // The database lags behind the stream; once it has the final version, it wins.
                        val stale = saved.status == MessageStatus.STREAMING || saved.status == MessageStatus.PENDING
                        val shown = if (stale && reply?.id == saved.id) reply else saved
                        shown.toUi(names, t.variants[saved.id] ?: Variants()).copy(
                            blocks = shown.toolBlocks(activity?.takeIf { it.messageId == saved.id }),
                            paused = shown.pauseReason(),
                            canContinue = shown.canContinue(),
                            steps = shown.stepCount(),
                            changedThings = shown.didChangeThings(),
                            usedMemories =
                                shown.memoryIdsUsed.mapNotNull { id ->
                                    t.memories[id]?.takeIf { it.status != MemoryStatus.REJECTED }
                                        ?.let { MemoryUi(id, it.content, it.type) }
                                },
                            remembered = t.remembered[saved.id].orEmpty()
                        )
                    },
                windowStartId = window[conversationId],
                generating = reply?.status == MessageStatus.STREAMING,
                showThinking = s.showThinking,
                showUsage = s.showUsage,
                enterToSend = s.enterToSend,
                textScale = s.textScale,
                toolsOn = conversation.toolsEnabled,
                toolBlock =
                    if (conversation.toolsEnabled) {
                        toolBlock(model, c.providers.firstOrNull { it.id == model?.providerId }, s, shell)
                    } else {
                        null
                    },
                termux = shell,
                workspaceRoot = s.termuxWorkspace,
                workspaceDir = conversation.workspaceDir,
                toolGrants = conversation.toolGrants
            )
        }.map { state -> if (state.journal) state.copy(messages = state.messages.withDays()) else state }
            .combine(chatReminders) { state, (byId, on) ->
                if (state.missing) state else state.copy(reminders = byId, notificationsOn = on)
            }.combine(taskNames) { state, names ->
                if (state.messages.none { it.taskId != null }) return@combine state
                state.copy(messages = state.messages.map { m -> m.taskId?.let { m.copy(taskName = names[it]) } ?: m })
            }.flowOn(dispatcher)

    private fun summaryOf(conversation: Conversation, path: List<Message>): SummaryUi? {
        val fold = path.indexOfFirst { it.id == conversation.summaryThroughId }
        if (fold < 0) return null
        return SummaryUi(conversation.summary.orEmpty(), path[fold].createdAt, path.getOrNull(fold + 1)?.id)
    }

    /** Marks the first message of each day of the phone's calendar. */
    private fun List<ChatMessageUi>.withDays(): List<ChatMessageUi> {
        val zone = ZoneId.systemDefault()
        var before: LocalDate? = null
        return map { m ->
            val day = Instant.ofEpochMilli(m.sentAt).atZone(zone).toLocalDate()
            if (day == before) m else m.copy(day = day).also { before = day }
        }
    }

    private fun toolBlock(model: ModelConfig?, provider: Provider?, s: AppSettings, shell: ShellStatus?): ToolBlock? =
        when {
            model == null || !ToolSupport.canUseTools(provider, model) -> ToolBlock.MODEL_HAS_NO_TOOLS

            CodingTools.names.all { ToolCatalog.policy(s, it) == ToolPolicy.OFF } -> ToolBlock.ALL_TOOLS_OFF

            else ->
                when (shell?.readiness) {
                    ShellReadiness.NOT_INSTALLED -> ToolBlock.TERMUX_NOT_INSTALLED
                    ShellReadiness.UNSUPPORTED_BUILD -> ToolBlock.TERMUX_UNSUPPORTED
                    ShellReadiness.TOO_OLD -> ToolBlock.TERMUX_TOO_OLD
                    ShellReadiness.NEEDS_PERMISSION -> ToolBlock.TERMUX_PERMISSION
                    ShellReadiness.READY, null -> null
                }
        }

    /** Termux may have been installed or allowed in the meantime; called when the screen resumes. */
    fun refreshTools() = viewModelScope.launch {
        termux.value = tools.status()
        notificationsOn.value = notifier.canNotify()
    }

    /** After the notification permission was asked for. */
    fun refreshNotifications() {
        notificationsOn.value = notifier.canNotify()
    }

    fun cancelReminder(id: String) = viewModelScope.launch { reminders.cancel(id) }

    fun setTools(on: Boolean) = viewModelScope.launch { threads.setTools(conversationId, on) }

    fun setWorkspaceDir(dir: String) = viewModelScope.launch { threads.setWorkspaceDir(conversationId, dir) }

    fun clearToolGrants() = viewModelScope.launch { threads.clearToolGrants(conversationId) }

    fun decide(callId: String, decision: ApprovalDecision) = coordinator.decide(conversationId, callId, decision)

    fun continueReply(messageId: String) = viewModelScope.launch {
        coordinator.continueReply(conversationId, messageId)
    }

    /** Text that was not sent, because a run of a task had just begun in this chat. It goes back into the composer. */
    private val unsent = MutableStateFlow<String?>(null)

    val state: StateFlow<ChatUiState> =
        combine(chat, draft.state, fileDraft.state, unsent) { c, images, files, text ->
            c.copy(draftImages = images, draftFiles = files, unsent = text)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChatUiState())

    init {
        if (focusMessageId != null) {
            viewModelScope.launch {
                val all = conversations.observeMessages(conversationId).first()
                val leaf = conversations.getConversation(conversationId)?.activeLeafId
                if (ThreadPath.compute(all, leaf).none { it.id == focusMessageId }) {
                    coordinator.showVariant(conversationId, focusMessageId)
                }
            }
        }
    }

    fun send(text: String) = viewModelScope.launch {
        val images = draft.take()
        val files = fileDraft.take()
        if (!coordinator.send(conversationId, text, images, files)) {
            draft.restore(images)
            fileDraft.restore(files)
            unsent.value = text.takeIf { it.isNotBlank() }
        }
    }

    fun correctSummary(text: String) = viewModelScope.launch { coordinator.correctSummary(conversationId, text) }

    fun takeUnsent() {
        unsent.value = null
    }

    fun addImages(uris: List<String>) = draft.add(uris)

    fun addFiles(uris: List<String>) = fileDraft.add(uris)

    fun removeFile(index: Int) = fileDraft.remove(index)

    fun removeImage(path: String) = draft.remove(path)

    fun edit(messageId: String, text: String) =
        viewModelScope.launch { coordinator.edit(conversationId, messageId, text) }

    fun showVariant(messageId: String) = viewModelScope.launch { coordinator.showVariant(conversationId, messageId) }

    fun deleteMessage(messageId: String) =
        viewModelScope.launch { coordinator.deleteMessage(conversationId, messageId) }

    fun rename(title: String) = viewModelScope.launch { threads.rename(conversationId, title) }

    /** Takes effect with the next message. */
    fun setPersona(id: String) = viewModelScope.launch { threads.setPersona(conversationId, id) }

    /**
     * Persona, model and effort from the next message on. Without a persona the chat gets today's default, as a new
     * one does, so a later default does not change its system prompt.
     */
    fun setMode(id: String) = viewModelScope.launch {
        val mode = modes.getMode(id) ?: return@launch
        val persona = mode.personaId ?: catalog.first().personas.defaultFor(settings.settings.first())?.id
        threads.setTarget(conversationId, persona, mode.modelRef, mode.effort)
    }

    fun setIncognito(on: Boolean) = viewModelScope.launch { threads.setIncognito(conversationId, on) }

    fun remember(messageId: String, text: String, type: MemoryType) =
        viewModelScope.launch { memory.add(text, type, conversationId, messageId) }

    fun undoMemory(eventId: String) = viewModelScope.launch {
        events.value.firstOrNull { it.id == eventId }?.let { memory.undo(it) }
    }

    fun keepMemory(id: String) = viewModelScope.launch { memory.approve(id) }

    fun discardMemory(id: String) = viewModelScope.launch { memory.reject(id) }

    fun setPinned(pinned: Boolean) = viewModelScope.launch { threads.setPinned(conversationId, pinned) }

    /** Confirmed by the user, so there is nothing to undo. */
    fun deleteThread() = threads.delete(conversationId, undoMs = 0)

    fun export(onReady: (fileName: String, text: String) -> Unit) = viewModelScope.launch {
        val text = threads.exportMarkdown(conversationId) ?: return@launch
        onReady(ThreadMarkdown.fileName(state.value.title) + ".md", text)
    }

    fun stop() = viewModelScope.launch { coordinator.stop(conversationId) }

    fun retry(messageId: String) = viewModelScope.launch { coordinator.retry(conversationId, messageId) }

    /**
     * The newest change of each memory that came from this thread, placed at the reply to the message it came from.
     * Changes that were undone or overtaken by later ones are left out.
     */
    private fun rememberedIn(
        path: List<Message>,
        memories: Map<String, Memory>,
        events: List<MemoryEvent>
    ): Map<String, List<RememberedUi>> {
        val out = LinkedHashMap<String, MutableList<RememberedUi>>()
        for (e in events.groupBy { it.memoryId }.values.map { it.last() }) {
            val m = memories[e.memoryId] ?: continue
            val kind =
                when {
                    e.action == MemoryAction.DELETED && m.status == MemoryStatus.ARCHIVED -> RememberedKind.FORGOTTEN
                    m.content != e.newContent -> continue
                    m.status == MemoryStatus.PENDING -> RememberedKind.TO_REVIEW
                    m.status != MemoryStatus.ACTIVE -> continue
                    e.action == MemoryAction.CREATED -> RememberedKind.NEW
                    e.action == MemoryAction.UPDATED -> RememberedKind.CHANGED
                    else -> continue
                }
            val source =
                path.indexOfFirst { it.id == m.sourceMessageId }.takeIf { it >= 0 && kind != RememberedKind.FORGOTTEN }
                    ?: path.indexOfLast { it.role == MessageRole.USER && it.createdAt <= e.at }
            val at = path.getOrNull(source) ?: continue
            val reply = path.getOrNull(source + 1)?.takeIf { it.role == MessageRole.ASSISTANT }
            val place = if (at.role == MessageRole.USER && reply != null) reply else at
            out.getOrPut(place.id) { ArrayList() } += RememberedUi(e.id, m.id, m.content, kind)
        }
        return out
    }

    private fun variantsOf(all: List<Message>, path: List<Message>): Map<String, Variants> {
        val byParent = all.groupBy { it.parentId }
        return path.mapNotNull { m ->
            val siblings = byParent[m.parentId].orEmpty().sortedWith(compareBy({ it.createdAt }, { it.seq }))
            if (siblings.size < 2) return@mapNotNull null
            val i = siblings.indexOfFirst { it.id == m.id }
            m.id to Variants(i, siblings.size, siblings.getOrNull(i - 1)?.id, siblings.getOrNull(i + 1)?.id)
        }.toMap()
    }

    private fun Message.toUi(modelNames: Map<String, String>, variants: Variants) = ChatMessageUi(
        id = id,
        fromUser = role == MessageRole.USER,
        text = text(),
        sentAt = createdAt,
        status = status,
        thinking =
            parts.filter { it.type == PartType.THINKING && !it.text.isNullOrBlank() }
                .joinToString("\n\n") { it.text.orEmpty() },
        thinkingMs = ttftMs ?: durationMs,
        modelName = modelRef?.let(modelNames::get) ?: modelIdSnapshot,
        providerId = providerId,
        inputTokens = usage?.inputTokens,
        outputTokens = usage?.outputTokens,
        costUsd = costUsd,
        webSearches = usage?.webSearchRequests?.takeIf { it > 0 },
        cachedTokens = usage?.cacheReadTokens?.takeIf { it > 0 },
        stopReason = stopReason,
        errorCode = errorCode,
        errorMessage = errorMessage,
        images = images().map { it.toUi(attachments) },
        files = files(),
        taskId = taskId,
        variants = variants,
        details =
            if (role == MessageRole.USER) {
                null
            } else {
                MessageDetails(
                    createdAt = createdAt,
                    modelId = modelIdSnapshot,
                    providerName = providerNameSnapshot,
                    cacheReadTokens = usage?.cacheReadTokens,
                    cacheWriteTokens = usage?.cacheWriteTokens,
                    reasoningTokens = usage?.reasoningTokens,
                    ttftMs = ttftMs,
                    durationMs = durationMs,
                    cacheWrite1hTokens = usage?.cacheWrite1hTokens
                )
            }
    )
}
