package io.github.mirageyep.personalagent.feature.providers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.GenerationDefaults
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.ModelSource
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.provider.ExportedModel
import io.github.mirageyep.personalagent.domain.provider.ExportedProvider
import io.github.mirageyep.personalagent.domain.provider.ImportError
import io.github.mirageyep.personalagent.domain.provider.ImportReader
import io.github.mirageyep.personalagent.domain.provider.ImportResult
import io.github.mirageyep.personalagent.domain.provider.ImportedKey
import io.github.mirageyep.personalagent.domain.repository.CatalogRepository
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ImportUiState(
    /** Null until the text was read. */
    val result: ImportResult? = null,
    /** Whether the key that came with a link is stored too. */
    val saveKey: Boolean = true,
    val importing: Boolean = false,
    /** The key could not be stored, so nothing was added. */
    val keyFailed: Boolean = false
)

@HiltViewModel(assistedFactory = ImportViewModel.Factory::class)
class ImportViewModel
@AssistedInject
constructor(
    @Assisted id: String,
    inbox: ImportInbox,
    private val providers: ProviderRepository,
    private val models: ModelRepository,
    private val catalog: CatalogRepository,
    private val clock: Clock,
    private val ids: IdGenerator
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(id: String): ImportViewModel
    }

    private val _state = MutableStateFlow(ImportUiState())
    val state: StateFlow<ImportUiState> = _state.asStateFlow()
    private val done = Channel<String?>(Channel.BUFFERED)

    /** Emits once everything is saved: the provider that is ready for fetching its models, or null. */
    val doneFlow = done.receiveAsFlow()

    init {
        // The text is taken once and only what was read from it is kept: enough for a rotation, nothing for the disk.
        val text = inbox.take(id)
        viewModelScope.launch {
            val result = if (text == null) ImportResult.Failed(ImportError.GONE) else read(text)
            _state.update { it.copy(result = result) }
        }
    }

    private suspend fun read(text: String) = ImportReader.read(
        text,
        presets = runCatching { catalog.presets().presets }.getOrDefault(emptyList()),
        catalog = runCatching { catalog.models().models }.getOrDefault(emptyList())
    )

    fun setSaveKey(save: Boolean) = _state.update { it.copy(saveKey = save, keyFailed = false) }

    /** Adds every provider as new. A key is stored only here, and only if the user left that on. */
    fun confirm() {
        val ok = _state.value.result as? ImportResult.Ok ?: return
        if (_state.value.importing) return
        _state.update { it.copy(importing = true, keyFailed = false) }
        val key = ok.key?.takeIf { _state.value.saveKey }
        // Leaving the page does not stop it halfway, with a provider but without its key.
        viewModelScope.launch { withContext(NonCancellable) { add(ok.export.providers, key) } }
    }

    /** [key] belongs to the only provider: just links have one, and a link holds one provider. */
    private suspend fun add(list: List<ExportedProvider>, key: ImportedKey?) {
        val now = clock.now()
        val firstOrder = (providers.observeProviders().first().maxOfOrNull { it.sortOrder } ?: -1) + 1
        val added = list.mapIndexed { i, p -> p.toProvider(ids.newId(), firstOrder + i, now) }
        for ((provider, source) in added.zip(list)) {
            providers.saveProvider(provider)
            if (key != null && !store(key, provider.id)) {
                providers.deleteProvider(provider.id)
                _state.update { it.copy(importing = false, keyFailed = true) }
                return
            }
            models.saveModels(
                source.models.distinctBy {
                    it.modelId
                }.mapIndexed { i, m -> m.toModel(provider.id, i, now) }
            )
        }
        val canFetch = list.singleOrNull()?.let {
            it.models.isEmpty() &&
                (key != null || it.auth.scheme == AuthScheme.NONE)
        }
        done.send(if (canFetch == true) added.single().id else null)
    }

    /** False if this device cannot encrypt it, for example because its keystore is damaged. */
    private suspend fun store(key: ImportedKey, providerId: String): Boolean = try {
        providers.setApiKey(providerId, key.reveal())
        true
    } catch (e: Exception) {
        false
    }

    private fun ExportedProvider.toProvider(id: String, sortOrder: Int, now: Long) = Provider(
        id = id,
        name = name,
        presetId = presetId,
        apiFormat = apiFormat,
        baseUrl = baseUrl,
        authScheme = auth.scheme,
        authHeaderName = auth.headerName,
        headers = headers,
        options = options,
        extraBody = extraBody,
        enabled = true,
        sortOrder = sortOrder,
        hasApiKey = false,
        lastTest = null,
        createdAt = now,
        updatedAt = now
    )

    private fun ExportedModel.toModel(providerId: String, sortOrder: Int, now: Long) = ModelConfig(
        id = ids.newId(),
        providerId = providerId,
        modelId = modelId,
        displayName = displayName,
        capabilities = capabilities,
        contextWindow = contextWindow,
        maxOutputTokens = maxOutputTokens,
        pricing = pricing,
        defaults = GenerationDefaults(),
        favorite = favorite,
        enabled = enabled,
        source = ModelSource.IMPORTED,
        sortOrder = sortOrder,
        createdAt = now,
        updatedAt = now
    )
}
