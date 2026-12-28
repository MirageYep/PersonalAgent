package io.github.mirageyep.personalagent.core.designsystem.component

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing

/** A page beside a list, in a wide window. Without an [arrow] its way back is the list. */
data class Pane(val arrow: Boolean)

/** Null over the whole window. */
val LocalPane = compositionLocalOf<Pane?> { null }

/**
 * Quiet top bar: serif title on the page color, no elevation. Shows a back arrow when [onBack] is set. A [quiet] title
 * is small, for a screen whose headline is in its content. A step [inside] a page always keeps its arrow.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    quiet: Boolean = false,
    inside: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val pane = LocalPane.current
    TopAppBar(
        title = {
            Text(
                text = title,
                style = if (quiet) MaterialTheme.typography.labelLarge else MaterialTheme.typography.headlineSmall,
                color = if (quiet) MaterialTheme.colorScheme.onSurfaceVariant else LocalContentColor.current,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        // Beside a list a new page takes only a part of the window, so its title is told.
        modifier = if (pane == null) modifier else modifier.semantics { paneTitle = title },
        navigationIcon = {
            if (onBack != null && (inside || pane?.arrow != false)) {
                IconButton(onClick = onBack) {
                    Icon(
                        painterResource(R.drawable.ic_arrow_back),
                        contentDescription = stringResource(R.string.action_back)
                    )
                }
            }
        },
        actions = actions,
        expandedHeight = Spacing.topBarHeight,
        colors =
            TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface,
                scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
            )
    )
}

/** Top bar of a page in `HomeHost`, such as the chats drawer, which slides with its page. */
@Composable
fun TabTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    quiet: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {}
) = PaTopBar(title, modifier, onBack, quiet, actions = actions)
