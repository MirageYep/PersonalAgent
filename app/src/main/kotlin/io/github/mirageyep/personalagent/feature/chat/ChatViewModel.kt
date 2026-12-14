package io.github.mirageyep.personalagent.feature.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.common.DefaultDispatcher
import io.github.mirageyep.personalagent.domain.chat.GenerationCoordinator
import io.github.mirageyep.personalagent.domain.chat.TargetSelection
import io.github.mirageyep.personalagent.domain.chat.ThreadPath
import io.github.mirageyep.personalagent.domain.chat.images
import io.github.mirageyep.personalagent.domain.chat.text
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.media.AttachmentStore
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.model.Persona
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.PersonaRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.domain.threads.ThreadActions
import io.github.mirageyep.personalagent.domain.threads.ThreadMarkdown
import io.github.mirageyep.personalagent.feature.attachments.AttachmentDraft
import io.github.mirageyep.personalagent.feature.attachments.DraftImages
import io.github.mirageyep.personalagent.feature.attachments.ImageUi
import io.github.mirageyep.personalagent.feature.attachments.toUi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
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
    val stopReason: StopReason? = null,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val images: List<ImageUi> = emptyList(),
    val variants: Variants = Variants(),
    /** Replies only. */
    val details: MessageDetails? = null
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
    val durationMs: Long? = null
)

data class ChatUiState(
    val loading: Boolean = true,
    /** The conversation was deleted. */
    val missing: Boolean = false,
    val title: String = "",
    val pinned: Boolean = false,
    /** The model that will answer next; null when none is usable. */
    val modelName: String? = null,
    /** Whether that model accepts images. */
    val vision: Boolean = false,
    val draftImages: DraftImages = DraftImages(),
    val messages: List<ChatMessageUi> = emptyList(),
    /** Older messages than this one were not sent with the last request. */
    val windowStartId: String? = null,
    val generating: Boolean = false,
    val showThinking: Boolean = true,
    val showUsage: Boolean = true,
    val enterToSend: Boolean = false,
    val textScale: Float = 1f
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
    settings: SettingsRepository,
    private val coordinator: GenerationCoordinator,
    private val threads: ThreadActions,
    private val attachments: AttachmentStore,
    @DefaultDispatcher dispatcher: CoroutineDispatcher
) : ViewModel() {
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
        val variants: Map<String, Variants> = emptyMap()
    )

    private data class Catalog(
        val providers: List<Provider>,
        val models: List<ModelConfig>,
        val personas: List<Persona>
    )

    private val thread =
        combine(
            conversations.observeConversation(conversationId),
            conversations.observeMessages(conversationId)
        ) { c, all ->
            if (c == null || threads.isPending(c.id)) return@combine Thread(null)
            val path = ThreadPath.compute(all, c.activeLeafId)
            Thread(c, path, variantsOf(all, path))
        }

    private val catalog =
        combine(providers.observeProviders(), models.observeModels(), personas.observePersonas(), ::Catalog)

    private val draft = AttachmentDraft(attachments, viewModelScope)

    private val chat =
        combine(thread, coordinator.live, coordinator.windowStart, catalog, settings.settings) {
                t,
                live,
                window,
                c,
                s
            ->
            val conversation = t.conversation ?: return@combine ChatUiState(loading = false, missing = true)
            val reply = live[conversationId]
            val names = c.models.associate { it.id to it.displayName }
            val persona = c.personas.firstOrNull { it.id == conversation.personaId }
            val model = TargetSelection.pickModel(conversation, persona, s, c.models, c.providers)
            ChatUiState(
                loading = false,
                title = conversation.title.orEmpty(),
                pinned = conversation.pinned,
                modelName = model?.displayName,
                vision = model?.capabilities?.vision == true,
                messages =
                    t.path.map { saved ->
                        // The database lags behind the stream; once it has the final version, it wins.
                        val stale = saved.status == MessageStatus.STREAMING || saved.status == MessageStatus.PENDING
                        (if (stale && reply?.id == saved.id) reply else saved)
                            .toUi(names, t.variants[saved.id] ?: Variants())
                    },
                windowStartId = window[conversationId],
                generating = reply?.status == MessageStatus.STREAMING,
                showThinking = s.showThinking,
                showUsage = s.showUsage,
                enterToSend = s.enterToSend,
                textScale = s.textScale
            )
        }.flowOn(dispatcher)

    val state: StateFlow<ChatUiState> =
        combine(chat, draft.state) { c, images ->
            c.copy(draftImages = images)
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
        if (!coordinator.send(conversationId, text, images)) draft.restore(images)
    }

    fun addImages(uris: List<String>) = draft.add(uris)

    fun removeImage(path: String) = draft.remove(path)

    fun edit(messageId: String, text: String) =
        viewModelScope.launch { coordinator.edit(conversationId, messageId, text) }

    fun showVariant(messageId: String) = viewModelScope.launch { coordinator.showVariant(conversationId, messageId) }

    fun deleteMessage(messageId: String) =
        viewModelScope.launch { coordinator.deleteMessage(conversationId, messageId) }

    fun rename(title: String) = viewModelScope.launch { threads.rename(conversationId, title) }

    fun setPinned(pinned: Boolean) = viewModelScope.launch { threads.setPinned(conversationId, pinned) }

    /** Confirmed by the user, so there is nothing to undo. */
    fun deleteThread() = threads.delete(conversationId, undoMs = 0)

    fun export(onReady: (fileName: String, text: String) -> Unit) = viewModelScope.launch {
        val text = threads.exportMarkdown(conversationId) ?: return@launch
        onReady(ThreadMarkdown.fileName(state.value.title) + ".md", text)
    }

    fun stop() = viewModelScope.launch { coordinator.stop(conversationId) }

    fun retry(messageId: String) = viewModelScope.launch { coordinator.retry(conversationId, messageId) }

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
        stopReason = stopReason,
        errorCode = errorCode,
        errorMessage = errorMessage,
        images = images().map { it.toUi(attachments) },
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
                    durationMs = durationMs
                )
            }
    )
}
