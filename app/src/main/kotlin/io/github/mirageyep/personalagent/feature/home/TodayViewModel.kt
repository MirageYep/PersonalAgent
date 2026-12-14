package io.github.mirageyep.personalagent.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.domain.chat.GenerationCoordinator
import io.github.mirageyep.personalagent.domain.chat.TargetSelection
import io.github.mirageyep.personalagent.domain.media.AttachmentStore
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.MemorySource
import io.github.mirageyep.personalagent.domain.model.Persona
import io.github.mirageyep.personalagent.domain.repository.MemoryRepository
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.PersonaRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.domain.threads.ThreadActions
import io.github.mirageyep.personalagent.feature.attachments.AttachmentDraft
import io.github.mirageyep.personalagent.feature.attachments.DraftImages
import io.github.mirageyep.personalagent.feature.personas.defaultFor
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TodayData(
    val modelName: String? = null,
    /** True when there is a model to choose, even if none is the default yet. */
    val hasModels: Boolean = false,
    val vision: Boolean = false,
    val enterToSend: Boolean = false,
    val personas: List<Persona> = emptyList(),
    /** Who answers the next thread. */
    val persona: Persona? = null,
    val incognito: Boolean = false,
    /** Memories learned since midnight. */
    val rememberedToday: Int = 0,
    val loading: Boolean = true
)

@HiltViewModel
class TodayViewModel
@Inject
constructor(
    providers: ProviderRepository,
    models: ModelRepository,
    personas: PersonaRepository,
    settings: SettingsRepository,
    threads: ThreadActions,
    attachments: AttachmentStore,
    memories: MemoryRepository,
    private val clock: Clock,
    private val coordinator: GenerationCoordinator
) : ViewModel() {
    /** Choices for the next thread only; null follows the settings. */
    private data class Choice(val personaId: String? = null, val incognito: Boolean? = null)

    private val choice = MutableStateFlow(Choice())

    fun setPersona(id: String) = choice.update { it.copy(personaId = id) }

    fun setIncognito(on: Boolean) = choice.update { it.copy(incognito = on) }

    /** The model a new thread will use: the default persona's preference, then the global default. */
    val data: StateFlow<TodayData> =
        combine(
            providers.observeProviders(),
            models.observeModels(),
            personas.observePersonas(),
            settings.settings,
            choice
        ) { ps, ms, people, s, c ->
            val persona = people.firstOrNull { it.id == c.personaId } ?: people.defaultFor(s)
            val usable = ps.filter { it.enabled }.map { it.id }.toSet()
            val model = TargetSelection.pickModel(null, persona, s, ms, ps)
            TodayData(
                modelName = model?.displayName,
                vision = model?.capabilities?.vision == true,
                hasModels = ms.any { it.enabled && it.providerId in usable },
                enterToSend = s.enterToSend,
                personas = people,
                persona = persona,
                incognito = c.incognito ?: s.incognitoDefault,
                loading = false
            )
        }.combine(memories.observeMemories()) { data, known ->
            val midnight =
                Instant.ofEpochMilli(clock.now()).atZone(ZoneId.systemDefault()).toLocalDate()
                    .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            data.copy(rememberedToday = known.count { it.source == MemorySource.EXTRACTED && it.createdAt >= midnight })
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodayData())

    val recent: StateFlow<List<Conversation>> =
        threads.observe().map { it.take(RECENT_COUNT) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val started = Channel<String>(Channel.BUFFERED)

    /** Ids of threads created by [start], to navigate to. */
    val startedFlow = started.receiveAsFlow()

    private var starting = false
    private val draft = AttachmentDraft(attachments, viewModelScope)
    val draftImages: StateFlow<DraftImages> = draft.state

    fun addImages(uris: List<String>) = draft.add(uris)

    fun removeImage(path: String) = draft.remove(path)

    fun start(text: String) {
        if (starting || (text.isBlank() && draft.state.value.images.isEmpty())) return
        starting = true
        viewModelScope.launch {
            try {
                val c = choice.value
                started.send(coordinator.startConversation(text, draft.take(), c.personaId, c.incognito))
                choice.value = Choice() // the next thread starts from the settings again
            } finally {
                starting = false
            }
        }
    }

    private companion object {
        const val RECENT_COUNT = 4
    }
}
