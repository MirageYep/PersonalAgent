package io.github.mirageyep.personalagent.feature.providers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.LlmGateway
import io.github.mirageyep.personalagent.domain.model.CatalogModel
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.ModelSource
import io.github.mirageyep.personalagent.domain.model.PresetModel
import io.github.mirageyep.personalagent.domain.provider.CapabilityResolver
import io.github.mirageyep.personalagent.domain.provider.ModelMerge
import io.github.mirageyep.personalagent.domain.provider.PickerItem
import io.github.mirageyep.personalagent.domain.repository.CatalogRepository
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ModelRowUi(
    val model: ModelConfig,
    val isDefault: Boolean,
    /** The last fetch succeeded and did not list this id. Never deleted automatically. */
    val missing: Boolean
)

data class PickerUi(
    val loading: Boolean = true,
    val items: List<PickerItem> = emptyList(),
    val selected: Set<String> = emptySet(),
    /** Fetch failure (provider message or error code); the picker then offers saved and suggested models. */
    val error: String? = null
)

data class ModelsUiState(
    val loading: Boolean = true,
    val providerName: String = "",
    val rows: List<ModelRowUi> = emptyList(),
    val picker: PickerUi? = null
)

@HiltViewModel(assistedFactory = ModelsViewModel.Factory::class)
class ModelsViewModel
@AssistedInject
constructor(
    @Assisted private val providerId: String,
    private val providers: ProviderRepository,
    private val models: ModelRepository,
    private val settings: SettingsRepository,
    private val catalog: CatalogRepository,
    private val gateway: LlmGateway,
    private val clock: Clock,
    private val ids: IdGenerator
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(providerId: String): ModelsViewModel
    }

    private val picker = MutableStateFlow<PickerUi?>(null)
    private val missing = MutableStateFlow<Set<String>>(emptySet())
    private val providerName = providers.observeProviders().map { ps ->
        ps.firstOrNull { it.id == providerId }?.name.orEmpty()
    }

    val state: StateFlow<ModelsUiState> =
        combine(providerName, models.observeModels(providerId), settings.settings, picker, missing) {
                name,
                ms,
                s,
                p,
                miss
            ->
            ModelsUiState(
                loading = false,
                providerName = name,
                rows = ms.sortedBy {
                    it.sortOrder
                }.map { ModelRowUi(it, it.id == s.activeModelRef, it.modelId in miss) },
                picker = p
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ModelsUiState())

    private suspend fun hints(): Pair<List<PresetModel>, List<CatalogModel>> {
        val presetId = providers.getProvider(providerId)?.presetId
        val preset = runCatching { catalog.presets().presets.firstOrNull { it.id == presetId } }.getOrNull()
        // Same-preset catalog entries go last so they win when ids collide.
        val cat = runCatching { catalog.models().models }.getOrDefault(emptyList()).sortedBy { it.presetId == presetId }
        return preset?.suggestedModels.orEmpty() to cat
    }

    /** Fetches the provider's model list and opens the picker. On failure the picker still opens with known models. */
    fun fetch() = viewModelScope.launch {
        picker.value = PickerUi(loading = true)
        val existing = models.observeModels(providerId).first()
        val (presetModels, cat) = hints()
        val resolved = providers.resolve(providerId)
        var error: String? = null
        val remote =
            try {
                resolved?.let { gateway.listModels(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: LlmError) {
                error = e.message?.takeIf { it.isNotBlank() } ?: e.code
                null
            } catch (e: Exception) {
                error = e.message ?: e::class.simpleName
                null
            }
        if (remote !=
            null
        ) {
            missing.value = existing.map { it.modelId }.filter { id -> remote.none { it.id == id } }.toSet()
        }
        val items = ModelMerge.buildPicker(existing, remote, presetModels, cat)
        picker.value =
            PickerUi(
                loading = false,
                items = items,
                selected = items.filter {
                    it.selected
                }.map { it.modelId }.toSet(),
                error = error
            )
    }

    fun togglePick(modelId: String) = picker.update { p ->
        p?.copy(selected = if (modelId in p.selected) p.selected - modelId else p.selected + modelId)
    }

    fun setAllPicked(modelIds: Collection<String>, picked: Boolean) = picker.update { p ->
        p?.copy(selected = if (picked) p.selected + modelIds else p.selected - modelIds.toSet())
    }

    fun closePicker() {
        picker.value = null
    }

    fun applyPicker() = viewModelScope.launch {
        val p = picker.value ?: return@launch
        add(ModelMerge.apply(p.items, p.selected, providerId, clock.now(), ids::newId))
        picker.value = null
    }

    /** Adds a model by id (or re-enables a saved one). */
    fun addManual(modelId: String) = viewModelScope.launch {
        val id = modelId.trim()
        if (id.isEmpty()) return@launch
        val existing = models.observeModels(providerId).first()
        existing.firstOrNull { it.modelId == id }?.let {
            add(listOf(it.copy(enabled = true, updatedAt = clock.now())))
            return@launch
        }
        val (presetModels, cat) = hints()
        val info = CapabilityResolver.resolve(
            id,
            presetModels.firstOrNull { it.modelId == id },
            cat.lastOrNull {
                it.modelId ==
                    id
            }
        )
        val order = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
        add(
            listOf(CapabilityResolver.newModel(info, ids.newId(), providerId, ModelSource.MANUAL, order, clock.now()))
        )
    }

    /** Saves models the user picked. The first one becomes the default when there is none, so chatting can start. */
    private suspend fun add(rows: List<ModelConfig>) {
        models.saveModels(rows)
        val first = rows.filter { it.enabled }.minByOrNull { it.sortOrder } ?: return
        settings.update { s -> if (s.activeModelRef == null) s.withActiveModel(first.id) else s }
    }

    fun setEnabled(model: ModelConfig, enabled: Boolean) = viewModelScope.launch {
        models.saveModels(listOf(model.copy(enabled = enabled, updatedAt = clock.now())))
        if (!enabled) clearRefs(setOf(model.id), keepRecents = true)
    }

    fun toggleFavorite(model: ModelConfig) = viewModelScope.launch { models.setFavorite(model.id, !model.favorite) }

    fun useAsDefault(model: ModelConfig) = viewModelScope.launch {
        if (!model.enabled) models.saveModels(listOf(model.copy(enabled = true, updatedAt = clock.now())))
        settings.update { it.withActiveModel(model.id) }
    }

    fun move(model: ModelConfig, up: Boolean) = viewModelScope.launch {
        val list = models.observeModels(providerId).first().sortedBy { it.sortOrder }.toMutableList()
        val i = list.indexOfFirst { it.id == model.id }
        val j = if (up) i - 1 else i + 1
        if (i < 0 || j !in list.indices) return@launch
        list.add(j, list.removeAt(i))
        val now = clock.now()
        models.saveModels(
            list.mapIndexedNotNull { index, m ->
                if (m.sortOrder !=
                    index
                ) {
                    m.copy(sortOrder = index, updatedAt = now)
                } else {
                    null
                }
            }
        )
    }

    fun delete(model: ModelConfig) = viewModelScope.launch {
        clearRefs(setOf(model.id), keepRecents = false)
        models.deleteModel(model.id)
        missing.update { it - model.modelId }
    }

    /** Saves user edits from the model editor. */
    fun save(model: ModelConfig) =
        viewModelScope.launch { models.saveModels(listOf(model.copy(updatedAt = clock.now()))) }

    private suspend fun clearRefs(gone: Set<String>, keepRecents: Boolean) = settings.update { s ->
        s.copy(
            activeModelRef = s.activeModelRef.takeUnless { it in gone },
            utilityModelRef = s.utilityModelRef.takeUnless { it in gone },
            recentModelRefs = if (keepRecents) s.recentModelRefs else s.recentModelRefs.filterNot { it in gone }
        )
    }
}
