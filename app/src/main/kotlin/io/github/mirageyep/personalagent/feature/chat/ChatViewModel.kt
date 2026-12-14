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
import io.github.mirageyep.personalagent.domain.chat.text
import io.github.mirageyep.personalagent.domain.llm.StopReason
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
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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
    val errorMessage: String? = null
) {
    val streaming: Boolean get() = status == MessageStatus.STREAMING || status == MessageStatus.PENDING
}

data class ChatUiState(
    val loading: Boolean = true,
    /** The conversation was deleted. */
    val missing: Boolean = false,
    val title: String = "",
    /** The model that will answer next; null when none is usable. */
    val modelName: String? = null,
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
    @Assisted private val conversationId: String,
    conversations: ConversationRepository,
    providers: ProviderRepository,
    models: ModelRepository,
    personas: PersonaRepository,
    settings: SettingsRepository,
    private val coordinator: GenerationCoordinator,
    @DefaultDispatcher dispatcher: CoroutineDispatcher
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(conversationId: String): ChatViewModel
    }

    private data class Thread(val conversation: Conversation?, val path: List<Message>)

    private data class Catalog(
        val providers: List<Provider>,
        val models: List<ModelConfig>,
        val personas: List<Persona>
    )

    private val thread =
        combine(
            conversations.observeConversation(conversationId),
            conversations.observeMessages(conversationId)
        ) { c, all -> Thread(c, if (c == null) emptyList() else ThreadPath.compute(all, c.activeLeafId)) }

    private val catalog =
        combine(providers.observeProviders(), models.observeModels(), personas.observePersonas(), ::Catalog)

    val state: StateFlow<ChatUiState> =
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
            ChatUiState(
                loading = false,
                title = conversation.title.orEmpty(),
                modelName = TargetSelection.pickModel(conversation, persona, s, c.models, c.providers)?.displayName,
                messages =
                    t.path.map { saved ->
                        // The database lags behind the stream; once it has the final version, it wins.
                        val stale = saved.status == MessageStatus.STREAMING || saved.status == MessageStatus.PENDING
                        (if (stale && reply?.id == saved.id) reply else saved).toUi(names)
                    },
                windowStartId = window[conversationId],
                generating = reply?.status == MessageStatus.STREAMING,
                showThinking = s.showThinking,
                showUsage = s.showUsage,
                enterToSend = s.enterToSend,
                textScale = s.textScale
            )
        }.flowOn(dispatcher).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChatUiState())

    fun send(text: String) = viewModelScope.launch { coordinator.send(conversationId, text) }

    fun stop() = viewModelScope.launch { coordinator.stop(conversationId) }

    fun retry(messageId: String) = viewModelScope.launch { coordinator.retry(conversationId, messageId) }

    private fun Message.toUi(modelNames: Map<String, String>) = ChatMessageUi(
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
        errorMessage = errorMessage
    )
}
