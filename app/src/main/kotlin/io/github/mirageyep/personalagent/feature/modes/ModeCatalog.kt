package io.github.mirageyep.personalagent.feature.modes

import io.github.mirageyep.personalagent.domain.chat.NextTarget
import io.github.mirageyep.personalagent.domain.chat.TargetSelection
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.ChatMode
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.Persona
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.repository.ModeRepository
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.PersonaRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** A mode in a list, with the names of what it sets. Null is left to the defaults. */
data class ModeUi(
    val id: String,
    val name: String,
    val persona: String? = null,
    val model: String? = null,
    /** The model or its provider is turned off: another model answers. */
    val modelOff: Boolean = false,
    val effort: ReasoningEffort? = null,
    /** Choosing it would not change the next reply. */
    val current: Boolean = false
)

/** The modes, and everything needed to say what each of them does. */
data class ModeCatalog(
    val modes: List<ChatMode>,
    val providers: List<Provider>,
    val models: List<ModelConfig>,
    val personas: List<Persona>
) {
    /** Who answers next with these choices; see [TargetSelection.next]. */
    fun next(personaId: String?, modelRef: String?, effort: ReasoningEffort?, settings: AppSettings): NextTarget =
        TargetSelection.next(personaId, modelRef, effort, settings, personas, models, providers)

    /** In the user's order. Modes that would leave [now] as it is are marked as current. */
    fun rows(settings: AppSettings, now: NextTarget? = null): List<ModeUi> {
        val on = providers.filter { it.enabled }.map { it.id }.toSet()
        return modes.map { mode ->
            val model = models.firstOrNull { it.id == mode.modelRef }
            ModeUi(
                id = mode.id,
                name = mode.name,
                persona = personas.firstOrNull { it.id == mode.personaId }?.name,
                model = model?.displayName,
                modelOff = model != null && !(model.enabled && model.providerId in on),
                // A level its model does not take is never sent.
                effort = mode.effort?.takeIf { model == null || model.capabilities.accepts(it) },
                current = now != null && now == next(mode.personaId, mode.modelRef, mode.effort, settings)
            )
        }
    }
}

fun modeCatalog(
    modes: ModeRepository,
    providers: ProviderRepository,
    models: ModelRepository,
    personas: PersonaRepository
): Flow<ModeCatalog> = combine(
    modes.observeModes(),
    providers.observeProviders(),
    models.observeModels(),
    personas.observePersonas(),
    ::ModeCatalog
)
