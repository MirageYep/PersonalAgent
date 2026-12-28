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

/** Who answers next, after every fallback: equal values mean an equal next reply. */
data class NextTarget(val personaId: String?, val modelRef: String?, val effort: ReasoningEffort?)

/** The persona new threads use: the one from the settings, otherwise the built-in default. */
fun List<Persona>.defaultFor(settings: AppSettings): Persona? =
    firstOrNull { it.id == settings.defaultPersonaId } ?: firstOrNull { it.isDefault }

/** Pure selection rules, shared by the coordinator and the screens so the chip shows the model that will answer. */
object TargetSelection {
    /**
     * First usable model in the order: [modelRef] (the thread's own), persona preference, global default. A model is
     * usable when its row still exists and both it and its provider are enabled.
     */
    fun pickModel(
        modelRef: String?,
        persona: Persona?,
        settings: AppSettings,
        models: List<ModelConfig>,
        providers: List<Provider>
    ): ModelConfig? {
        val enabledProviders = providers.filter { it.enabled }.map { it.id }.toSet()
        val usable = models.filter { it.enabled && it.providerId in enabledProviders }.associateBy { it.id }
        return listOfNotNull(modelRef, persona?.preferredModelRef, settings.activeModelRef)
            .firstNotNullOfOrNull(usable::get)
    }

    /**
     * The first level the model takes, in this order: [effort] (the thread's own), persona, settings, the model's own
     * default. One it does not take was chosen for another model and is passed over. Null sends none: the provider
     * decides.
     */
    fun pickEffort(
        effort: ReasoningEffort?,
        persona: Persona?,
        settings: AppSettings,
        model: ModelConfig
    ): ReasoningEffort? = listOfNotNull(
        effort,
        persona?.defaultEffort,
        settings.defaultEffort,
        model.defaults.reasoningEffort
    ).firstOrNull(model.capabilities::accepts)

    /** What a thread, the next chat on Home or a mode uses with these choices. Null leaves a choice to the defaults. */
    fun next(
        personaId: String?,
        modelRef: String?,
        effort: ReasoningEffort?,
        settings: AppSettings,
        personas: List<Persona>,
        models: List<ModelConfig>,
        providers: List<Provider>
    ): NextTarget {
        val persona = personas.firstOrNull { it.id == personaId } ?: personas.defaultFor(settings)
        val model = pickModel(modelRef, persona, settings, models, providers)
        return NextTarget(persona?.id, model?.id, model?.let { pickEffort(effort, persona, settings, it) })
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
    suspend fun resolve(conversation: Conversation): ChatTarget =
        resolve(conversation.personaId, conversation.modelOverrideRef, conversation.effortOverride)

    /** What a new chat uses when nothing is chosen for it. */
    suspend fun defaultTarget(): ChatTarget = resolve(null, null, null)

    private suspend fun resolve(personaId: String?, modelRef: String?, effort: ReasoningEffort?): ChatTarget {
        val s = settings.settings.first()
        val persona = personaId?.let { personas.getPersona(it) } ?: defaultPersona(s)
        val model =
            TargetSelection.pickModel(
                modelRef,
                persona,
                s,
                models.observeModels().first(),
                providers.observeProviders().first()
            ) ?: throw LlmError.NoModel()
        val provider = providers.resolve(model.providerId) ?: throw LlmError.NoModel()
        return ChatTarget(
            ResolvedTarget(provider, model),
            persona,
            TargetSelection.pickEffort(effort, persona, s, model)
        )
    }

    /** The persona [id], or the default one. */
    suspend fun persona(id: String?, settings: AppSettings): Persona? =
        id?.let { personas.getPersona(it) } ?: defaultPersona(settings)

    suspend fun defaultPersona(settings: AppSettings): Persona? =
        personas.observePersonas().first().defaultFor(settings)
}
