package io.github.mirageyep.personalagent.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import io.github.mirageyep.personalagent.core.designsystem.theme.onPaperContainer

/**
 * The model for the next message and how hard it thinks, such as "Haiku 5.5 Max", in the corner of the [Composer]. A tap
 * opens the sheet with both. [level] is the value that is sent; without one, the model has no levels.
 */
@Composable
fun ModelPill(model: String?, level: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val name = model ?: stringResource(R.string.model_chip_none)
    val description =
        if (level == null) {
            stringResource(R.string.model_chip_cd, name)
        } else {
            stringResource(R.string.model_level_cd, name, level)
        }
    val action = stringResource(R.string.model_chip_action)
    Surface(
        onClick = onClick,
        shape = PillShape,
        color = if (model == null) colors.primaryContainer else colors.onPaperContainer,
        contentColor = if (model == null) colors.onPrimaryContainer else colors.onSurface,
        // Surface keeps the touch target at full size around the smaller pill.
        modifier =
            modifier.clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick(label = action) {
                    onClick()
                    true
                }
            }
    ) {
        Row(
            Modifier.heightIn(min = PillHeight).padding(horizontal = 14.dp, vertical = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val style = MaterialTheme.typography.labelLarge
            Text(
                shortModelName(name),
                style = style,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (level != null) {
                Text(
                    level.replaceFirstChar { it.uppercaseChar() },
                    style = style,
                    color = colors.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

/** "Claude Haiku 5.5" is "Haiku 5.5" where there is little room, as people say it. */
fun shortModelName(name: String): String = name.removePrefix("Claude ").ifBlank { name }

/**
 * Something that is on for the chat. The cross turns it [onOff]; with [onOpen] a tap on its name shows more about it,
 * otherwise that turns it off too.
 */
@Composable
fun StateChip(
    label: String,
    @DrawableRes icon: Int,
    offLabel: String,
    onOff: () -> Unit,
    modifier: Modifier = Modifier,
    onOpen: (() -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = PillShape,
        color = colors.secondaryContainer,
        contentColor = colors.onSecondaryContainer,
        modifier = modifier
    ) {
        Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
            val whole =
                if (onOpen == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onOpen)
            Row(
                whole.fillMaxHeight().heightIn(min = 32.dp).padding(start = 10.dp, end = Spacing.xxs),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp))
                Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
            Box(
                Modifier.width(32.dp).fillMaxHeight().clip(PillShape).clickable(role = Role.Button, onClick = onOff),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painterResource(R.drawable.ic_close),
                    contentDescription = offLabel,
                    modifier = Modifier.size(16.dp)
                )
            }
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
