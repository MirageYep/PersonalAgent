package io.github.mirageyep.personalagent.feature.providers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.model.GenerationDefaults
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.ModelSource
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.provider.ImportError
import io.github.mirageyep.personalagent.domain.provider.ImportReader
import io.github.mirageyep.personalagent.domain.provider.ImportResult
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ImportUiState(val result: ImportResult, val importing: Boolean = false)

@HiltViewModel(assistedFactory = ImportViewModel.Factory::class)
class ImportViewModel
@AssistedInject
constructor(
    @Assisted id: String,
    inbox: ImportInbox,
    private val providers: ProviderRepository,
    private val models: ModelRepository,
    private val clock: Clock,
    private val ids: IdGenerator
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(id: String): ImportViewModel
    }

    /** The text is taken once and only what was read from it is kept: enough for a rotation, nothing for the disk. */
    private val _state =
        MutableStateFlow(
            ImportUiState(inbox.take(id)?.let(ImportReader::read) ?: ImportResult.Failed(ImportError.GONE))
        )
    val state: StateFlow<ImportUiState> = _state.asStateFlow()
    private val done = Channel<Int>(Channel.BUFFERED)

    /** Emits the number of imported providers once saved. */
    val doneFlow = done.receiveAsFlow()

    /** Adds every provider as new (keys are never in an export; the user adds them afterwards). */
    fun confirm() = viewModelScope.launch {
        val ok = _state.value.result as? ImportResult.Ok ?: return@launch
        if (_state.value.importing) return@launch
        _state.update { it.copy(importing = true) }
        val now = clock.now()
        var order = (providers.observeProviders().first().maxOfOrNull { it.sortOrder } ?: -1) + 1
        for (p in ok.export.providers) {
            val id = ids.newId()
            providers.saveProvider(
                Provider(
                    id = id,
                    name = p.name,
                    presetId = p.presetId,
                    apiFormat = p.apiFormat,
                    baseUrl = p.baseUrl,
                    authScheme = p.auth.scheme,
                    authHeaderName = p.auth.headerName,
                    headers = p.headers,
                    options = p.options,
                    extraBody = p.extraBody,
                    enabled = true,
                    sortOrder = order++,
                    hasApiKey = false,
                    lastTest = null,
                    createdAt = now,
                    updatedAt = now
                )
            )
            models.saveModels(
                p.models.distinctBy { it.modelId }.mapIndexed { i, m ->
                    ModelConfig(
                        id = ids.newId(),
                        providerId = id,
                        modelId = m.modelId,
                        displayName = m.displayName,
                        capabilities = m.capabilities,
                        contextWindow = m.contextWindow,
                        maxOutputTokens = m.maxOutputTokens,
                        pricing = m.pricing,
                        defaults = GenerationDefaults(),
                        favorite = m.favorite,
                        enabled = m.enabled,
                        source = ModelSource.IMPORTED,
                        sortOrder = i,
                        createdAt = now,
                        updatedAt = now
                    )
                }
            )
        }
        done.send(ok.export.providers.size)
    }
}
