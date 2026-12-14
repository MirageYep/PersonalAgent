package io.github.mirageyep.personalagent.domain.chat

import io.github.mirageyep.personalagent.domain.llm.ResolvedTarget
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.repository.CatalogRepository
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.first

/** Picks the helper model for background work: titles and memory. */
class UtilityModel
@Inject
constructor(
    private val providers: ProviderRepository,
    private val models: ModelRepository,
    private val settings: SettingsRepository,
    private val catalog: CatalogRepository
) {
    /**
     * The user's helper model, else the cheap model the chat provider's preset suggests, else the chat model.
     * Without an explicit setting the text never goes to a provider other than the one already used.
     */
    suspend fun targetFor(chat: ResolvedTarget): ResolvedTarget {
        settings.settings.first().utilityModelRef?.let { models.getModel(it) }?.takeIf { it.enabled }?.let { model ->
            providers.resolve(model.providerId)?.takeIf { it.provider.enabled }
                ?.let { return ResolvedTarget(it, model) }
        }
        val provider = chat.provider.provider
        val suggested = catalog.presets().presets.firstOrNull { it.id == provider.presetId }?.utilityModelId
        val model = suggested?.let { models.findModel(provider.id, it) }?.takeIf { it.enabled }
        return if (model != null) ResolvedTarget(chat.provider, model) else chat
    }

    companion object {
        /** The least thinking the model supports; background work does not need more. */
        fun lowestEffort(model: ModelConfig): ReasoningEffort? =
            model.capabilities.reasoningEfforts.filter { it != ReasoningEffort.NONE }.minOrNull()
    }
}
