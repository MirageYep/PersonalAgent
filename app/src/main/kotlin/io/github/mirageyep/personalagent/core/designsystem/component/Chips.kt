package io.github.mirageyep.personalagent.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.theme.PillShape
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing

/** The model for the next message, in the composer. Tapping opens a bubble with the models to choose from. */
@Composable
fun ModelChip(modelName: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = modelName ?: stringResource(R.string.model_chip_none)
    QuietChip(
        label = label,
        description = stringResource(R.string.model_chip_cd, label),
        actionLabel = stringResource(R.string.model_chip_action),
        onClick = onClick,
        modifier = modifier,
        emphasized = modelName == null
    )
}

/** How hard the model thinks, in the composer. [label] is the effort's name. */
@Composable
fun EffortChip(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) = QuietChip(
    label = label,
    description = stringResource(R.string.effort_chip_cd, label),
    actionLabel = stringResource(R.string.effort_chip_action),
    onClick = onClick,
    modifier = modifier,
    leadingIcon = R.drawable.ic_lightbulb
)

/** A small text button with a caret: a choice that opens a bubble. It shrinks before the composer does. */
@Composable
private fun QuietChip(
    label: String,
    description: String,
    actionLabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes leadingIcon: Int? = null,
    emphasized: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val content = if (emphasized) colors.onPrimaryContainer else colors.onSurfaceVariant
    Surface(
        onClick = onClick,
        shape = PillShape,
        color = if (emphasized) colors.primaryContainer else Color.Transparent,
        contentColor = content,
        // Surface keeps the touch target at full size around the smaller pill.
        modifier =
            modifier
                .clearAndSetSemantics {
                    contentDescription = description
                    role = Role.Button
                    onClick(label = actionLabel) {
                        onClick()
                        true
                    }
                }
    ) {
        Row(
            Modifier.heightIn(min = 36.dp).padding(horizontal = Spacing.s),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs)
        ) {
            if (leadingIcon != null) Icon(painterResource(leadingIcon), null, Modifier.size(18.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Icon(painterResource(R.drawable.ic_expand_more), null, Modifier.size(18.dp))
        }
    }
}

/** One of a few options that stay visible: a filter, a kind, an effort. With [several], more than one can be chosen. */
@Composable
fun ChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    several: Boolean = false
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        shape = PillShape,
        modifier = modifier.semantics { role = if (several) Role.Checkbox else Role.RadioButton }
    )
}
