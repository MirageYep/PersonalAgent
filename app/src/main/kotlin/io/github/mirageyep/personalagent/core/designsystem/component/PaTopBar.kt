package io.github.mirageyep.personalagent.core.designsystem.component

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing

/** The page stands beside a list, in a wide window. */
val LocalInPane = compositionLocalOf { false }

/**
 * Quiet top bar: serif title on the page color, no elevation. No page has an arrow: Android's back gesture closes it, and
 * whatever has to happen first, such as the question about unsaved changes, is a `BackHandler` of the page (DEC-044).
 * [start] is for a button of another kind. With [centered] the title stands in the middle between [start] and [actions].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaTopBar(
    title: String,
    modifier: Modifier = Modifier,
    start: @Composable () -> Unit = {},
    centered: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val text = @Composable {
        Text(
            text = title,
            style = if (centered) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
    // Beside a list a new page takes only a part of the window, so its title is told.
    val bar = if (LocalInPane.current) modifier.semantics { paneTitle = title } else modifier
    val colors =
        TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    if (centered) {
        CenterAlignedTopAppBar(text, bar, start, actions, Spacing.topBarHeight, colors = colors)
    } else {
        TopAppBar(text, bar, start, actions, Spacing.topBarHeight, colors = colors)
    }
}
