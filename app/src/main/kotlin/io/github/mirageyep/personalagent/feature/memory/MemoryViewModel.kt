package io.github.mirageyep.personalagent.feature.memory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.DefaultDispatcher
import io.github.mirageyep.personalagent.domain.chat.HelperCost
import io.github.mirageyep.personalagent.domain.chat.HelperCosts
import io.github.mirageyep.personalagent.domain.chat.PromptBuilder
import io.github.mirageyep.personalagent.domain.memory.DeletedMemory
import io.github.mirageyep.personalagent.domain.memory.LifeMap
import io.github.mirageyep.personalagent.domain.memory.MemoryManager
import io.github.mirageyep.personalagent.domain.memory.MemoryText
import io.github.mirageyep.personalagent.domain.memory.MemoryTidier
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.Memory
import io.github.mirageyep.personalagent.domain.model.MemoryEvent
import io.github.mirageyep.personalagent.domain.model.MemoryReviewMode
import io.github.mirageyep.personalagent.domain.model.MemoryStatus
import io.github.mirageyep.personalagent.domain.model.MemoryType
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.domain.reminders.AlarmHandler
import io.github.mirageyep.personalagent.domain.repository.LifeMapRepository
import io.github.mirageyep.personalagent.domain.repository.MemoryRepository
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.ProfileRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.domain.search.SearchQuery
import io.github.mirageyep.personalagent.domain.search.SearchText
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** What the list shows: what matches the search, in the memories or in the archive. */
data class MemoryFilter(val query: String = "", val archived: Boolean = false)

data class MemoryData(
    val loading: Boolean = true,
    /** Waiting for review, each with the statements it would replace. */
    val review: List<Pair<Memory, List<String>>> = emptyList(),
    val filter: MemoryFilter = MemoryFilter(),
    val shown: List<Memory> = emptyList(),
    val total: Int = 0,
    val archivedCount: Int = 0,
    val tidied: TidiedRun? = null,
    /** There is a Life map, or enough to write one about. */
    val lifeMap: Boolean = false
)

/** The last run of tidying up, while its changes stand and it is not long ago. */
data class TidiedRun(val id: String, val at: Long, val changes: List<MemoryManager.Change>)

@HiltViewModel
class MemoryViewModel
@Inject
constructor(
    memories: MemoryRepository,
    lifeMap: LifeMapRepository,
    private val manager: MemoryManager,
    private val clock: Clock,
    @param:DefaultDispatcher private val dispatcher: CoroutineDispatcher
) : ViewModel() {
    private val filter = MutableStateFlow(MemoryFilter())

    val data: StateFlow<MemoryData> =
        combine(
            memories.observeMemories(setOf(MemoryStatus.ACTIVE, MemoryStatus.PENDING, MemoryStatus.ARCHIVED)),
            filter,
            memories.observeLastRun(),
            lifeMap.observe()
        ) { all, f, run, map ->
            val active = all.filter { it.status == MemoryStatus.ACTIVE }
            val archived = all.filter { it.status == MemoryStatus.ARCHIVED }
            val replaced = active.filter { it.supersededById != null }.groupBy({ it.supersededById }, { it.content })
            val query = SearchQuery.of(f.query)
            MemoryData(
                loading = false,
                review = all.filter { it.status == MemoryStatus.PENDING }.map { m ->
                    // One of them can say the same already; that one stays.
                    val key = MemoryText.key(m.content)
                    m to replaced[m.id].orEmpty().filter { MemoryText.key(it) != key }
                },
                filter = f,
                shown =
                    (if (f.archived) archived else active).filter {
                        query == null || query.find(SearchText.plain(it.content)) != null
                    },
                total = active.size,
                archivedCount = archived.size,
                tidied = tidied(run, all),
                lifeMap = map.isNotEmpty() || LifeMap.usable(active).size >= LifeMap.MIN_MEMORIES
            )
        }.flowOn(dispatcher).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MemoryData())

    private fun tidied(run: List<MemoryEvent>, all: List<Memory>): TidiedRun? {
        val first = run.firstOrNull()?.takeIf { clock.now() - it.at < TIDIED_SHOWN_MS } ?: return null
        val changes = manager.changes(run, all).filter { it.memory.status == MemoryStatus.ACTIVE }
        return TidiedRun(first.runId!!, first.at, changes).takeIf { changes.isNotEmpty() }
    }

    /** Takes one change of a run back, or all of them. [onKept] gets how many stayed. */
    fun undoRun(runId: String, memoryId: String?, onKept: (Int) -> Unit) = viewModelScope.launch {
        manager.undoRun(runId, memoryId).let { if (it > 0) onKept(it) }
    }

    fun setFilter(new: MemoryFilter) {
        filter.value = new
    }

    fun add(text: String, type: MemoryType) = viewModelScope.launch { manager.add(text, type) }

    fun edit(id: String, text: String, type: MemoryType) = viewModelScope.launch { manager.edit(id, text, type) }

    fun setPinned(id: String, pinned: Boolean) = viewModelScope.launch { manager.setPinned(id, pinned) }

    fun setArchived(id: String, archived: Boolean) = viewModelScope.launch {
        manager.setArchived(id, archived)
        // The archive closes with its last item; do not leave the list stuck on an empty archive.
        if (!archived && data.value.archivedCount <= 1) filter.update { it.copy(archived = false) }
    }

    /** [onDeleted] gets what [restore] needs. */
    fun delete(id: String, onDeleted: (DeletedMemory) -> Unit) =
        viewModelScope.launch { manager.delete(id)?.let(onDeleted) }

    fun restore(deleted: DeletedMemory) = viewModelScope.launch { manager.restore(deleted) }

    fun approve(id: String) = viewModelScope.launch { manager.approve(id) }

    fun reject(id: String) = viewModelScope.launch { manager.reject(id) }

    private companion object {
        const val TIDIED_SHOWN_MS = 7 * 86_400_000L
    }
}

