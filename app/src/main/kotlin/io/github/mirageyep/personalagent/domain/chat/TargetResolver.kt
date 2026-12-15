package io.github.mirageyep.personalagent.domain.chat

import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.ResolvedTarget
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.Persona
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.PersonaRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.first

/** Everything needed to call a model for one conversation. */
data class ChatTarget(val target: ResolvedTarget, val persona: Persona?, val effort: ReasoningEffort?)

/** Pure selection rules, shared by the coordinator and the screens so the chip shows the model that will answer. */
object TargetSelection {
    /**
     * First usable model in the order: thread override, persona preference, global default. A model is usable
     * when its row still exists and both it and its provider are enabled.
     */
    fun pickModel(
        conversation: Conversation?,
        persona: Persona?,
        settings: AppSettings,
        models: List<ModelConfig>,
        providers: List<Provider>
    ): ModelConfig? {
        val enabledProviders = providers.filter { it.enabled }.map { it.id }.toSet()
        val usable = models.filter { it.enabled && it.providerId in enabledProviders }.associateBy { it.id }
        return listOfNotNull(conversation?.modelOverrideRef, persona?.preferredModelRef, settings.activeModelRef)
            .firstNotNullOfOrNull(usable::get)
    }

    /** Requested effort (thread, persona, global, model default), or null when the model cannot honor it. */
    fun pickEffort(
        conversation: Conversation?,
        persona: Persona?,
        settings: AppSettings,
        model: ModelConfig
    ): ReasoningEffort? {
        val caps = model.capabilities
        if (!caps.reasoning) return null
        val wanted =
            conversation?.effortOverride ?: persona?.defaultEffort ?: settings.defaultEffort
                ?: model.defaults.reasoningEffort
        return wanted?.takeIf {
            it in caps.reasoningEfforts || (it == ReasoningEffort.NONE && caps.canDisableReasoning)
        }
    }
}

/** Resolves a conversation to a provider (with its secrets), model, persona and effort. */
class TargetResolver
@Inject
constructor(
    private val providers: ProviderRepository,
    private val models: ModelRepository,
    private val personas: PersonaRepository,
    private val settings: SettingsRepository
) {
    /** Throws [LlmError.NoModel] when nothing usable is configured. */
    suspend fun resolve(conversation: Conversation): ChatTarget {
        val s = settings.settings.first()
        val persona = conversation.personaId?.let { personas.getPersona(it) } ?: defaultPersona(s)
        val model =
            TargetSelection.pickModel(
                conversation,
                persona,
                s,
                models.observeModels().first(),
                providers.observeProviders().first()
            ) ?: throw LlmError.NoModel()
        val provider = providers.resolve(model.providerId) ?: throw LlmError.NoModel()
        return ChatTarget(
            ResolvedTarget(provider, model),
            persona,
            TargetSelection.pickEffort(conversation, persona, s, model)
        )
    }

    /** The persona [id], or the default one. */
    suspend fun persona(id: String?, settings: AppSettings): Persona? =
        id?.let { personas.getPersona(it) } ?: defaultPersona(settings)

    suspend fun defaultPersona(settings: AppSettings): Persona? =
        settings.defaultPersonaId?.let { personas.getPersona(it) }
            ?: personas.observePersonas().first().firstOrNull { it.isDefault }
}
