package io.github.mirageyep.personalagent.feature.providers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.llm.ConnectionStatus
import io.github.mirageyep.personalagent.domain.llm.ConnectionTestResult
import io.github.mirageyep.personalagent.domain.llm.LlmGateway
import io.github.mirageyep.personalagent.domain.llm.ResolvedProvider
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.CatalogModel
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.ModelSource
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.model.ProviderPreset
import io.github.mirageyep.personalagent.domain.provider.CapabilityResolver
import io.github.mirageyep.personalagent.domain.provider.DraftError
import io.github.mirageyep.personalagent.domain.provider.DraftField
import io.github.mirageyep.personalagent.domain.provider.ModelEntry
import io.github.mirageyep.personalagent.domain.provider.ModelInfo
import io.github.mirageyep.personalagent.domain.provider.ProviderDraft
import io.github.mirageyep.personalagent.domain.provider.ProviderValidator
import io.github.mirageyep.personalagent.domain.provider.asCode
import io.github.mirageyep.personalagent.domain.provider.asRows
import io.github.mirageyep.personalagent.domain.provider.withFormat
import io.github.mirageyep.personalagent.domain.provider.withNewModel
import io.github.mirageyep.personalagent.domain.repository.CatalogRepository
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the editor opens on: an existing provider, a preset, or a blank custom endpoint. */
data class EditorTarget(
    val providerId: String? = null,
    val presetId: String? = null,
    val customFormat: ApiFormat? = null
)

data class ProviderEditorUiState(
    val loading: Boolean = true,
    val isNew: Boolean = true,
    val draft: ProviderDraft = ProviderDraft(),
    /** Errors to show: fields the user touched, or all of them after a save attempt. */
    val errors: Map<DraftField, DraftError> = emptyMap(),
    /** How often Save or Test was refused because of them. */
    val refused: Int = 0,
    val presetName: String? = null,
    val keyHelpUrl: String? = null,
    val testing: Boolean = false,
    val testResult: ConnectionTestResult? = null,
    val saving: Boolean = false,
    val dirty: Boolean = false,
    val now: Long = 0
)

sealed interface EditorEvent {
    data class Saved(val providerId: String, val isNew: Boolean) : EditorEvent

    data object RequestLanPermission : EditorEvent
}

