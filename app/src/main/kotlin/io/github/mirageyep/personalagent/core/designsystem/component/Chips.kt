package io.github.mirageyep.personalagent.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.theme.PillShape

/** The always-visible model chip. Tapping opens the model switcher. */
@Composable
fun ModelChip(modelName: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = modelName ?: stringResource(R.string.model_chip_none)
    val description = stringResource(R.string.model_chip_cd, label)
    val actionLabel = stringResource(R.string.model_chip_action)
    PillChip(
        label = label,
        trailingIcon = R.drawable.ic_expand_more,
        onClick = onClick,
        modifier =
            modifier.clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick(label = actionLabel) {
                    onClick()
                    true
                }
            },
        emphasized = modelName == null
    )
}

/** Shows the persona used for the next message. */
@Composable
fun PersonaChip(personaName: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.persona_chip_cd, personaName)
    val actionLabel = stringResource(R.string.persona_chip_action)
    PillChip(
        label = personaName,
        trailingIcon = R.drawable.ic_expand_more,
        onClick = onClick,
        modifier =
            modifier.clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick(label = actionLabel) {
                    onClick()
                    true
                }
            }
    )
}

/**
 * Turns incognito on or off for the next thread. Only an icon, so it fits next to the model and the persona; the screen
 * says in words that it is on.
 */
@Composable
fun IncognitoChip(on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    FilterChip(
        selected = on,
        onClick = { onChange(!on) },
        label = {
            Icon(
                painterResource(R.drawable.ic_visibility_off),
                contentDescription = stringResource(R.string.incognito),
                modifier = Modifier.size(18.dp)
            )
        },
        shape = PillShape,
        modifier = modifier
    )
}

/** One of a few options that stay visible: a filter, a kind, an effort. */
@Composable
fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        shape = PillShape,
        modifier = modifier
    )
}

@Composable
private fun PillChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes trailingIcon: Int? = null,
    emphasized: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    AssistChip(
        onClick = onClick,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        modifier = modifier,
        trailingIcon = trailingIcon?.let { { Icon(painterResource(it), null, Modifier.size(18.dp)) } },
        shape = PillShape,
        colors =
            AssistChipDefaults.assistChipColors(
                containerColor = if (emphasized) colors.primaryContainer else colors.surfaceContainerLow,
                labelColor = if (emphasized) colors.onPrimaryContainer else colors.onSurface,
                trailingIconContentColor = if (emphasized) colors.onPrimaryContainer else colors.onSurfaceVariant
            ),
        border = BorderStroke(1.dp, if (emphasized) colors.primaryContainer else colors.outlineVariant)
    )
}
