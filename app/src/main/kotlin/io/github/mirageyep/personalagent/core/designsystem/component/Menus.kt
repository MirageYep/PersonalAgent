package io.github.mirageyep.personalagent.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing

/** A few actions for one thing, from its "more" button or a long press. Choosing a setting is a [ChoiceRow] instead. */
@Composable
fun ActionMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    offset: DpOffset = DpOffset.Zero,
    content: @Composable ColumnScope.() -> Unit
) = DropdownMenu(
    expanded = expanded,
    onDismissRequest = onDismiss,
    offset = offset,
    shape = MaterialTheme.shapes.medium,
    content = content
)

/** One action in an [ActionMenu]. A [destructive] one is red. */
@Composable
fun ActionItem(label: String, onClick: () -> Unit, @DrawableRes icon: Int? = null, destructive: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    DropdownMenuItem(
        text = { Text(label, color = if (destructive) colors.error else colors.onSurface) },
        leadingIcon =
            icon?.let {
                {
                    Icon(
                        painterResource(it),
                        contentDescription = null,
                        tint = if (destructive) colors.error else colors.onSurfaceVariant
                    )
                }
            },
        onClick = onClick
    )
}

/**
 * A bubble that opens from the control it belongs to, with a few choices or switches: the model, the effort, what the
 * plus adds. Anything with more to it belongs on a page in Settings.
 */
@Composable
fun BubbleMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset.Zero,
    content: @Composable ColumnScope.() -> Unit
) {
    val scrollState = rememberScrollState()
    // It would open where it was scrolled to the last time, with the first rows out of sight.
    LaunchedEffect(expanded) { if (expanded) scrollState.scrollTo(0) }
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        offset = offset,
        scrollState = scrollState,
        shape = MaterialTheme.shapes.large,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.widthIn(min = 220.dp, max = 320.dp).heightIn(max = 480.dp),
        content = content
    )
}

/** A small heading inside a [BubbleMenu]. */
@Composable
fun BubbleHeader(text: String) = Text(
    text,
    style = MaterialTheme.typography.labelMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(horizontal = Spacing.m, vertical = Spacing.xs).semantics { heading() }
)

/** One choice in a [BubbleMenu]; the current one has a check mark. */
@Composable
fun BubbleChoice(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    supporting: String? = null,
    @DrawableRes icon: Int? = null
) = DropdownMenuItem(
    text = { BubbleText(label, supporting) },
    leadingIcon = icon?.let { { Icon(painterResource(it), null, tint = MaterialTheme.colorScheme.onSurfaceVariant) } },
    trailingIcon =
        if (selected) {
            { Icon(painterResource(R.drawable.ic_check), null, tint = MaterialTheme.colorScheme.primary) }
        } else {
            null
        },
    onClick = onClick,
    modifier = Modifier.semantics { this.selected = selected }
)

/** Something to do from a [BubbleMenu], such as adding a picture. */
@Composable
fun BubbleAction(label: String, onClick: () -> Unit, @DrawableRes icon: Int, supporting: String? = null) =
    DropdownMenuItem(
        text = { BubbleText(label, supporting) },
        leadingIcon = { Icon(painterResource(icon), null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        onClick = onClick
    )

/** A switch in a [BubbleMenu]. The whole row toggles it. */
@Composable
fun BubbleSwitch(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    @DrawableRes icon: Int,
    supporting: String? = null
) = DropdownMenuItem(
    text = { BubbleText(label, supporting) },
    leadingIcon = { Icon(painterResource(icon), null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
    trailingIcon = { Switch(checked = checked, onCheckedChange = null, modifier = Modifier.scale(0.8f)) },
    onClick = { onChange(!checked) },
    modifier =
        Modifier.semantics {
            role = Role.Switch
            toggleableState = ToggleableState(checked)
        }
)

@Composable
private fun BubbleText(label: String, supporting: String?) {
    Column(Modifier.padding(vertical = Spacing.xs)) {
        Text(label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (supporting != null) {
            Text(
                supporting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
