package io.github.mirageyep.personalagent.feature.modes

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.Choice
import io.github.mirageyep.personalagent.core.designsystem.component.ChoiceRow
import io.github.mirageyep.personalagent.core.designsystem.component.RowGroup
import io.github.mirageyep.personalagent.domain.model.Persona
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.feature.personas.ModelChoice
import io.github.mirageyep.personalagent.feature.personas.toChoice
import io.github.mirageyep.personalagent.feature.switcher.effortChoices

/** Who answers: persona, model and level of a mode or a task. Null leaves each of them to the defaults. */
data class TargetChoice(
    val personaId: String?,
    val modelRef: String?,
    val effort: ReasoningEffort?,
    val personas: List<Persona> = emptyList(),
    val models: List<ModelChoice> = emptyList()
) {
    /** The levels of the chosen model, or the common ones without a model, and always the one that is set. */
    val efforts: List<ReasoningEffort>
        get() {
            val model = models.firstOrNull { it.ref == modelRef }
            val offered = model?.capabilities?.offeredEfforts ?: ReasoningEffort.COMMON
            return (offered + listOfNotNull(effort)).distinct()
        }
}

@Composable
fun TargetRows(
    choice: TargetChoice,
    onPersona: (String?) -> Unit,
    onModel: (String?) -> Unit,
    onEffort: (ReasoningEffort?) -> Unit
) {
    val default = stringResource(R.string.persona_default)
    RowGroup {
        ChoiceRow(
            title = stringResource(R.string.plus_persona),
            choices = listOf(Choice(null, default)) + choice.personas.map { Choice(it.id, it.name) },
            selected = choice.personaId,
            onSelect = onPersona
        )
        ChoiceRow(
            title = stringResource(R.string.persona_model),
            choices =
                listOf(Choice(null, default)) +
                    choice.models.map { m ->
                        val row = m.toChoice()
                        if (m.off) row.copy(label = stringResource(R.string.mode_model_off, m.name)) else row
                    },
            selected = choice.modelRef,
            onSelect = onModel,
            about = stringResource(R.string.mode_model_about)
        )
        ChoiceRow(
            title = stringResource(R.string.persona_effort),
            choices = effortChoices(default, choice.efforts),
            selected = choice.effort,
            onSelect = onEffort
        )
    }
}
