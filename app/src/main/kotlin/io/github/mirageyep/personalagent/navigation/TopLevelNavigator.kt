package io.github.mirageyep.personalagent.navigation

import androidx.navigation3.runtime.NavKey

/**
 * Back-stack rules for the tabbed shell. The stack always starts with [TodayKey]:
 * - selecting Threads or Memory gives `[Today, tab]`; selecting Today gives `[Today]`;
 *   re-selecting a tab pops it back to its root;
 * - Back pops one entry; on `[Today]` it returns false so the system can leave the app.
 *
 * Works on any [MutableList], so it is unit-testable without Compose (the app passes a `NavBackStack`).
 */
class TopLevelNavigator(private val backStack: MutableList<NavKey>) {
    init {
        if (backStack.isEmpty() || backStack.first() != TodayKey) backStack.add(0, TodayKey)
    }

    /** The tab to highlight: the nearest top-level key below the current screen. */
    val currentTab: NavKey
        get() = backStack.lastOrNull { it in TopLevelKeys } ?: TodayKey

    /** What is shown, bottom to top: the tabs, which change among themselves, and everything pushed over them. */
    val screens: List<NavKey>
        get() = listOf(TabsKey) + backStack.filter { it !in TopLevelKeys }

    fun selectTab(tab: NavKey) {
        require(tab in TopLevelKeys) { "$tab is not a top-level destination" }
        while (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
        if (tab != TodayKey) backStack.add(tab)
    }

    fun navigate(key: NavKey) {
        if (key in TopLevelKeys) selectTab(key) else backStack.add(key)
    }

    /** Replaces the current pushed screen with [key] (for example a new provider's editor with its models). */
    fun replace(key: NavKey) {
        if (backStack.size > 1 && backStack.last() !in TopLevelKeys) backStack.removeAt(backStack.lastIndex)
        navigate(key)
    }

    /** Pops back to the nearest [key], or replaces the current screen with it when it is not on the stack. */
    fun popToOrReplace(key: NavKey) {
        val i = backStack.lastIndexOf(key)
        if (i < 0) {
            replace(key)
        } else {
            while (backStack.size > i + 1) backStack.removeAt(backStack.lastIndex)
        }
    }

    /** Pops one screen. Returns false when already at the root, meaning the app should exit. */
    fun back(): Boolean {
        if (backStack.size <= 1) return false
        backStack.removeAt(backStack.lastIndex)
        return true
    }
}
