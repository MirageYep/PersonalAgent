package io.github.mirageyep.personalagent.feature.usage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.DefaultDispatcher
import io.github.mirageyep.personalagent.domain.chat.PromptBuilder
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.ProfileRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.UsageRepository
import io.github.mirageyep.personalagent.domain.usage.UsageDays
import io.github.mirageyep.personalagent.domain.usage.UsageRange
import io.github.mirageyep.personalagent.domain.usage.UsageSummary
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** The numbers of one range. */
data class UsageReport(val range: UsageRange, val days: UsageDays, val summary: UsageSummary)

data class UsageUiState(
    val range: UsageRange = UsageRange.MONTH,
    /** Null before the first numbers. While another range loads, the old one stays. */
    val report: UsageReport? = null,
    /** No call was ever recorded. */
    val empty: Boolean = false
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
    @DefaultDispatcher dispatcher: CoroutineDispatcher
) : ViewModel() {
    private val range = MutableStateFlow(UsageRange.MONTH)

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
        combine(range, report) { range, report -> UsageUiState(range, report, empty = report == null) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UsageUiState())

    fun select(range: UsageRange) {
        this.range.value = range
    }
}
