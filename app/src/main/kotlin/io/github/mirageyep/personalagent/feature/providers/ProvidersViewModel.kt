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
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.model.ProviderPreset
import io.github.mirageyep.personalagent.domain.provider.TransferCodec
import io.github.mirageyep.personalagent.domain.repository.CatalogRepository
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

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
    val now: Long = 0,
    /** Two or more can be tested. */
    val canTestAll: Boolean = false,
    val testingAll: Boolean = false
)

sealed interface ProvidersEvent {
    data class OpenModels(val providerId: String) : ProvidersEvent

    /** Tests that met a blocked local network; [probe] is whether they send a prompt. */
    data class RequestLanPermission(val providerIds: List<String>, val probe: Boolean) : ProvidersEvent

    /** "Test all" is through: [connected] of [tested] sent their model list. */
    data class Tested(val connected: Int, val tested: Int) : ProvidersEvent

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
    /** The providers being tested, by their own button or by [testAll], and whether that is running. */
    private data class Tests(val ids: Set<String> = emptySet(), val all: Boolean = false)

    private val tests = MutableStateFlow(Tests())
    private var allTests: Job? = null
    private val events = Channel<ProvidersEvent>(Channel.BUFFERED)
    val eventFlow = events.receiveAsFlow()

    private val presets = flow { emit(runCatching { catalog.presets().presets }.getOrDefault(emptyList())) }

    val state: StateFlow<ProvidersUiState> =
        combine(providers.observeProviders(), models.observeModels(), settings.settings, tests, presets) {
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
                            needsKey = p.needsKey,
                            lastTest = p.lastTest,
                            testing = p.id in t.ids
                        )
                    },
                defaultModelName = active?.displayName,
                presets = pr.filterNot { it.hidden },
                now = clock.now(),
                canTestAll = ps.count { it.canTest } > 1,
                testingAll = t.all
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

    /** Reads the model list and, if the provider has a model, also sends it a short prompt. */
    fun test(providerId: String) = viewModelScope.launch {
        if (testOne(providerId, probe = true)?.status == ConnectionStatus.LAN_PERMISSION_NEEDED) {
            events.send(ProvidersEvent.RequestLanPermission(listOf(providerId), probe = true))
        }
    }

    /** Only reads the model lists, so it uses no tokens. Whoever is off or needs a key is left out. */
    fun testAll() = testAll(only = null)

    private fun testAll(only: List<String>?) {
        if (allTests?.isActive == true) return
        val stopped = allTests
        allTests =
            viewModelScope.launch {
                // Requests that were just stopped may still be ending, and would be passed over.
                stopped?.join()
                tests.update { it.copy(all = true) }
                try {
                    val list =
                        providers.observeProviders().first()
                            .filter { it.canTest && (only == null || it.id in only) }
                            .sortedBy { it.sortOrder }
                    val turns = Semaphore(TESTS_AT_ONCE)
                    val results =
                        list.map { p ->
                            async { turns.withPermit { testOne(p.id, probe = false) }?.let { p.id to it } }
                        }
                            .awaitAll()
                            .filterNotNull()
                    if (results.isEmpty()) return@launch
                    fun with(status: ConnectionStatus) = results.filter { it.second.status == status }.map { it.first }
                    events.send(ProvidersEvent.Tested(with(ConnectionStatus.OK).size, results.size))
                    val blocked = with(ConnectionStatus.LAN_PERMISSION_NEEDED)
                    if (blocked.isNotEmpty()) events.send(ProvidersEvent.RequestLanPermission(blocked, probe = false))
                } finally {
                    tests.update { it.copy(all = false) }
                }
            }
    }

    /** What has finished stays; the others keep their earlier result. */
    fun stopTests() {
        allTests?.cancel()
    }

    /** Null when the provider is already being tested, or was deleted. */
    private suspend fun testOne(providerId: String, probe: Boolean): ConnectionTestResult? {
        val before = tests.getAndUpdate { it.copy(ids = it.ids + providerId) }
        if (providerId in before.ids) return null
        try {
            val resolved = providers.resolve(providerId) ?: return null
            val result = gateway.testConnection(resolved, if (probe) probeModel(providerId) else null)
            providers.recordTestResult(providerId, result)
            return result
        } finally {
            tests.update { it.copy(ids = it.ids - providerId) }
        }
    }

    private suspend fun probeModel(providerId: String): String? {
        val activeRef = settings.settings.first().activeModelRef
        val enabled = models.observeModels(providerId).first().filter { it.enabled }
        return (enabled.firstOrNull { it.id == activeRef } ?: preferredModel(enabled))?.modelId
    }

    fun onLanPermissionResult(providerIds: List<String>, probe: Boolean, granted: Boolean) {
        if (!granted) return
        if (probe) providerIds.forEach { test(it) } else testAll(providerIds)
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
        private const val TESTS_AT_ONCE = 3

        private val Provider.needsKey get() = authScheme != AuthScheme.NONE && !hasApiKey

        private val Provider.canTest get() = enabled && !needsKey

        fun preferredModel(models: List<ModelConfig>): ModelConfig? = models.filter {
            it.enabled
        }.sortedWith(compareByDescending<ModelConfig> { it.favorite }.thenBy { it.sortOrder }).firstOrNull()
    }
}
