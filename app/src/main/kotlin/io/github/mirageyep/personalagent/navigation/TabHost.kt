package io.github.mirageyep.personalagent.navigation

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.navigation3.runtime.NavKey
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.theme.slideBeside
import kotlinx.coroutines.launch

private data class Tab(
    val key: NavKey,
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
    @DrawableRes val selectedIcon: Int
)

private val Tabs =
    listOf(
        Tab(TodayKey, R.string.nav_today, R.drawable.ic_wb_sunny, R.drawable.ic_wb_sunny_filled),
        Tab(TasksKey, R.string.nav_tasks, R.drawable.ic_terminal, R.drawable.ic_terminal),
        Tab(MemoryKey, R.string.nav_memory, R.drawable.ic_neurology, R.drawable.ic_neurology_filled)
    )

/** The drawer takes three quarters of a phone screen, and stays a column on a wide one. */
private val MaxDrawerWidth = 360.dp
private const val DRAWER_SHARE = 0.75f

/**
 * The three tabs with their navigation bar (a rail on wide windows), and the chats in a drawer that slides in from the
 * start over all of them. Changing the tab slides the pages sideways, in the order of the bar. The bar hides while the
 * keyboard is up, so a composer can sit right on the keyboard.
 *
 * Each [page] keeps its scroll position and its other saved state while another tab is shown.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TabHost(
    current: NavKey,
    onSelect: (NavKey) -> Unit,
    modifier: Modifier = Modifier,
    drawerState: DrawerState = rememberDrawerState(DrawerValue.Closed),
    drawer: @Composable () -> Unit = {},
    page: @Composable (NavKey) -> Unit
) {
    val scope = rememberCoroutineScope()
    // Before the pages, so that a page with something to close on Back comes first.
    BackHandler(enabled = current != TodayKey) { onSelect(TodayKey) }
    BoxWithConstraints(modifier) {
        val drawerWidth = min(maxWidth * DRAWER_SHARE, MaxDrawerWidth)
        ModalNavigationDrawer(
            drawerState = drawerState,
            // Swiping opens it from Home, where nothing else moves sideways; anywhere it closes it again.
            gesturesEnabled = drawerState.isOpen || current == TodayKey,
            drawerContent = {
                ModalDrawerSheet(
                    drawerState = drawerState,
                    drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    windowInsets = WindowInsets(0.dp),
                    modifier = Modifier.width(drawerWidth).fillMaxHeight().testTag("drawer sheet")
                ) {
                    // Closed, it is off the screen: screen readers must not find it there.
                    val hidden = drawerState.isClosed && !drawerState.isAnimationRunning
                    Box(if (hidden) Modifier.clearAndSetSemantics {} else Modifier) { drawer() }
                }
            }
        ) {
            val keyboard = WindowInsets.isImeVisible
            NavigationSuiteScaffold(
                navigationSuiteType =
                    if (keyboard) {
                        NavigationSuiteType.None
                    } else {
                        NavigationSuiteScaffoldDefaults.navigationSuiteType(currentWindowAdaptiveInfoV2())
                    },
                containerColor = MaterialTheme.colorScheme.surface,
                navigationItems = {
                    Tabs.forEach { tab ->
                        val selected = current == tab.key
                        NavigationSuiteItem(
                            selected = selected,
                            onClick = { onSelect(tab.key) },
                            icon = {
                                Icon(
                                    painterResource(if (selected) tab.selectedIcon else tab.icon),
                                    contentDescription = null
                                )
                            },
                            label = { Text(stringResource(tab.label)) }
                        )
                    }
                }
            ) {
                val saved = rememberSaveableStateHolder()
                AnimatedContent(
                    targetState = current,
                    transitionSpec = { slideBeside(forward = position(targetState) > position(initialState)) },
                    modifier = Modifier.fillMaxSize(),
                    label = "tab"
                ) { key -> saved.SaveableStateProvider(key.toString()) { page(key) } }
            }
        }
    }
    // After the drawer, so that Back closes it before anything else.
    BackHandler(enabled = drawerState.isOpen) { scope.launch { drawerState.close() } }
}

private fun position(key: NavKey) = Tabs.indexOfFirst { it.key == key }
