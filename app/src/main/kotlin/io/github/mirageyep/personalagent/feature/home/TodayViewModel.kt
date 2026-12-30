package io.github.mirageyep.personalagent.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.domain.chat.GenerationCoordinator
import io.github.mirageyep.personalagent.domain.chat.TargetSelection
import io.github.mirageyep.personalagent.domain.chat.defaultFor
import io.github.mirageyep.personalagent.domain.journal.Journal
import io.github.mirageyep.personalagent.domain.media.AttachmentStore
import io.github.mirageyep.personalagent.domain.media.TextFileReader
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.Persona
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.repository.ModeRepository
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.PersonaRepository
import io.github.mirageyep.personalagent.domain.repository.ProfileRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.feature.attachments.AttachmentDraft
import io.github.mirageyep.personalagent.feature.attachments.DraftFiles
import io.github.mirageyep.personalagent.feature.attachments.DraftImages
import io.github.mirageyep.personalagent.feature.attachments.FileDraft
import io.github.mirageyep.personalagent.feature.modes.ModeUi
import io.github.mirageyep.personalagent.feature.modes.modeCatalog
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TodayData(
    val modelName: String? = null,
    /** The model the next chat uses (model ref). */
    val modelRef: String? = null,
    /** True when there is a model to choose, even if none is the default yet. */
    val hasModels: Boolean = false,
    val vision: Boolean = false,
    /** Efforts the model accepts; empty hides the choice. */
    val efforts: List<ReasoningEffort> = emptyList(),
    /** The level the next chat asks for; null follows the default. */
    val effort: ReasoningEffort? = null,
    /** The level of the default: the persona's or the model's own. Null when the provider decides. */
    val defaultEffort: ReasoningEffort? = null,
    val enterToSend: Boolean = false,
    val personas: List<Persona> = emptyList(),
    /** Who answers the next thread. */
    val persona: Persona? = null,
    val incognito: Boolean = false,
    /** Terminal mode: the coding tools, in Termux. */
    val terminal: Boolean = false,
    val modes: List<ModeUi> = emptyList(),
    /** What to call the user, from "About you". */
    val userName: String? = null,
    val journal: Boolean = false,
    val loading: Boolean = true
)

