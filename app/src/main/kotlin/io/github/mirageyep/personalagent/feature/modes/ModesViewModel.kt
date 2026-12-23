package io.github.mirageyep.personalagent.feature.modes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.model.ChatMode
import io.github.mirageyep.personalagent.domain.model.Persona
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.repository.ModeRepository
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.PersonaRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.feature.personas.ModelChoice
import io.github.mirageyep.personalagent.feature.personas.modelChoices
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ModesData(val loading: Boolean = true, val modes: List<ModeUi> = emptyList())

@HiltViewModel
class ModesViewModel
@Inject
constructor(
    private val modes: ModeRepository,
    providers: ProviderRepository,
    models: ModelRepository,
    personas: PersonaRepository,
    private val clock: Clock
) : ViewModel() {
    val data: StateFlow<ModesData> =
        modeCatalog(modes, providers, models, personas)
            .map { ModesData(loading = false, modes = it.rows()) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ModesData())

    fun move(id: String, up: Boolean) = viewModelScope.launch {
        val list = modes.observeModes().first().toMutableList()
        val i = list.indexOfFirst { it.id == id }
        val j = if (up) i - 1 else i + 1
        if (i < 0 || j !in list.indices) return@launch
        list.add(j, list.removeAt(i))
        val now = clock.now()
        modes.saveModes(
            list.withIndex().filter { (index, mode) -> mode.sortOrder != index }
                .map { (index, mode) -> mode.copy(sortOrder = index, updatedAt = now) }
        )
    }

    /** Chats keep what they use: a mode is only a way to choose it. */
    fun delete(id: String) = viewModelScope.launch { modes.deleteMode(id) }
}

data class ModeEditorState(
    val loading: Boolean = true,
    val isNew: Boolean = true,
    val draft: ChatMode? = null,
    val changed: Boolean = false,
    val personas: List<Persona> = emptyList(),
    /** Those that can be used, and the saved one also when it is turned off. */
    val models: List<ModelChoice> = emptyList()
) {
    val canSave: Boolean get() = draft != null && draft.name.isNotBlank()

    /** The levels of the chosen model, or the common ones without a model, and always the one that is set. */
    val efforts: List<ReasoningEffort>
        get() {
            val model = models.firstOrNull { it.ref == draft?.modelRef }
            val offered = model?.capabilities?.offeredEfforts ?: ReasoningEffort.COMMON
            return (offered + listOfNotNull(draft?.effort)).distinct()
        }
}

/** What fits into the name of a mode, without cutting an emoji in half. */
fun cutModeName(name: String): String = name.take(ChatMode.MAX_NAME_CHARS).dropLastWhile { it.isHighSurrogate() }

@HiltViewModel(assistedFactory = ModeEditorViewModel.Factory::class)
class ModeEditorViewModel
@AssistedInject
constructor(
    /** Null for a new mode. */
    @Assisted private val modeId: String?,
    private val modes: ModeRepository,
    personas: PersonaRepository,
    models: ModelRepository,
    providers: ProviderRepository,
    private val clock: Clock,
    private val ids: IdGenerator
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(modeId: String?): ModeEditorViewModel
    }

    private val draft = MutableStateFlow<ChatMode?>(null)

    private val _state = MutableStateFlow(ModeEditorState(isNew = modeId == null))
    val state: StateFlow<ModeEditorState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val saved = modeId?.let { modes.getMode(it) } ?: blank()
            // What the editor shows is what it saves.
            val original = saved.copy(
                effort = saved.effortFor(
                    saved.modelRef?.let {
                        models.getModel(it)
                    }?.capabilities
                )
            )
            draft.value = original
            combine(
                draft,
                personas.observePersonas(),
                models.observeModels(),
                providers.observeProviders()
            ) { d, people, ms, ps ->
                ModeEditorState(
                    loading = false,
                    isNew = modeId == null,
                    draft = d,
                    changed = d != original,
                    personas = people,
                    models = modelChoices(ms, ps, keep = original.modelRef)
                )
            }.collect { _state.value = it }
        }
    }

    private suspend fun blank(): ChatMode {
        val now = clock.now()
        val last = modes.observeModes().first().lastOrNull()
        return ChatMode(ids.newId(), "", sortOrder = (last?.sortOrder ?: -1) + 1, createdAt = now, updatedAt = now)
    }

    fun setName(name: String) = change { it.copy(name = cutModeName(name)) }

    fun setPersona(id: String?) = change { it.copy(personaId = id) }

    /** A level the model does not take goes back to the default. */
    fun setModel(ref: String?) {
        val model = state.value.models.firstOrNull { it.ref == ref }
        change { it.copy(modelRef = ref, effort = it.effortFor(model?.capabilities)) }
    }

    fun setEffort(effort: ReasoningEffort?) = change { it.copy(effort = effort) }

    private fun change(transform: (ChatMode) -> ChatMode) = draft.update { it?.let(transform) }

    private var saving = false

    /** Once only: a second tap would also close the page below. */
    fun save(onSaved: () -> Unit) {
        val d = draft.value?.takeIf { it.name.isNotBlank() && !saving } ?: return
        saving = true
        viewModelScope.launch {
            modes.saveModes(listOf(d.copy(name = d.name.trim(), updatedAt = clock.now())))
            onSaved()
        }
    }
}
