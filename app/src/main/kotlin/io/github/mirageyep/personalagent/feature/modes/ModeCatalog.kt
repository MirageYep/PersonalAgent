package io.github.mirageyep.personalagent.feature.modes

import io.github.mirageyep.personalagent.domain.chat.NextTarget
import io.github.mirageyep.personalagent.domain.chat.TargetSelection
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.ChatMode
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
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

    /** In the user's order. */
    fun rows(): List<ModeUi> {
        val on = providers.filter { it.enabled }.map { it.id }.toSet()
        return modes.map { mode ->
            val model = models.firstOrNull { it.id == mode.modelRef }
            ModeUi(
                id = mode.id,
                name = mode.name,
                persona = personas.firstOrNull { it.id == mode.personaId }?.name,
                model = model?.displayName,
                modelOff = model != null && !(model.enabled && model.providerId in on),
                effort = mode.effortFor(model?.capabilities)
            )
        }
    }

    /** [rows], with those marked as current that would leave [now] as it is. */
    fun rows(settings: AppSettings, now: NextTarget): List<ModeUi> = rows().zip(modes) { row, mode ->
        row.copy(current = now == next(mode.personaId, mode.modelRef, mode.effort, settings))
    }
}

/** Its level, unless its model does not take that one: then it is never sent. */
fun ChatMode.effortFor(capabilities: ModelCapabilities?): ReasoningEffort? = effort.orDefault(capabilities)

/** Null for a level that the chosen model does not take. Without a model of its own, any will do. */
fun ReasoningEffort?.orDefault(capabilities: ModelCapabilities?): ReasoningEffort? =
    this?.takeIf { capabilities == null || capabilities.accepts(it) }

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
