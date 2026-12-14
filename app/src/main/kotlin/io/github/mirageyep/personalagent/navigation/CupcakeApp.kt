package io.github.mirageyep.personalagent.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.github.mirageyep.personalagent.BuildConfig
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.feature.gallery.GalleryScreen
import io.github.mirageyep.personalagent.feature.home.TodayRoute
import io.github.mirageyep.personalagent.feature.memory.MemoryScreen
import io.github.mirageyep.personalagent.feature.settings.SettingsRoute
import io.github.mirageyep.personalagent.feature.threads.ThreadsScreen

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

/** App shell: adaptive navigation bar/rail for the three tabs, Navigation 3 for the screens. */
@Composable
fun CupcakeApp(modifier: Modifier = Modifier) {
    val backStack = rememberNavBackStack(TodayKey)
    val navigator = remember(backStack) { TopLevelNavigator(backStack) }
    val adaptiveType = NavigationSuiteScaffoldDefaults.navigationSuiteType(currentWindowAdaptiveInfoV2())

    NavigationSuiteScaffold(
        modifier = modifier,
        navigationSuiteType = if (navigator.isAtTopLevel) adaptiveType else NavigationSuiteType.None,
        containerColor = MaterialTheme.colorScheme.surface,
        navigationItems = {
            Tabs.forEach { tab ->
                val selected = navigator.currentTab == tab.key
                NavigationSuiteItem(
                    selected = selected,
                    onClick = { navigator.selectTab(tab.key) },
                    icon = {
                        Icon(painterResource(if (selected) tab.selectedIcon else tab.icon), contentDescription = null)
                    },
                    label = { Text(stringResource(tab.label)) }
                )
            }
        }
    ) {
        NavDisplay(
            backStack = backStack,
            onBack = { navigator.back() },
            entryDecorators =
                listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator()
                ),
            entryProvider =
                entryProvider {
                    entry<TodayKey> { TodayRoute(onOpenSettings = { navigator.navigate(SettingsKey) }) }
                    entry<ThreadsKey> { ThreadsScreen() }
                    entry<MemoryKey> { MemoryScreen() }
                    entry<SettingsKey> {
                        SettingsRoute(
                            onBack = { navigator.back() },
                            onOpenGallery = if (BuildConfig.DEBUG) ({ navigator.navigate(GalleryKey) }) else null
                        )
                    }
                    entry<GalleryKey> { GalleryScreen(onBack = { navigator.back() }) }
                }
        )
    }
}
