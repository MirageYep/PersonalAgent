package io.github.mirageyep.personalagent.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing

/**
 * A remark right above the [Composer], such as why the tools cannot run, on a card with the composer's own margins.
 * [actions] that do not fit next to at least [textMinWidth] of text go below it.
 */
@Composable
fun ComposerNote(
    @DrawableRes icon: Int,
    text: String,
    modifier: Modifier = Modifier,
    textModifier: Modifier = Modifier,
    textMinWidth: Dp = 200.dp,
    actions: @Composable RowScope.() -> Unit
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier =
            modifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .widthIn(max = Spacing.contentMaxWidth)
                .padding(horizontal = Spacing.m, vertical = Spacing.xs)
                .fillMaxWidth()
    ) {
        FlowRow(
            Modifier.padding(start = Spacing.l, end = Spacing.xs),
            horizontalArrangement = Arrangement.End,
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .widthIn(min = textMinWidth)
                    .heightIn(min = Spacing.minTouchTarget)
                    .padding(vertical = Spacing.s),
                horizontalArrangement = Arrangement.spacedBy(Spacing.m),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(painterResource(icon), contentDescription = null, Modifier.size(20.dp), tint = muted)
                Text(text, textModifier, style = MaterialTheme.typography.bodySmall, color = muted)
            }
            Row(content = actions)
        }
    }
}
