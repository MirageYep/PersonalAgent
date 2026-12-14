package io.github.mirageyep.personalagent.core.designsystem.component

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing

/** Text button among other content: its label lines up with the text at that [edge], and the padding hangs over. */
@Composable
fun InlineButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    edge: Alignment.Horizontal = Alignment.Start,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) = TextButton(
    onClick = onClick,
    modifier =
        modifier
            .offset(x = if (edge == Alignment.End) Spacing.m else -Spacing.m)
            // Any minimum turns off the button's own one, which would center a short label.
            .widthIn(min = 1.dp),
    enabled = enabled,
    content = content
)
