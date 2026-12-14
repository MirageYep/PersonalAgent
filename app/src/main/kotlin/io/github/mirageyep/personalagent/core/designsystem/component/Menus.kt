package io.github.mirageyep.personalagent.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpOffset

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
