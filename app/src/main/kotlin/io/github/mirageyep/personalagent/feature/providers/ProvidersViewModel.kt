package io.github.mirageyep.personalagent.feature.providers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.llm.ConnectionStatus
import io.github.mirageyep.personalagent.domain.llm.ConnectionTestResult
import io.github.mirageyep.personalagent.domain.llm.LlmGateway
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.ProviderPreset
import io.github.mirageyep.personalagent.domain.provider.TransferCodec
import io.github.mirageyep.personalagent.domain.repository.CatalogRepository
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ProviderCardUi(
    val id: String,
    val name: String,
    val format: ApiFormat,
    val host: String,
    val active: Boolean,
    val modelCount: Int,
    val needsKey: Boolean,
    val lastTest: ConnectionTestResult?,
    val testing: Boolean
)

data class ProvidersUiState(
    val loading: Boolean = true,
    val cards: List<ProviderCardUi> = emptyList(),
    val defaultModelName: String? = null,
    val presets: List<ProviderPreset> = emptyList(),
    val now: Long = 0
)

sealed interface ProvidersEvent {
    data class OpenModels(val providerId: String) : ProvidersEvent

    data class RequestLanPermission(val providerId: String) : ProvidersEvent

    data class Export(val json: String) : ProvidersEvent
}

@HiltViewModel
class ProvidersViewModel
@Inject
constructor(
    private val providers: ProviderRepository,
    private val models: ModelRepository,
    private val settings: SettingsRepository,
    private val catalog: CatalogRepository,
    private val gateway: LlmGateway,
    private val clock: Clock,
    private val ids: IdGenerator
) : ViewModel() {
    private val testing = MutableStateFlow<Set<String>>(emptySet())
    private val events = Channel<ProvidersEvent>(Channel.BUFFERED)
    val eventFlow = events.receiveAsFlow()

    private val presets = flow { emit(runCatching { catalog.presets().presets }.getOrDefault(emptyList())) }

    val state: StateFlow<ProvidersUiState> =
        combine(providers.observeProviders(), models.observeModels(), settings.settings, testing, presets) {
                ps,
                ms,
                s,
                t,
                pr
            ->
            val active = ms.firstOrNull { it.id == s.activeModelRef }
            ProvidersUiState(
                loading = false,
                cards =
                    ps.sortedBy { it.sortOrder }.map { p ->
                        ProviderCardUi(
                            id = p.id,
                            name = p.name,
                            format = p.apiFormat,
                            host = ModelFormat.host(p.baseUrl),
                            active = active?.providerId == p.id,
                            modelCount = ms.count { it.providerId == p.id && it.enabled },
                            needsKey = p.authScheme != AuthScheme.NONE && !p.hasApiKey,
                            lastTest = p.lastTest,
                            testing = p.id in t
                        )
                    },
                defaultModelName = active?.displayName,
                presets = pr.filterNot { it.hidden },
                now = clock.now()
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProvidersUiState())

    /** Makes this provider's best model (favorite first, then list order) the default. */
    fun use(providerId: String) = viewModelScope.launch {
        val model = preferredModel(models.observeModels(providerId).first())
        if (model == null) {
            events.send(ProvidersEvent.OpenModels(providerId))
        } else {
            settings.update { it.withActiveModel(model.id) }
        }
    }

    fun test(providerId: String) = viewModelScope.launch {
        if (providerId in testing.value) return@launch
        testing.update { it + providerId }
        try {
            val resolved = providers.resolve(providerId) ?: return@launch
            val activeRef = settings.settings.first().activeModelRef
            val enabled = models.observeModels(providerId).first().filter { it.enabled }
            val probe = (enabled.firstOrNull { it.id == activeRef } ?: preferredModel(enabled))?.modelId
            val result = gateway.testConnection(resolved, probe)
            providers.recordTestResult(providerId, result)
            if (result.status ==
                ConnectionStatus.LAN_PERMISSION_NEEDED
            ) {
                events.send(ProvidersEvent.RequestLanPermission(providerId))
            }
        } finally {
            testing.update { it - providerId }
        }
    }

    fun onLanPermissionResult(providerId: String, granted: Boolean) {
        if (granted) test(providerId)
    }

    /** Copies the provider, its models and its secrets. [copyName] is the localized "X (copy)". */
    fun duplicate(providerId: String, copyName: String) = viewModelScope.launch {
        val p = providers.getProvider(providerId) ?: return@launch
        val all = providers.observeProviders().first()
        val now = clock.now()
        val newId = ids.newId()
        providers.saveProvider(
            p.copy(
                id = newId,
                name = copyName,
                sortOrder = (
                    all.maxOfOrNull {
                        it.sortOrder
                    } ?: -1
                    ) + 1,
                lastTest = null,
                createdAt = now,
                updatedAt = now
            )
        )
        providers.copySecrets(providerId, newId)
        models.saveModels(
            models.observeModels(providerId).first().map {
                it.copy(id = ids.newId(), providerId = newId, createdAt = now, updatedAt = now)
            }
        )
    }

    fun move(providerId: String, up: Boolean) = viewModelScope.launch {
        val list = providers.observeProviders().first().sortedBy { it.sortOrder }.toMutableList()
        val i = list.indexOfFirst { it.id == providerId }
        val j = if (up) i - 1 else i + 1
        if (i < 0 || j !in list.indices) return@launch
        list.add(j, list.removeAt(i))
        val now = clock.now()
        list.forEachIndexed { index, p ->
            if (p.sortOrder !=
                index
            ) {
                providers.saveProvider(p.copy(sortOrder = index, updatedAt = now))
            }
        }
    }

    fun delete(providerId: String) = viewModelScope.launch {
        val gone = models.observeModels(providerId).first().map { it.id }.toSet()
        providers.deleteProvider(providerId)
        settings.update { s ->
            s.copy(
                activeModelRef = s.activeModelRef.takeUnless { it in gone },
                utilityModelRef = s.utilityModelRef.takeUnless { it in gone },
                recentModelRefs = s.recentModelRefs.filterNot { it in gone }
            )
        }
    }

    /** Exports one provider, or all when [providerId] is null. Keys are never included. */
    fun export(providerId: String? = null) = viewModelScope.launch {
        val all = providers.observeProviders().first().sortedBy { it.sortOrder }.filter {
            providerId == null ||
                it.id == providerId
        }
        if (all.isEmpty()) return@launch
        val pairs = all.map { p -> p to models.observeModels(p.id).first().sortedBy { it.sortOrder } }
        events.send(ProvidersEvent.Export(TransferCodec.export(pairs, Instant.ofEpochMilli(clock.now()).toString())))
    }

    companion object {
        fun preferredModel(models: List<ModelConfig>): ModelConfig? = models.filter {
            it.enabled
        }.sortedWith(compareByDescending<ModelConfig> { it.favorite }.thenBy { it.sortOrder }).firstOrNull()
    }
}
