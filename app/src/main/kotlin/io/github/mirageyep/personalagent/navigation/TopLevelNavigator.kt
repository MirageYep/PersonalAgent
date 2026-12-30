package io.github.mirageyep.personalagent.navigation

import androidx.navigation3.runtime.NavKey

/**
 * Back-stack rules. The stack always starts with [TodayKey] (Home), and every other screen is pushed over it:
 * - a chat directly above it can stand in Home's place ([showChat]), and Back brings the page for a new chat again;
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

    /** The chat in Home's place; null while the page for a new chat is there. */
    val chatInHome: ChatKey?
        get() = (backStack.getOrNull(1) as? ChatKey)?.takeIf { it.inHome }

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

    /**
     * The chat in Home's place, instead of the one that was there. If it is open already, it comes back as the user left
     * it, unless [messageId] asks for a place in it.
     */
    fun showChat(conversationId: String, messageId: String? = null) {
        val key = ChatKey(conversationId, messageId, inHome = true)
        val open = backStack.indexOfLast { it is ChatKey && it.conversationId == conversationId }
        when {
            messageId == null && open > 0 -> cutTo(open + 1)

            backStack.last() == key -> Unit

            else -> {
                home()
                navigate(key)
            }
        }
    }

    /**
     * From a list that stays visible: what lies above [list] goes, then [key] opens. Nothing happens if it is on top, and
     * a page that lies above [list] already comes back as it was. A chat in Home's place belongs to Home and stays.
     */
    fun openFrom(list: NavKey, key: NavKey) {
        if (backStack.last() == key) return
        val chat = if (list == TodayKey && chatInHome != null) 1 else 0
        cutTo(backStack.lastIndexOf(list) + 1 + chat)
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
