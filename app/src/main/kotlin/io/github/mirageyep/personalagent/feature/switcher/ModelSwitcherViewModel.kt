package io.github.mirageyep.personalagent.feature.switcher

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mirageyep.personalagent.domain.chat.FavoriteModels
import io.github.mirageyep.personalagent.domain.chat.TargetSelection
import io.github.mirageyep.personalagent.domain.chat.defaultFor
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.PersonaRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SwitcherModel(
    /** Model ref: the saved model row id. */
    val ref: String,
    val name: String,
    val modelId: String,
    val providerName: String,
    val capabilities: ModelCapabilities,
    val contextWindow: Int?,
    val pricing: ModelPricing?
)

data class SwitcherGroup(val providerId: String, val providerName: String, val models: List<SwitcherModel>)

/** The current choice in one scope (this thread, or the global default). */
data class SwitcherChoice(
    val ref: String? = null,
    /** Efforts the chosen model accepts; empty hides the selector. */
    val efforts: List<ReasoningEffort> = emptyList(),
    /** Null means "not set here", or a level that the chosen model does not take. */
    val effort: ReasoningEffort? = null,
    /** The level that is used while [effort] is null; null when the provider decides. */
    val defaultEffort: ReasoningEffort? = null
)

data class SwitcherUiState(
    val loading: Boolean = true,
    val favorites: List<SwitcherModel> = emptyList(),
    val recents: List<SwitcherModel> = emptyList(),
    val groups: List<SwitcherGroup> = emptyList(),
    val default: SwitcherChoice = SwitcherChoice(),
    /** Set when opened from a conversation. */
    val thread: SwitcherChoice? = null
) {
    val isEmpty: Boolean get() = !loading && groups.isEmpty()
}

/** [conversationId] is null when opened from Today, where only the global default can change. */
@HiltViewModel(assistedFactory = ModelSwitcherViewModel.Factory::class)
class ModelSwitcherViewModel
@AssistedInject
constructor(
    @Assisted private val conversationId: String?,
    providers: ProviderRepository,
    models: ModelRepository,
    personas: PersonaRepository,
    private val conversations: ConversationRepository,
    private val settings: SettingsRepository
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(conversationId: String?): ModelSwitcherViewModel
    }

    private val conversation = conversationId?.let { conversations.observeConversation(it) } ?: flowOf(null)

    val state: StateFlow<SwitcherUiState> =
        combine(
            providers.observeProviders(),
            models.observeModels(),
            settings.settings,
            conversation,
            personas.observePersonas()
        ) { ps, ms, s, c, people ->
            val byRef = LinkedHashMap<String, SwitcherModel>()
            val groups =
                ps.filter { it.enabled }.sortedBy { it.sortOrder }.mapNotNull { p ->
                    val list =
                        ms.filter { it.providerId == p.id && it.enabled }.sortedBy { it.sortOrder }.map { m ->
                            SwitcherModel(
                                m.id,
                                m.displayName,
                                m.modelId,
                                p.name,
                                m.capabilities,
                                m.contextWindow,
                                m.pricing
                            ).also { byRef[m.id] = it }
                        }
                    list.takeIf { it.isNotEmpty() }?.let { SwitcherGroup(p.id, p.name, it) }
                }

            fun choice(ref: String?, effort: ReasoningEffort?): SwitcherChoice {
                val caps = ref?.let { byRef[it] }?.capabilities
                return SwitcherChoice(ref, caps?.offeredEfforts.orEmpty(), effort?.takeIf { caps?.accepts(it) == true })
            }
            SwitcherUiState(
                loading = false,
                favorites = FavoriteModels.of(ms, ps).mapNotNull { byRef[it.id] },
                recents = s.recentModelRefs.mapNotNull { byRef[it] },
                groups = groups,
                default = choice(s.activeModelRef?.takeIf { it in byRef }, s.defaultEffort),
                thread =
                    c?.let {
                        val persona = people.firstOrNull { it.id == c.personaId } ?: people.defaultFor(s)
                        val model = TargetSelection.pickModel(c.modelOverrideRef, persona, s, ms, ps)
                        choice(model?.id, c.effortOverride)
                            .copy(defaultEffort = model?.let { TargetSelection.pickEffort(null, persona, s, it) })
                    }
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SwitcherUiState())

    /** Choosing a default from inside a thread also clears that thread's override, so the choice shows there too. */
    fun select(ref: String, forThread: Boolean) = viewModelScope.launch {
        val inThread = forThread && conversationId != null
        settings.update { if (inThread) it.withRecentModel(ref) else it.withActiveModel(ref) }
        if (conversationId != null) {
            conversations.updateConversation(conversationId) {
                it.copy(modelOverrideRef = ref.takeIf { inThread })
            }
        }
    }

    fun setEffort(effort: ReasoningEffort?, forThread: Boolean) = viewModelScope.launch {
        if (forThread && conversationId != null) {
            conversations.updateConversation(conversationId) { it.copy(effortOverride = effort) }
        } else {
            settings.update { it.copy(defaultEffort = effort) }
            if (conversationId != null) {
                conversations.updateConversation(conversationId) { it.copy(effortOverride = null) }
            }
        }
    }
}
