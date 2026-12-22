package io.github.mirageyep.personalagent.feature.usage

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.DefaultDispatcher
import io.github.mirageyep.personalagent.core.common.IoDispatcher
import io.github.mirageyep.personalagent.domain.chat.PromptBuilder
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.ProfileRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.UsageRepository
import io.github.mirageyep.personalagent.domain.usage.UsageCsv
import io.github.mirageyep.personalagent.domain.usage.UsageDays
import io.github.mirageyep.personalagent.domain.usage.UsageRange
import io.github.mirageyep.personalagent.domain.usage.UsageSummary
import java.io.IOException
import java.io.OutputStream
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The numbers of one range. */
data class UsageReport(val range: UsageRange, val days: UsageDays, val summary: UsageSummary)

data class UsageUiState(
    val range: UsageRange = UsageRange.MONTH,
    /** Null before the first numbers. While another range loads, the old one stays. */
    val report: UsageReport? = null,
    /** No call was ever recorded. */
    val empty: Boolean = false,
    val exporting: Boolean = false,
    /** When a price was last saved from the public lists. */
    val pricesUpdatedAt: Long? = null
)

@HiltViewModel
class UsageViewModel
@Inject
constructor(
    private val usage: UsageRepository,
    private val models: ModelRepository,
    private val providers: ProviderRepository,
    profile: ProfileRepository,
    private val clock: Clock,
    private val saved: SavedStateHandle,
    @DefaultDispatcher dispatcher: CoroutineDispatcher,
    @param:IoDispatcher private val io: CoroutineDispatcher
) : ViewModel() {
    // Saved, so that an export is still of the chosen range when the app was closed behind the file picker.
    private val range = saved.getStateFlow(RANGE, UsageRange.MONTH)
    private val exporting = MutableStateFlow(false)

    private val results = Channel<Boolean>(Channel.BUFFERED)

    /** Whether an export worked, once each. */
    val exported: Flow<Boolean> = results.receiveAsFlow()

    /** Null while no call was ever recorded. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val report: Flow<UsageReport?> =
        combine(
            range,
            profile.profile.map { PromptBuilder.zone(it) }.distinctUntilChanged(),
            usage.observeFirst().distinctUntilChanged(),
            ::Triple
        ).flatMapLatest { (range, zone, firstCall) ->
            if (firstCall == null) {
                flowOf(null)
            } else {
                val days = UsageDays.of(range, clock.now(), zone, firstCall)
                combine(
                    usage.observeSums(days.stretches),
                    models.observeModels(),
                    providers.observeProviders()
                ) { sums, models, providers ->
                    UsageReport(range, days, UsageSummary.of(sums, days, models, providers))
                }
            }
        }.flowOn(dispatcher)

    val state: StateFlow<UsageUiState> =
        combine(range, report, exporting, models.observeModels()) { range, report, exporting, models ->
            UsageUiState(
                range,
                report,
                empty = report == null,
                exporting = exporting,
                pricesUpdatedAt = models.mapNotNull { it.pricingUpdatedAt }.maxOrNull()
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UsageUiState())

    fun select(range: UsageRange) {
        saved[RANGE] = range
    }

    /** Writes the calls of the chosen range to [target] as CSV. */
    fun export(target: () -> OutputStream?) {
        if (!exporting.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            val ok =
                try {
                    // Leaving the page must not stop this: nobody would notice a list that ends early.
                    withContext(NonCancellable + io) {
                        val report = state.first { it.empty || it.report?.range == it.range }.report
                        write(report?.days ?: throw IOException("no calls"), target)
                    }
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) { // a full disk, or a file provider that went away
                    false
                } finally {
                    exporting.value = false
                }
            results.send(ok)
        }
    }

    private suspend fun write(days: UsageDays, target: () -> OutputStream?) {
        val csv = UsageCsv(days.zone, models.observeModels().first(), providers.observeProviders().first())
        val out = target() ?: throw IOException("no stream")
        out.bufferedWriter().use { writer ->
            writer.write(UsageCsv.header)
            var page = usage.page(days.from, days.until, after = null, PAGE)
            while (page.isNotEmpty()) {
                page.forEach { writer.write(csv.line(it)) }
                page = usage.page(days.from, days.until, after = page.last(), PAGE)
            }
        }
    }

    private companion object {
        const val RANGE = "range"
        const val PAGE = 1_000
    }
}
