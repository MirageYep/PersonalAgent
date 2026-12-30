package io.github.mirageyep.personalagent.feature.switcher

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.BubbleAction
import io.github.mirageyep.personalagent.core.designsystem.component.BubbleChoice
import io.github.mirageyep.personalagent.core.designsystem.component.BubbleHeader
import io.github.mirageyep.personalagent.core.designsystem.component.BubbleMenu
import io.github.mirageyep.personalagent.core.designsystem.component.Choice
import io.github.mirageyep.personalagent.core.designsystem.component.EffortChip
import io.github.mirageyep.personalagent.core.designsystem.component.ModelChip
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort

/**
 * The model chip and its bubble: favorites first, then every enabled model by provider. Adding providers and models,
 * and the default for new chats, are in Settings.
 */
@Composable
fun ModelPicker(
    models: SwitcherUiState,
    selectedRef: String?,
    modelName: String?,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelect: (String) -> Unit,
    onManage: () -> Unit,
    modifier: Modifier = Modifier
) {
    fun close() = onExpandedChange(false)
    Box(modifier) {
        ModelChip(modelName, onClick = { onExpandedChange(true) })
        BubbleMenu(expanded, ::close) {
            if (models.isEmpty) {
                BubbleAction(
                    stringResource(R.string.providers_add),
                    onClick = {
                        close()
                        onManage()
                    },
                    icon = R.drawable.ic_key,
                    supporting = stringResource(R.string.switcher_empty_title)
                )
                return@BubbleMenu
            }
            if (models.favorites.isNotEmpty()) {
                BubbleHeader(stringResource(R.string.switcher_favorites))
                models.favorites.forEach { m ->
                    BubbleChoice(m.name, m.ref == selectedRef, {
                        close()
                        onSelect(m.ref)
                    }, supporting = m.providerName)
                }
            }
            val headers = models.favorites.isNotEmpty() || models.groups.size > 1
            models.groups.forEach { g ->
                if (headers) BubbleHeader(g.providerName)
                g.models.forEach { m ->
                    BubbleChoice(m.name, m.ref == selectedRef, {
                        close()
                        onSelect(m.ref)
                    })
                }
            }
            HorizontalDivider()
            BubbleAction(
                stringResource(R.string.switcher_manage),
                onClick = {
                    close()
                    onManage()
                },
                icon = R.drawable.ic_tune
            )
        }
    }
}

/**
 * How hard the model thinks, for models that let you choose: the values set for the model, exactly as they are sent to
 * the provider, with the app's word below the ones it knows. [selected] null follows the default. The chip always names
 * the level that is sent, so then it shows [default], if there is one.
 */
@Composable
fun EffortPicker(
    efforts: List<ReasoningEffort>,
    selected: ReasoningEffort?,
    default: ReasoningEffort?,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelect: (ReasoningEffort?) -> Unit,
    modifier: Modifier = Modifier
) {
    fun choose(effort: ReasoningEffort?) {
        onExpandedChange(false)
        onSelect(effort)
    }
    Box(modifier) {
        EffortChip(
            (selected ?: default)?.value ?: stringResource(R.string.effort_default),
            onClick = { onExpandedChange(true) }
        )
        BubbleMenu(expanded, { onExpandedChange(false) }) {
            BubbleHeader(stringResource(R.string.switcher_effort))
            BubbleChoice(
                stringResource(R.string.effort_default),
                selected == null,
                { choose(null) },
                supporting =
                    default?.let { stringResource(R.string.effort_default_level, it.value) }
                        ?: stringResource(R.string.effort_default_summary)
            )
            efforts.forEach { e ->
                BubbleChoice(e.value, selected == e, {
                    choose(e)
                }, supporting = e.labelRes()?.let { stringResource(it) })
            }
        }
    }
}

/**
 * The app's word for each of [efforts], with the value sent below; a provider's own value stands alone. The common ones
 * suit any model.
 */
@Composable
fun effortChoices(
    followLabel: String,
    efforts: List<ReasoningEffort> = ReasoningEffort.COMMON
): List<Choice<ReasoningEffort?>> = listOf(Choice(null, followLabel)) +
    efforts.map {
        val word = it.labelRes()?.let { r -> stringResource(r) }
        Choice(it, word ?: it.value, it.value.takeIf { word != null })
    }

/** The app's word for a value it knows; null for a provider's own value. */
fun ReasoningEffort.labelRes(): Int? = when (this) {
    ReasoningEffort.NONE -> R.string.effort_none
    ReasoningEffort.MINIMAL -> R.string.effort_minimal
    ReasoningEffort.LOW -> R.string.effort_low
    ReasoningEffort.MEDIUM -> R.string.effort_medium
    ReasoningEffort.HIGH -> R.string.effort_high
    ReasoningEffort.XHIGH -> R.string.effort_xhigh
    ReasoningEffort.MAX -> R.string.effort_max
    ReasoningEffort.AUTO -> R.string.effort_auto
    else -> null
}
