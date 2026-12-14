package io.github.mirageyep.personalagent.navigation

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.navigation3.runtime.NavKey
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.designsystem.theme.slideBeside

private data class Tab(
    val key: NavKey,
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
    @DrawableRes val selectedIcon: Int
)

private val Tabs =
    listOf(
        Tab(TodayKey, R.string.nav_today, R.drawable.ic_wb_sunny, R.drawable.ic_wb_sunny_filled),
        Tab(ThreadsKey, R.string.nav_threads, R.drawable.ic_forum, R.drawable.ic_forum_filled),
        Tab(MemoryKey, R.string.nav_memory, R.drawable.ic_neurology, R.drawable.ic_neurology_filled)
    )

/**
 * The three tabs with their navigation bar (a rail on wide windows). Changing the tab slides the pages sideways, in the
 * order of the bar. The bar and the Settings button belong to the host and not to the pages, so they never move.
 *
 * Each [page] keeps its scroll position and its other saved state while another tab is shown.
 */
@Composable
fun TabHost(
    current: NavKey,
    onSelect: (NavKey) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    page: @Composable (NavKey) -> Unit
) {
    // Before the pages, so that a page with something to close on Back comes first.
    BackHandler(enabled = current != TodayKey) { onSelect(TodayKey) }
    NavigationSuiteScaffold(
        modifier = modifier,
        navigationSuiteType = NavigationSuiteScaffoldDefaults.navigationSuiteType(currentWindowAdaptiveInfoV2()),
        containerColor = MaterialTheme.colorScheme.surface,
        navigationItems = {
            Tabs.forEach { tab ->
                val selected = current == tab.key
                NavigationSuiteItem(
                    selected = selected,
                    onClick = { onSelect(tab.key) },
                    icon = {
                        Icon(painterResource(if (selected) tab.selectedIcon else tab.icon), contentDescription = null)
                    },
                    label = { Text(stringResource(tab.label)) }
                )
            }
        }
    ) {
        val saved = rememberSaveableStateHolder()
        Box(Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = current,
                transitionSpec = { slideBeside(forward = position(targetState) > position(initialState)) },
                label = "tab"
            ) { key -> saved.SaveableStateProvider(key.toString()) { page(key) } }
            SettingsButton(onOpenSettings, Modifier.align(Alignment.TopEnd))
        }
    }
}

/** Sits exactly where a top bar puts its last button. Its background hides what slides past below it. */
@Composable
private fun SettingsButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.End))
            .background(MaterialTheme.colorScheme.surface)
            .height(Spacing.topBarHeight)
            .padding(end = Spacing.xs)
            .semantics { traversalIndex = -1f },
        contentAlignment = Alignment.Center
    ) {
        IconButton(onClick = onClick) {
            Icon(
                painterResource(R.drawable.ic_settings),
                contentDescription = stringResource(R.string.settings_title),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun position(key: NavKey) = Tabs.indexOfFirst { it.key == key }
