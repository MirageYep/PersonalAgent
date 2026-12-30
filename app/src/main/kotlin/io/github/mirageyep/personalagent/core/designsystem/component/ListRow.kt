package io.github.mirageyep.personalagent.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing

/** What every row shares, so that icons, texts and controls line up from row to row. */
@Composable
internal fun RowFrame(
    title: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    @DrawableRes leadingIcon: Int? = null,
    trailing: (@Composable () -> Unit)? = null,
    /** Open beside this list. */
    selected: Boolean = false
) {
    val muted = MaterialTheme.colorScheme.run { if (selected) onSecondaryContainer else onSurfaceVariant }
    Row(
        modifier
            .marked(selected)
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = Spacing.l, vertical = Spacing.m),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leadingIcon != null) {
            Icon(
                painterResource(leadingIcon),
                contentDescription = null,
                tint = muted,
                modifier = Modifier.padding(end = Spacing.l)
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else Color.Unspecified
            )
            if (supporting != null) {
                Text(
                    supporting,
                    style = MaterialTheme.typography.bodyMedium,
                    color = muted
                )
            }
        }
        if (trailing != null) Box(Modifier.padding(start = Spacing.l)) { trailing() }
    }
}

/** A settings-style row: optional leading icon, title, optional supporting text and trailing content. */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    @DrawableRes leadingIcon: Int? = null,
    trailing: (@Composable () -> Unit)? = null,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null
) = RowFrame(
    title = title,
    modifier = if (onClick != null) modifier.clickable(onClick = onClick) else modifier,
    supporting = supporting,
    leadingIcon = leadingIcon,
    trailing = trailing,
    selected = selected
)

/** The row of what is open beside its list, for eyes and for screen readers. The mark has the corners of a card. */
@Composable
fun Modifier.marked(selected: Boolean): Modifier = if (selected) {
    background(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.shapes.medium)
        .semantics { this.selected = true }
} else {
    this
}

/** At the end of a row that opens another screen. */
@Composable
fun Chevron() = Icon(
    painterResource(R.drawable.ic_chevron_right),
    contentDescription = null,
    tint = MaterialTheme.colorScheme.onSurfaceVariant
)

/** Related rows on one card, below an optional [title]. */
@Composable
fun RowGroup(modifier: Modifier = Modifier, title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier) {
        if (title != null) SectionHeader(title, Modifier.padding(horizontal = Spacing.l))
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) { Column(content = content) }
    }
}
