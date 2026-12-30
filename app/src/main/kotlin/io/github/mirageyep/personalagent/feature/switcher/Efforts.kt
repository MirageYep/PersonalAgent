package io.github.mirageyep.personalagent.feature.switcher

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.Choice
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort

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
