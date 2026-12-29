package io.github.mirageyep.personalagent.feature.personas

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.core.designsystem.component.Choice
import io.github.mirageyep.personalagent.domain.chat.defaultFor
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.Persona
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.PersonaRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.feature.providers.modelMeta
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** A model that can be chosen somewhere, with its provider's name to tell equal names apart. */
data class ModelChoice(
    val ref: String,
    val name: String,
    val providerName: String,
    /** Context window and price, as far as they are known. */
    val meta: String = "",
    val capabilities: ModelCapabilities = ModelCapabilities(),
    /** The model or its provider is turned off. */
    val off: Boolean = false
)

/** An entry for a list that groups models by provider. */
fun ModelChoice.toChoice() = Choice<String?>(ref, name, supporting = meta.ifEmpty { null }, group = providerName)

/**
 * The levels to choose from for the model [ref]. Without one any of these models may answer: the common levels, and those
 * that only these models have. [current] is always among them.
 */
fun List<ModelChoice>.levelsFor(ref: String?, current: ReasoningEffort?): List<ReasoningEffort> {
    val offered =
        firstOrNull { it.ref == ref }?.capabilities?.offeredEfforts
            ?: (ReasoningEffort.COMMON + flatMap { it.capabilities.offeredEfforts })
    return (offered + listOfNotNull(current)).distinct()
}

/** Every model that can be used, provider by provider, in the order the user gave them. */
fun modelChoices(models: ModelRepository, providers: ProviderRepository): Flow<List<ModelChoice>> =
    combine(models.observeModels(), providers.observeProviders()) { ms, ps -> modelChoices(ms, ps) }

/** The same, from what is already loaded. [keep] stays in the list, marked, when it is turned off. */
fun modelChoices(models: List<ModelConfig>, providers: List<Provider>, keep: String? = null): List<ModelChoice> {
    val byProvider = models.groupBy { it.providerId }
    return providers.sortedBy { it.sortOrder }.flatMap { p ->
        byProvider[p.id].orEmpty().sortedBy { it.sortOrder }
            .filter { m -> (p.enabled && m.enabled) || m.id == keep }
            .map { m ->
                ModelChoice(
                    ref = m.id,
                    name = m.displayName,
                    providerName = p.name,
                    meta = modelMeta(m.contextWindow, m.pricing),
                    capabilities = m.capabilities,
                    off = !(p.enabled && m.enabled)
                )
            }
    }
}

data class PersonasData(val personas: List<Persona> = emptyList(), val defaultId: String? = null)

@HiltViewModel
class PersonasViewModel
@Inject
constructor(
    private val personas: PersonaRepository,
    private val settings: SettingsRepository,
    private val clock: Clock,
    private val ids: IdGenerator
) : ViewModel() {
    val data: StateFlow<PersonasData> =
        combine(personas.observePersonas(), settings.settings) { p, s -> PersonasData(p, p.defaultFor(s)?.id) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PersonasData())

    fun setDefault(id: String) = viewModelScope.launch { settings.update { it.copy(defaultPersonaId = id) } }

    fun reset(id: String) = viewModelScope.launch { personas.resetBuiltin(id) }

    /** Threads that used it fall back to the default persona. */
    fun delete(id: String) = viewModelScope.launch {
        settings.update { if (it.defaultPersonaId == id) it.copy(defaultPersonaId = null) else it }
        personas.deletePersona(id)
    }

    fun duplicate(id: String, name: (String) -> String, onCreated: (String) -> Unit) = viewModelScope.launch {
        val all = personas.observePersonas().first()
        val original = all.firstOrNull { it.id == id } ?: return@launch
        val now = clock.now()
        val copy =
            original.copy(
                id = ids.newId(),
                name = name(original.name),
                isBuiltin = false,
                isDefault = false,
                sortOrder = (all.maxOfOrNull { it.sortOrder } ?: 0) + 1,
                createdAt = now,
                updatedAt = now
            )
        personas.savePersona(copy)
        onCreated(copy.id)
    }
}

data class PersonaEditorState(
    val loading: Boolean = true,
    val isNew: Boolean = true,
    val draft: Persona? = null,
    val changed: Boolean = false,
    val models: List<ModelChoice> = emptyList()
) {
    val canSave: Boolean get() = draft != null && draft.name.isNotBlank()
}

@HiltViewModel(assistedFactory = PersonaEditorViewModel.Factory::class)
class PersonaEditorViewModel
@AssistedInject
constructor(
    /** Null for a new persona. */
    @Assisted private val personaId: String?,
    private val personas: PersonaRepository,
    models: ModelRepository,
    providers: ProviderRepository,
    private val clock: Clock,
    private val ids: IdGenerator
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(personaId: String?): PersonaEditorViewModel
    }

    private var original: Persona? = null
    private val draft = MutableStateFlow<Persona?>(null)

    private val _state = MutableStateFlow(PersonaEditorState(isNew = personaId == null))
    val state: StateFlow<PersonaEditorState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val start = personaId?.let { personas.getPersona(it) } ?: blank()
            original = start
            draft.value = start
            combine(draft, modelChoices(models, providers)) { d, m ->
                PersonaEditorState(false, personaId == null, d, d != original, m)
            }.collect { _state.value = it }
        }
    }

    private suspend fun blank(): Persona {
        val now = clock.now()
        return Persona(
            id = ids.newId(),
            name = "",
            glyph = "🙂",
            accentArgb = null,
            systemPrompt = "",
            preferredModelRef = null,
            defaultEffort = null,
            usesMemory = true,
            greeting = null,
            isBuiltin = false,
            isDefault = false,
            sortOrder = (personas.observePersonas().first().maxOfOrNull { it.sortOrder } ?: 0) + 1,
            createdAt = now,
            updatedAt = now
        )
    }

    fun change(transform: (Persona) -> Persona) {
        draft.value = draft.value?.let(transform)
    }

    fun save(onSaved: () -> Unit) {
        val d = draft.value?.takeIf { it.name.isNotBlank() } ?: return
        viewModelScope.launch {
            val name = d.name.trim()
            personas.savePersona(
                d.copy(
                    name = name,
                    glyph = d.glyph.trim().ifEmpty { name.substring(0, name.offsetByCodePoints(0, 1)).uppercase() },
                    systemPrompt = d.systemPrompt.trim(),
                    greeting = d.greeting?.trim()?.ifEmpty { null },
                    updatedAt = clock.now()
                )
            )
            onSaved()
        }
    }
}
