package io.github.mirageyep.personalagent.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import io.github.mirageyep.personalagent.core.designsystem.theme.paper

/**
 * A few actions for one thing, from its "more" button or a long press. Choosing a setting is a [ChoiceRow] instead. What
 * lies over a page is paper with a hairline around it: nothing in Cupcake casts a shadow (PLAN §6.4).
 */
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
    containerColor = MaterialTheme.colorScheme.paper,
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    border = hairline(),
    content = content
)

/** Around what lies over a page. */
@Composable
fun hairline() = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)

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
