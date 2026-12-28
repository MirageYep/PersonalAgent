package io.github.mirageyep.personalagent.feature.tasks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.core.common.cutText
import io.github.mirageyep.personalagent.domain.chat.TargetSelection
import io.github.mirageyep.personalagent.domain.journal.Journal
import io.github.mirageyep.personalagent.domain.journal.JournalState
import io.github.mirageyep.personalagent.domain.llm.ToolSupport
import io.github.mirageyep.personalagent.domain.llm.WebSearchSupport
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.EverydayTools
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.Persona
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.ScheduledTask
import io.github.mirageyep.personalagent.domain.model.ToolCatalog
import io.github.mirageyep.personalagent.domain.notify.Notifier
import io.github.mirageyep.personalagent.domain.reminders.AlarmScheduler
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.PersonaRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.domain.repository.TaskRepository
import io.github.mirageyep.personalagent.domain.schedule.TaskCost
import io.github.mirageyep.personalagent.domain.schedule.TaskManager
import io.github.mirageyep.personalagent.domain.tools.Unattended
import io.github.mirageyep.personalagent.domain.tools.web.KnownUrls
import io.github.mirageyep.personalagent.feature.modes.TargetChoice
import io.github.mirageyep.personalagent.feature.modes.orDefault
import io.github.mirageyep.personalagent.feature.personas.modelChoices
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the model that would answer can use of the web and of the user's notes. */
enum class TaskReach {
    /** What Settings → Tools allows. */
    ALL,

    /** The same without the web, because the user's week goes along. */
    WEEK,

    /** Web search is on there, but not with this model. */
    NO_SEARCH,

    /** It takes no tools at all. */
    NO_TOOLS
}

data class TaskEditorState(
    val loading: Boolean = true,
    val isNew: Boolean = true,
    /** Null until loaded. Its schedule is in [schedule]. */
    val draft: ScheduledTask? = null,
    val schedule: ScheduleDraft = ScheduleDraft(),
    val changed: Boolean = false,
    val target: TargetChoice = TargetChoice(null, null, null),
    /** There is a journal to write in. */
    val journal: Boolean = false,
    /** There are as many tasks as there may be. */
    val full: Boolean = false,
    val reach: TaskReach = TaskReach.ALL,
    /** Null when it is not known, or no model is set up. */
    val cost: TaskCost? = null,
    val costUnknown: Boolean = false,
    /** False on phones where the user has to allow exact alarms and has not. */
    val exactAlarms: Boolean = true
) {
    /** What Save stores; null while something is missing. */
    val result: ScheduledTask? get() = draft?.let { with(it, schedule) }?.takeIf { !(isNew && full) }

    companion object {
        fun with(draft: ScheduledTask, schedule: ScheduleDraft): ScheduledTask? {
            val recurrence = schedule.recurrence ?: return null
            if (draft.name.isBlank() || draft.prompt.isBlank()) return null
            return draft.copy(
                name = draft.name.trim(),
                prompt = draft.prompt.trim(),
                schedule = recurrence.encode()
            )
        }
    }
}