@HiltViewModel
class TodayViewModel
@Inject
constructor(
    providers: ProviderRepository,
    private val models: ModelRepository,
    private val personas: PersonaRepository,
    private val modes: ModeRepository,
    profile: ProfileRepository,
    private val settings: SettingsRepository,
    private val attachments: AttachmentStore,
    textFiles: TextFileReader,
    private val coordinator: GenerationCoordinator,
    private val journal: Journal
) : ViewModel() {
    /** Choices for the next thread only; null follows the persona and the settings. */
    private data class Choice(
        val personaId: String? = null,
        val incognito: Boolean? = null,
        val modelRef: String? = null,
        /** [modelRef] was picked here, which also made it the default, and did not come with a mode. */
        val picked: Boolean = false,
        /** Set once an effort was chosen here, "Default" included. */
        val effortChosen: Boolean = false,
        val effort: ReasoningEffort? = null,
        val terminal: Boolean? = null
    ) {
        /** Whoever changed the default last wins: a picked model gives way to the tile or to Settings. */
        fun modelRef(settings: AppSettings): String? = modelRef?.takeIf { !picked || it == settings.activeModelRef }
    }

    private val choice = MutableStateFlow(Choice())

    fun setPersona(id: String) = choice.update { it.copy(personaId = id) }

    fun setIncognito(on: Boolean) = choice.update { it.copy(incognito = on) }

    fun setTerminal(on: Boolean) = choice.update { it.copy(terminal = on) }

    /** Saving the default or looking up a mode takes a moment; [start] waits for it. */
    private var choosing: Job? = null

    /** Also the default for later chats, as the last choice usually is. */
    fun setModel(ref: String) {
        choosing =
            viewModelScope.launch {
                // First, or the choice would look outdated.
                settings.update { it.withActiveModel(ref) }
                choice.update { it.copy(modelRef = ref, picked = true, effortChosen = false, effort = null) }
            }
    }

    /** Also the default for later chats. */
    fun setEffort(effort: ReasoningEffort?) {
        choice.update { it.copy(effortChosen = true, effort = effort) }
        viewModelScope.launch { settings.update { it.copy(defaultEffort = effort) } }
    }

    /**
     * Persona, model and effort for the next chat, and no setting: what the mode leaves empty follows the defaults,
     * whatever was chosen here before.
     */
    fun setMode(id: String) {
        choosing =
            viewModelScope.launch {
                val mode = modes.getMode(id) ?: return@launch
                choice.update {
                    it.copy(
                        personaId = mode.personaId,
                        modelRef = mode.modelRef,
                        picked = false,
                        effortChosen = mode.effort != null,
                        effort = mode.effort
                    )
                }
            }
    }

    /** Starts over: nothing chosen, nothing attached. */
    fun reset() {
        choice.value = Choice()
        images.take().let { if (it.isNotEmpty()) viewModelScope.launch { attachments.delete(it.map { a -> a.path }) } }
        files.take()
    }

    val data: StateFlow<TodayData> =
        combine(
            modeCatalog(modes, providers, models, personas),
            settings.settings,
            choice,
            profile.profile
        ) { all, s, c, about ->
            val people = all.personas
            val persona = people.firstOrNull { it.id == c.personaId } ?: people.defaultFor(s)
            val usable = all.providers.filter { it.enabled }.map { it.id }.toSet()
            val modelRef = c.modelRef(s)
            val model = TargetSelection.pickModel(modelRef, persona, s, all.models, all.providers)
            val caps = model?.capabilities
            // In the order of TargetSelection.pickEffort. "Default", chosen here, stays "Default".
            val levels =
                if (c.effortChosen && c.effort == null) {
                    emptyList()
                } else {
                    listOfNotNull(c.effort, persona?.defaultEffort, s.defaultEffort)
                }
            TodayData(
                modelName = model?.displayName,
                modelRef = model?.id,
                vision = caps?.vision == true,
                efforts = caps?.offeredEfforts.orEmpty(),
                effort = levels.firstOrNull { caps?.accepts(it) == true },
                // Whoever chooses "Default" here also empties the setting.
                defaultEffort =
                    model?.let { TargetSelection.pickEffort(null, persona, s.copy(defaultEffort = null), it) },
                hasModels = all.models.any { it.enabled && it.providerId in usable },
                enterToSend = s.enterToSend,
                personas = people,
                persona = persona,
                incognito = c.incognito ?: s.incognitoDefault,
                terminal = c.terminal ?: (persona?.toolsEnabled == true),
                modes = all.rows(s, now = all.next(c.personaId, modelRef, c.effort, s)),
                userName = about.preferredName?.trim()?.takeIf { it.isNotEmpty() },
                journal = s.journal,
                loading = false
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodayData())

    private val started = Channel<String>(Channel.BUFFERED)

    /** Ids of chats to open: those created by [start], and the journal. */
    val startedFlow = started.receiveAsFlow()

    /** [title] is for a journal that has to be made first. */
    fun openJournal(title: String) = viewModelScope.launch { journal.open(title)?.let { started.send(it) } }

    private var starting = false
    private val images = AttachmentDraft(attachments, viewModelScope)
    val draftImages: StateFlow<DraftImages> = images.state
    private val files = FileDraft(textFiles, viewModelScope)
    val draftFiles: StateFlow<DraftFiles> = files.state

    fun addImages(uris: List<String>) = images.add(uris)

    fun removeImage(path: String) = images.remove(path)

    fun togglePhoto(uri: String) = images.toggle(uri)

    fun addFiles(uris: List<String>) = files.add(uris)

    fun removeFile(index: Int) = files.remove(index)

    fun start(text: String) {
        if (starting || (text.isBlank() && images.state.value.images.isEmpty() && files.state.value.files.isEmpty())) {
            return
        }
        starting = true
        viewModelScope.launch {
            try {
                choosing?.join()
                val c = choice.value
                // Deleted since it was chosen here: the thread could not be saved with it.
                val persona = c.personaId?.let { personas.getPersona(it) }
                val model = c.modelRef(settings.settings.first())?.let { models.getModel(it) }
                val id =
                    coordinator.startConversation(
                        text,
                        images.take(),
                        persona?.id,
                        c.incognito,
                        files = files.take(),
                        modelRef = model?.id,
                        effort = c.effort.takeIf { c.effortChosen },
                        toolsEnabled = c.terminal
                    )
                started.send(id)
                choice.value = Choice() // the next thread starts from the settings again
            } finally {
                starting = false
            }
        }
    }
}
