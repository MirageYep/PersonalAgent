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

    /** True when the current screen is a tab root, which is when the navigation bar is shown. */
    val isAtTopLevel: Boolean
        get() = backStack.last() in TopLevelKeys

    fun selectTab(tab: NavKey) {
        require(tab in TopLevelKeys) { "$tab is not a top-level destination" }
        while (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
        if (tab != TodayKey) backStack.add(tab)
    }

    fun navigate(key: NavKey) {
        if (key in TopLevelKeys) selectTab(key) else backStack.add(key)
    }

    /** Pops one screen. Returns false when already at the root, meaning the app should exit. */
    fun back(): Boolean {
        if (backStack.size <= 1) return false
        backStack.removeAt(backStack.lastIndex)
        return true
    }
}