@HiltViewModel(assistedFactory = TaskEditorViewModel.Factory::class)
class TaskEditorViewModel
@AssistedInject
constructor(
    /** Null for a new task. */
    @Assisted private val taskId: String?,
    /** What the editor proposes when there is no task with this id. */
    @Assisted private val proposal: ScheduledTask?,
    private val tasks: TaskRepository,
    private val manager: TaskManager,
    private val personas: PersonaRepository,
    models: ModelRepository,
    providers: ProviderRepository,
    settings: SettingsRepository,
    private val journal: Journal,
    private val alarms: AlarmScheduler,
    private val notifier: Notifier,
    private val ids: IdGenerator
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(taskId: String?, proposal: ScheduledTask?): TaskEditorViewModel
    }

    private data class Draft(val task: ScheduledTask, val schedule: ScheduleDraft)

    /** What the rows offer and the cost depends on. */
    private class Around(
        val personas: List<Persona>,
        val models: List<ModelConfig>,
        val providers: List<Provider>,
        val settings: AppSettings,
        val journal: JournalState
    )

    private val draft = MutableStateFlow<Draft?>(null)
    private val exactAlarms = MutableStateFlow(alarms.exactAllowed())

    private val _state = MutableStateFlow(TaskEditorState(isNew = taskId == null))
    val state: StateFlow<TaskEditorState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val stored = taskId?.let { tasks.getTask(it) }
            val saved = stored ?: new()
            val effort = saved.effort.orDefault(saved.modelRef?.let { models.getModel(it) }?.capabilities)
            // What the editor shows is what it saves.
            val original = Draft(saved.copy(effort = effort), ScheduleDraft.of(saved.recurrence))
            draft.value = original
            combine(
                draft,
                combine(
                    personas.observePersonas(),
                    models.observeModels(),
                    providers.observeProviders(),
                    settings.settings,
                    journal.state,
                    ::Around
                ),
                tasks.observeTasks(),
                exactAlarms
            ) { d, around, all, exact ->
                val now = d ?: original
                state(now, now != original, original.task.modelRef, around)
                    .copy(isNew = stored == null, full = all.size >= ScheduledTask.MAX_TASKS, exactAlarms = exact)
            }.collect { _state.value = it }
        }
    }

    private suspend fun new(): ScheduledTask {
        if (proposal == null) return ScheduledTask(ids.newId(), "", "", schedule = "", createdAt = 0, updatedAt = 0)
        return proposal.copy(
            personaId = proposal.personaId?.let { personas.getPersona(it) }?.id,
            // Without a journal the editor does not show the switch.
            inJournal = proposal.inJournal && journal.state.first().on
        )
    }

    private fun state(now: Draft, changed: Boolean, keepModel: String?, around: Around): TaskEditorState {
        val task = now.task
        val chat = around.journal.chat?.takeIf { task.inJournal && around.journal.on }
        val next =
            TargetSelection.next(
                if (chat != null) chat.personaId else task.personaId,
                if (chat != null) chat.modelOverrideRef else task.modelRef,
                if (chat != null) chat.effortOverride else task.effort,
                around.settings,
                around.personas,
                around.models,
                around.providers
            )
        val model = around.models.firstOrNull { it.id == next.modelRef }
        val provider = around.providers.firstOrNull { it.id == model?.providerId }
        val tools = model != null && ToolSupport.canUseTools(provider, model)
        val search =
            !task.withWeek && provider != null && model != null &&
                WebSearchSupport.offered(provider, model, around.settings)
        val pages =
            tools && around.settings.everydayTools &&
                Unattended(web = !task.withWeek, KnownUrls.inText(task.prompt))
                    .offers(EverydayTools.WEB_FETCH, ToolCatalog.policy(around.settings, EverydayTools.WEB_FETCH))
        val recurrence = now.schedule.recurrence
        val cost =
            if (provider == null || model == null || recurrence == null) {
                null
            } else {
                TaskCost.of(
                    provider,
                    model,
                    recurrence,
                    task.withWeek,
                    web = search || pages,
                    searches = if (search) around.settings.webSearchMaxUses else 0
                )
            }
        return TaskEditorState(
            loading = false,
            draft = task,
            schedule = now.schedule,
            changed = changed,
            target =
                TargetChoice(
                    task.personaId,
                    task.modelRef,
                    task.effort,
                    around.personas,
                    modelChoices(around.models, around.providers, keep = keepModel)
                ),
            journal = around.journal.on,
            reach =
                when {
                    model != null && !tools -> TaskReach.NO_TOOLS
                    task.withWeek -> TaskReach.WEEK
                    model == null -> TaskReach.ALL
                    around.settings.webSearch && !search -> TaskReach.NO_SEARCH
                    else -> TaskReach.ALL
                },
            cost = cost,
            costUnknown = model != null && recurrence != null && cost == null
        )
    }

    fun setName(name: String) = change { it.copy(name = cutText(name, ScheduledTask.MAX_NAME_CHARS)) }

    fun setPrompt(prompt: String) = change { it.copy(prompt = cutText(prompt, ScheduledTask.MAX_PROMPT_CHARS)) }

    fun setSchedule(schedule: ScheduleDraft) = draft.update { it?.copy(schedule = schedule) }

    fun setPersona(id: String?) = change { it.copy(personaId = id) }

    /** A level the model does not take goes back to the default. */
    fun setModel(ref: String?) {
        val model = state.value.target.models.firstOrNull { it.ref == ref }
        change { it.copy(modelRef = ref, effort = it.effort.orDefault(model?.capabilities)) }
    }

    fun setEffort(effort: ReasoningEffort?) = change { it.copy(effort = effort) }

    fun setWithWeek(on: Boolean) = change { it.copy(withWeek = on) }

    fun setInJournal(on: Boolean) = change { it.copy(inJournal = on) }

    private fun change(transform: (ScheduledTask) -> ScheduledTask) =
        draft.update { it?.copy(task = transform(it.task)) }

    /** Exact alarms may have been allowed in Android's settings meanwhile. */
    fun refresh() {
        exactAlarms.value = alarms.exactAllowed()
    }

    private var saving = false

    /** [onSaved] gets whether this is the moment to ask for notifications: it is the first task, and they are off. */
    fun save(onSaved: (ask: Boolean) -> Unit) {
        val task = state.value.result?.takeIf { !saving } ?: return
        saving = true
        viewModelScope.launch {
            val first = tasks.observeTasks().first().isEmpty()
            if (manager.save(task)) onSaved(first && !notifier.canNotify()) else saving = false
        }
    }
}
