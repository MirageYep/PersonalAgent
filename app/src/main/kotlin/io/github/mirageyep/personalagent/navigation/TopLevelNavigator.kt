package io.github.mirageyep.personalagent.navigation

import androidx.navigation3.runtime.NavKey

/**
 * Back-stack rules. The stack always starts with [TodayKey] (Home), and every other screen is pushed over it:
 * - [home] pops everything; navigating to [TodayKey] does the same;
 * - Back pops one entry; on `[Today]` it returns false so the system can leave the app.
 *
 * Works on any [MutableList], so it is unit-testable without Compose (the app passes a `NavBackStack`).
 */
class TopLevelNavigator(private val backStack: MutableList<NavKey>) {
    init {
        backStack.removeAll { it == TodayKey }
        backStack.add(0, TodayKey)
    }

    /** What is shown, bottom to top: Home with its neighbors, and everything pushed over it. */
    val screens: List<NavKey>
        get() = listOf(HomeKey) + backStack.drop(1)

    /** The page that was opened from [list]. */
    fun above(list: NavKey): NavKey? = backStack.getOrNull(backStack.lastIndexOf(list) + 1).takeIf { list in backStack }

    val atHome: Boolean
        get() = backStack.size == 1

    /** Back to Home. */
    fun home() {
        while (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
    }

    fun navigate(key: NavKey) {
        if (key == TodayKey) home() else backStack.add(key)
    }

    /** Replaces the current pushed screen with [key] (for example a new provider's editor with its models). */
    fun replace(key: NavKey) {
        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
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

    /** The chat, over Home. If it is open already, it comes back as the user left it. */
    fun showChat(conversationId: String) {
        val i = backStack.indexOfLast { it is ChatKey && it.conversationId == conversationId }
        if (i < 0) home() else while (backStack.size > i + 1) backStack.removeAt(backStack.lastIndex)
        if (i < 0) navigate(ChatKey(conversationId))
    }

    /**
     * From a list that stays visible: what lies above [list] goes, then [key] opens. Nothing happens if it is on top, and
     * a page that lies above [list] already comes back as it was.
     */
    fun openFrom(list: NavKey, key: NavKey) {
        if (backStack.last() == key) return
        cutTo(backStack.lastIndexOf(list) + 1)
        navigate(key)
    }

    /** Closes [key] and everything above it. */
    fun leave(key: NavKey) {
        val i = backStack.lastIndexOf(key)
        if (i > 0) cutTo(i)
    }

    /** An unknown list ([size] 0) cuts nothing. */
    private fun cutTo(size: Int) {
        if (size > 0) while (backStack.size > size) backStack.removeAt(backStack.lastIndex)
    }

    /** Pops one screen. Returns false when already at the root, meaning the app should exit. */
    fun back(): Boolean {
        if (backStack.size <= 1) return false
        backStack.removeAt(backStack.lastIndex)
        return true
    }
}