@HiltViewModel(assistedFactory = ProviderEditorViewModel.Factory::class)
class ProviderEditorViewModel
@AssistedInject
constructor(
    @Assisted private val target: EditorTarget,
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
        fun create(target: EditorTarget): ProviderEditorViewModel
    }

    private val _state = MutableStateFlow(ProviderEditorUiState())
    val state: StateFlow<ProviderEditorUiState> = _state.asStateFlow()
    private val events = Channel<EditorEvent>(Channel.BUFFERED)
    val eventFlow = events.receiveAsFlow()

    private val touched = mutableSetOf<DraftField>()
    private var submitted = false
    private var existing: Provider? = null
    private var preset: ProviderPreset? = null
    private var catalogModels: List<CatalogModel> = emptyList()

    /** Saved models that are switched off, and so not in the form. */
    private var switchedOff: List<ModelEntry> = emptyList()

    /** The id a new provider will have. Its tests use it too, so that they count for this provider. */
    private val newId = ids.newId()

    init {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        val presets = runCatching { catalog.presets().presets }.getOrDefault(emptyList())
        val saved = target.providerId?.let { providers.getProvider(it) }
        existing = saved
        preset = (saved?.presetId ?: target.presetId)?.let { id -> presets.firstOrNull { it.id == id } }
        catalogModels = runCatching { catalog.models().models }.getOrDefault(emptyList())
        val savedModels = saved?.let { usedModels(it.id) }.orEmpty()
        switchedOff =
            saved?.let { models.observeModels(it.id).first() }.orEmpty().filterNot { it.enabled }.map(ModelEntry::of)
        val draft =
            when {
                saved != null ->
                    ProviderDraft.fromProvider(
                        saved,
                        providers.apiKeyLast4(saved.id),
                        providers.storedSecretHeaders(saved.id)
                    )

                preset != null -> ProviderDraft.fromPreset(preset!!)

                else -> ProviderDraft.custom(target.customFormat ?: ApiFormat.OPENAI_CHAT)
            }.copy(
                models =
                    if (saved != null) {
                        savedModels
                    } else {
                        preset?.suggestedModels.orEmpty().map { ModelEntry.of(known(it.modelId)) }
                    },
                savedModels = savedModels
            )
        _state.value =
            ProviderEditorUiState(
                loading = false,
                isNew = saved == null,
                draft = draft,
                presetName = preset?.name?.takeUnless { preset!!.id.startsWith("custom-") },
                keyHelpUrl = preset?.keyHelpUrl,
                testResult = saved?.lastTest,
                now = clock.now()
            )
        // A preset whose URL must be edited (LAN hosts) shows that field's problem straight away.
        if (saved == null && preset?.requiresBaseUrlEdit == true) touched += DraftField.BASE_URL
        refreshErrors()
    }

    /** Applies an edit; [field] marks which field was touched so its error can show. */
    fun edit(field: DraftField? = null, transform: (ProviderDraft) -> ProviderDraft) {
        field?.let { touched += it }
        _state.update { it.copy(draft = transform(it.draft), dirty = true) }
        refreshErrors()
    }

    fun setFormat(format: ApiFormat) = edit { it.withFormat(format) }

    /** What can be said about the model [id] without asking the provider. */
    private fun known(id: String): ModelInfo = CapabilityResolver.known(id, preset, catalogModels)

    private suspend fun usedModels(providerId: String): List<ModelEntry> =
        models.observeModels(providerId).first().filter { it.enabled }.sortedBy { it.sortOrder }.map(ModelEntry::of)

    /** The model [id] for the form: as it was when it was switched off, or else with what is known about it. */
    private fun entry(id: String): ModelEntry = switchedOff.firstOrNull { it.id == id } ?: ModelEntry.of(known(id))

    /** Adds the model whose ID was typed. */
    fun addModel() = _state.update { s -> s.copy(draft = s.draft.withNewModel(::entry)) }

    /** Shows the models as code, or as rows again. Looking at them is no change. */
    fun showCode(on: Boolean) {
        if (on == (_state.value.draft.modelsCode != null)) return
        // Rows cannot show code with a mistake in it, so the mistake shows.
        if (!on) touched += DraftField.MODELS
        _state.update { s ->
            s.copy(draft = if (on) s.draft.asCode(::entry) else s.draft.asRows())
        }
        refreshErrors()
    }

    private fun refreshErrors() = _state.update { s ->
        val all = ProviderValidator.validate(s.draft)
        s.copy(errors = if (submitted) all else all.filterKeys { it in touched })
    }

    /** Validates everything; true when the draft can be saved or tested. */
    private fun validateAll(): Boolean {
        submitted = true
        refreshErrors()
        if (_state.value.errors.isEmpty()) return true
        _state.update { it.copy(refused = it.refused + 1) }
        return false
    }

    fun save() = viewModelScope.launch {
        if (_state.value.saving) return@launch
        // Whoever typed an ID and saves wants that model.
        addModel()
        if (!validateAll()) return@launch
        _state.update { it.copy(saving = true) }
        val draft = _state.value.draft
        val now = clock.now()
        val old = existing
        val id = old?.id ?: newId
        val sortOrder =
            old?.sortOrder ?: ((providers.observeProviders().first().maxOfOrNull { it.sortOrder } ?: -1) + 1)
        val provider = ProviderValidator.toProvider(
            draft,
            id,
            sortOrder,
            old?.createdAt ?: now,
            now
        ).copy(lastTest = old?.lastTest)
        providers.saveProvider(provider)

        val secrets = ProviderValidator.secretChanges(draft)
        if (secrets.clearApiKey) providers.setApiKey(id, null)
        secrets.apiKey?.let { providers.setApiKey(id, it) }
        secrets.headers.forEach { (name, value) -> providers.setSecretHeader(id, name, value) }
        val keptSecretHeaders = provider.headers.filter { it.secret }.map { it.name }.toSet()
        providers.storedSecretHeaders(id).filterNot {
            it in keptSecretHeaders
        }.forEach { providers.setSecretHeader(id, it, null) }

        saveModels(id, draft.models, now)
        existing = providers.getProvider(id)
        val savedModels = usedModels(id)
        _state.update {
            it.copy(saving = false, dirty = false, isNew = false, draft = it.draft.copy(savedModels = savedModels))
        }
        events.send(EditorEvent.Saved(id, isNew = old == null))
    }

    /**
     * Adds the models that are new and changes those that say something else now. One that is not among [entries] stays
     * as it is. Of those that can be used only from now on, the preset's default or else the first becomes the default if
     * none is set.
     */
    private suspend fun saveModels(providerId: String, entries: List<ModelEntry>, now: Long) {
        val rows = models.observeModels(providerId).first().associateBy { it.modelId }
        val suggested = preset?.suggestedModels.orEmpty().map { it.modelId }
        var order = rows.values.maxOfOrNull { it.sortOrder } ?: -1
        val changed = mutableListOf<ModelConfig>()
        val usable = mutableListOf<ModelConfig>()
        for (entry in entries) {
            val row = rows[entry.id]
            if (row != null) {
                val model = entry.applyTo(row)
                if (model != row) (if (row.enabled) changed else usable) += model.copy(updatedAt = now)
            } else {
                val source = if (entry.id in suggested) ModelSource.PRESET else ModelSource.MANUAL
                val model =
                    CapabilityResolver.newModel(known(entry.id), ids.newId(), providerId, source, ++order, now)
                usable += entry.applyTo(model)
            }
        }
        if (changed.isNotEmpty() || usable.isNotEmpty()) models.saveModels(changed + usable)
        val first = usable.firstOrNull { it.modelId == preset?.defaultModelId } ?: usable.firstOrNull() ?: return
        settings.update { s -> if (s.activeModelRef == null) s.withActiveModel(first.id) else s }
    }

    /** Tests the draft as typed, without saving it. Stored secrets are used for fields left empty. */
    fun test() = viewModelScope.launch {
        if (_state.value.testing || !validateAll()) return@launch
        _state.update { it.copy(testing = true) }
        try {
            val draft = _state.value.draft
            val stored = existing?.let { providers.resolve(it.id) }
            val provider = ProviderValidator.toProvider(draft, existing?.id ?: newId, 0, 0, clock.now())
            val typedKey = draft.apiKeyInput.trim().takeIf { it.isNotEmpty() }
            val key = typedKey ?: stored?.apiKey?.takeUnless { draft.clearStoredKey }
            val headers =
                draft.headers.filter { it.secret && it.name.isNotBlank() }.mapNotNull { h ->
                    val v = h.value.ifEmpty { stored?.secretHeaders?.get(h.name.trim()).orEmpty() }
                    v.takeIf { it.isNotEmpty() }?.let { h.name.trim() to it }
                }.toMap()
            val typed = draft.models.map { it.id }
            val probe =
                existing?.let { e -> ProvidersViewModel.preferredModel(models.observeModels(e.id).first())?.modelId }
                    ?: preset?.defaultModelId?.takeIf { typed.isEmpty() || it in typed }
                    ?: typed.firstOrNull()
            val result = gateway.testConnection(ResolvedProvider(provider, key, headers), probe)
            existing?.let { providers.recordTestResult(it.id, result) }
            _state.update { it.copy(testResult = result, now = clock.now()) }
            if (result.status == ConnectionStatus.LAN_PERMISSION_NEEDED) events.send(EditorEvent.RequestLanPermission)
        } finally {
            _state.update { it.copy(testing = false) }
        }
    }

    fun onLanPermissionResult(granted: Boolean) {
        if (granted) test()
    }
}
