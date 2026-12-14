package io.github.mirageyep.personalagent.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.theme.PillShape
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing

enum class Status { Ok, Warning, Error, Neutral }

/** Status with an icon and text, so color is never the only signal (PLAN §6.6). */
@Composable
fun StatusPill(status: Status, text: String, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val (container, content, icon) =
        when (status) {
            Status.Ok -> Triple(c.primaryContainer, c.onPrimaryContainer, R.drawable.ic_check)
            Status.Warning -> Triple(c.secondaryContainer, c.onSecondaryContainer, R.drawable.ic_info)
            Status.Error -> Triple(c.errorContainer, c.onErrorContainer, R.drawable.ic_close)
            Status.Neutral -> Triple(c.surfaceContainerHigh, c.onSurfaceVariant, R.drawable.ic_history)
        }
    Surface(shape = PillShape, color = container, contentColor = content, modifier = modifier) {
        Row(
            modifier = Modifier.padding(horizontal = Spacing.s, vertical = Spacing.xxs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs)
        ) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(14.dp))
            Text(text, style = MaterialTheme.typography.labelMedium)
        }
    }
}