@HiltViewModel
class MemorySettingsViewModel
@Inject
constructor(
    private val settings: SettingsRepository,
    private val memories: MemoryRepository,
    private val manager: MemoryManager,
    private val tidier: MemoryTidier,
    lifeMap: LifeMapRepository,
    costs: HelperCosts,
    models: ModelRepository,
    providers: ProviderRepository
) : ViewModel() {
    /** What the weekly run costs in a month; asked again whenever a model, a provider or a choice changes. */
    val helper: StateFlow<HelperCost?> =
        combine(settings.settings, models.observeModels(), providers.observeProviders()) { _, _, _ ->
            costs.of(RUNS_A_MONTH * MemoryTidier.TYPICAL_INPUT, RUNS_A_MONTH * MemoryTidier.TYPICAL_OUTPUT)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val tidying: StateFlow<MemoryTidier.State> = tidier.state

    fun tidyUp() = tidier.runNow()

    /** There is a Life map that could be written again. */
    val hasMap: StateFlow<Boolean> =
        lifeMap.observe().map { it.isNotEmpty() }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun setMapAuto(on: Boolean) = change { it.copy(lifeMapAuto = on) }

    val state: StateFlow<AppSettings?> =
        settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun change(transform: (AppSettings) -> AppSettings) = viewModelScope.launch { settings.update(transform) }

    fun setLearning(on: Boolean) = change { it.copy(memoryEnabled = on) }

    fun setAsk(on: Boolean) =
        change { it.copy(memoryReviewMode = if (on) MemoryReviewMode.ASK else MemoryReviewMode.AUTO) }

    fun setTidyWeekly(on: Boolean) = change { it.copy(memoryTidy = on) }

    fun setIncognitoDefault(on: Boolean) = change { it.copy(incognitoDefault = on) }

    fun setBudget(tokens: Int) = change {
        it.copy(
            memoryBudgetTokens =
                tokens.coerceIn(AppSettings.MEMORY_BUDGET_RANGE.first, AppSettings.MEMORY_BUDGET_RANGE.last)
        )
    }

    fun forgetEverything(onDone: () -> Unit) = viewModelScope.launch {
        manager.forgetEverything()
        onDone()
    }

    fun export(onReady: (fileName: String, text: String) -> Unit) = viewModelScope.launch {
        val all = memories.observeMemories(setOf(MemoryStatus.ACTIVE, MemoryStatus.ARCHIVED)).first()
        onReady("cupcake-memories.json", MemoryExport.encode(all))
    }

    private companion object {
        const val RUNS_A_MONTH = 4
    }
}

object MemoryExport {
    private val json = Json { prettyPrint = true }

    fun encode(memories: List<Memory>): String = json.encodeToString(
        kotlinx.serialization.json.JsonObject.serializer(),
        buildJsonObject {
            put("type", "personalagent.memories")
            put("version", 1)
            putJsonArray("memories") {
                memories.forEach {
                    addJsonObject {
                        put("content", it.content)
                        put("type", it.type.name)
                        put("importance", it.importance)
                        put("pinned", it.pinned)
                        put("archived", it.status == MemoryStatus.ARCHIVED)
                        put("createdAt", it.createdAt)
                        put("updatedAt", it.updatedAt)
                    }
                }
            }
        }
    )
}

@HiltViewModel
class ProfileViewModel
@Inject
constructor(
    private val repository: ProfileRepository,
    private val alarms: Set<@JvmSuppressWildcards AlarmHandler>
) : ViewModel() {
    private val _profile = MutableStateFlow<UserProfile?>(null)

    /** Null until loaded. */
    val profile: StateFlow<UserProfile?> = _profile

    init {
        viewModelScope.launch { _profile.value = repository.profile.first() }
    }

    /** Saved on every change, so there is nothing to lose when leaving the screen. */
    fun change(transform: (UserProfile) -> UserProfile) {
        val old = _profile.value ?: return
        val new = transform(old)
        val moved = PromptBuilder.zone(old) != PromptBuilder.zone(new)
        _profile.value = new
        viewModelScope.launch {
            withContext(NonCancellable) {
                repository.update { new }
                // Tasks and repeating reminders come at a time of day.
                if (moved) alarms.forEach { it.rescheduleAll() }
            }
        }
    }
}
