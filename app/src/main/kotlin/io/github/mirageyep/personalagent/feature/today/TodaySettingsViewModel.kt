package io.github.mirageyep.personalagent.feature.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.domain.chat.ChatTarget
import io.github.mirageyep.personalagent.domain.chat.TargetResolver
import io.github.mirageyep.personalagent.domain.chat.ThreadSummarizer
import io.github.mirageyep.personalagent.domain.chat.UtilityModel
import io.github.mirageyep.personalagent.domain.journal.Journal
import io.github.mirageyep.personalagent.domain.llm.CostCalculator
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.ResolvedTarget
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.domain.today.BriefWriter
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class TodaySettingsState(
    val loading: Boolean = true,
    val day: Boolean = false,
    val dayText: Boolean = false,
    val moments: Boolean = false,
    val hiddenDays: Int = 0,
    /** The helper model for its sentences, and what they cost about in a month. */
    val dayHelper: String? = null,
    val dayTextCost: Double? = null,
    val journal: Boolean = false,
    /** The helper model that sums up the journal; null while no model can answer. */
    val helper: String? = null,
    /** What one summary costs about; null when the price is not known. */
    val summaryCost: Double? = null
)

@HiltViewModel
class TodaySettingsViewModel
@Inject
constructor(
    private val settings: SettingsRepository,
    models: ModelRepository,
    providers: ProviderRepository,
    private val journal: Journal,
    private val resolver: TargetResolver,
    private val utility: UtilityModel
) : ViewModel() {
    /** Asked again whenever a model, a provider or a choice changes. */
    val state: StateFlow<TodaySettingsState> =
        combine(
            settings.settings,
            journal.state,
            models.observeModels(),
            providers.observeProviders()
        ) { s, state, _, _ ->
            val helper = state.chat?.let { helper { resolver.resolve(it) } }
            val dayHelper = if (s.dayCard) helper { resolver.defaultTarget() } else null
            TodaySettingsState(
                loading = false,
                day = s.dayCard,
                dayText = s.dayText,
                moments = s.moments,
                hiddenDays = s.hiddenDays.size,
                dayHelper = dayHelper?.model?.displayName,
                dayTextCost =
                    dayHelper?.let {
                        cost(it, DAYS * BriefWriter.TYPICAL_INPUT, DAYS * BriefWriter.TYPICAL_OUTPUT)
                    },
                journal = s.journal,
                helper = helper?.model?.displayName,
                summaryCost =
                    helper?.let { cost(it, ThreadSummarizer.TYPICAL_INPUT, ThreadSummarizer.TYPICAL_OUTPUT) }
            )
        }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodaySettingsState())

    private suspend fun helper(chat: suspend () -> ChatTarget): ResolvedTarget? = try {
        utility.targetFor(chat().target)
    } catch (e: LlmError) {
        // No model, or no key for it.
        null
    }

    private fun cost(helper: ResolvedTarget, input: Int, output: Int): Double? =
        CostCalculator.cost(TokenUsage(inputTokens = input, outputTokens = output), helper.model.pricing)

    fun setDayText(on: Boolean) = viewModelScope.launch { settings.update { it.copy(dayText = on) } }

    fun setMoments(on: Boolean) = viewModelScope.launch {
        settings.update { it.copy(moments = on, dayClosedOn = null) }
    }

    fun showHiddenDays() = viewModelScope.launch { settings.update { it.copy(hiddenDays = emptySet()) } }

    private companion object {
        const val DAYS = 31
    }

    fun setDay(on: Boolean) = viewModelScope.launch { settings.update { it.copy(dayCard = on, dayClosedOn = null) } }

    /** [title] is for a journal that has to be made first. */
    fun setJournal(on: Boolean, title: String) {
        viewModelScope.launch { journal.setOn(on, title) }
    }
}
