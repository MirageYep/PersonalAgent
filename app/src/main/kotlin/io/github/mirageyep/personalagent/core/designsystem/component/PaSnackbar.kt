package io.github.mirageyep.personalagent.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing

/**
 * Where a page shows short messages, such as "Chat deleted" with **Undo**. Material's own card casts a shadow, and
 * nothing in Cupcake does (PLAN §6.4): this one stands out by being dark on light and light on dark.
 */
@Composable
fun PaSnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier) = SnackbarHost(state, modifier) { data ->
    MessageCard(data.visuals.message, data.visuals.actionLabel, data::performAction)
}

@Composable
internal fun MessageCard(message: String, action: String?, onAction: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = colors.inverseSurface,
        contentColor = colors.inverseOnSurface,
        modifier =
            Modifier
                .padding(horizontal = Spacing.m, vertical = Spacing.s)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
    ) {
        // An action that does not fit next to the text goes below it.
        FlowRow(
            Modifier.padding(start = Spacing.l, end = if (action == null) Spacing.l else Spacing.xs),
            horizontalArrangement = Arrangement.End,
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f).widthIn(min = 160.dp).padding(vertical = 14.dp)
            )
            if (action != null) {
                TextButton(
                    onClick = onAction,
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.inversePrimary)
                ) { Text(action) }
            }
        }
    }
}
