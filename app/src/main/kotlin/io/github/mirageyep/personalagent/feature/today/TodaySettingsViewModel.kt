package io.github.mirageyep.personalagent.feature.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.domain.chat.TargetResolver
import io.github.mirageyep.personalagent.domain.chat.ThreadSummarizer
import io.github.mirageyep.personalagent.domain.chat.UtilityModel
import io.github.mirageyep.personalagent.domain.journal.Journal
import io.github.mirageyep.personalagent.domain.llm.CostCalculator
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.ResolvedTarget
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class TodaySettingsState(
    val loading: Boolean = true,
    val day: Boolean = false,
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
            val helper = state.chat?.let { helper(it) }
            TodaySettingsState(
                loading = false,
                day = s.dayCard,
                journal = s.journal,
                helper = helper?.model?.displayName,
                summaryCost = helper?.let { cost(it) }
            )
        }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodaySettingsState())

    private suspend fun helper(chat: Conversation): ResolvedTarget? = try {
        utility.targetFor(resolver.resolve(chat).target)
    } catch (e: LlmError) {
        // No model, or no key for it.
        null
    }

    private fun cost(helper: ResolvedTarget): Double? = CostCalculator.cost(
        TokenUsage(
            inputTokens = ThreadSummarizer.TYPICAL_INPUT,
            outputTokens = ThreadSummarizer.TYPICAL_OUTPUT
        ),
        helper.model.pricing
    )

    fun setDay(on: Boolean) = viewModelScope.launch { settings.update { it.copy(dayCard = on, dayClosedOn = null) } }

    /** [title] is for a journal that has to be made first. */
    fun setJournal(on: Boolean, title: String) {
        viewModelScope.launch { journal.setOn(on, title) }
    }
}
