package io.github.mirageyep.personalagent.navigation

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.rememberLifecycleOwner
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.NavMetadataKey
import androidx.navigation3.runtime.get
import androidx.navigation3.runtime.metadata
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.LocalPane
import io.github.mirageyep.personalagent.core.designsystem.component.Pane
import io.github.mirageyep.personalagent.core.designsystem.theme.Durations
import io.github.mirageyep.personalagent.core.designsystem.theme.slideBack
import io.github.mirageyep.personalagent.core.designsystem.theme.slideOver

/** The role of a page, on its entry. */
object PaneKey : NavMetadataKey<PaneRole>

/** The page of [key] with its role. */
fun NavEntry<NavKey>.withRole(key: NavKey): NavEntry<NavKey> {
    val role = key.paneRole ?: return this
    return NavEntry(key, contentKey, metadata + metadata { put(PaneKey, role) }) { Content() }
}

/** The chat in Home's place, for `HomeHost`; null while the page for a new chat is there. A scene sets it. */
val LocalChatInHome = compositionLocalOf<NavEntry<NavKey>?> { null }

/** Home over the whole window. With and without a chat in its place it is one scene, so nothing slides over it. */
class HomeScene(val home: NavEntry<NavKey>, val chat: NavEntry<NavKey>?) : Scene<NavKey> {
    override val key: Any = "home"

    override val entries = listOfNotNull(home, chat)

    /** None: `HomeHost` closes the chat itself. */
    override val previousEntries = emptyList<NavEntry<NavKey>>()

    override val content: @Composable () -> Unit = {
        CompositionLocalProvider(LocalChatInHome provides chat) { home.Content() }
    }

    override fun equals(other: Any?) = other is HomeScene && entries == other.entries

    override fun hashCode() = entries.hashCode()

    companion object : SceneStrategy<NavKey> {
        override fun SceneStrategyScope<NavKey>.calculateScene(entries: List<NavEntry<NavKey>>): Scene<NavKey>? =
            scene(entries)

        /** Null when a page lies over it. */
        internal fun scene(entries: List<NavEntry<NavKey>>): HomeScene? {
            val chat = entries.last().takeIf { it.metadata[PaneKey] == PaneRole.IN_HOME }
            return if (chat != null || entries.size == 1) HomeScene(entries.first(), chat) else null
        }
    }
}

/** What stands in a pane without being a page. Made once: what changes in them is read inside, as state. */
class PaneSlots(val chats: @Composable () -> Unit, val choose: @Composable () -> Unit)

/** Two pages side by side in a wide window: the list at the left, the page on top at the right (PLAN §9.6.6). */
class TwoPanes(private val slots: PaneSlots, private val wide: Boolean) : SceneStrategy<NavKey> {
    override fun SceneStrategyScope<NavKey>.calculateScene(entries: List<NavEntry<NavKey>>): Scene<NavKey>? =
        scene(entries)

    /** Null: one page, as in a narrow window. */
    internal fun scene(entries: List<NavEntry<NavKey>>): TwoPaneScene? {
        fun role(i: Int) = entries[i].metadata[PaneKey]
        val top = entries.lastIndex
        if (!wide || role(top) == PaneRole.WHOLE || entries.indices.any { role(it) == PaneRole.INPUT }) return null
        val inHome = role(top) == PaneRole.IN_HOME
        val besideChats = inHome || role(top) == PaneRole.BESIDE_CHATS
        val list = if (besideChats) -1 else entries.indices.indexOfLast { role(it) == PaneRole.LIST }
        if (list < 0) {
            return TwoPaneScene(
                key = "chats",
                slots = slots,
                list = null,
                page = if (inHome) entries[top - 1] else entries[top],
                chat = entries[top].takeIf { inHome },
                // From a chat in Home's place the way back is the list beside it.
                arrow = top > 0 && !inHome,
                stack = entries.map { it.contentKey },
                // `HomeHost` closes the chat in its place itself.
                previousEntries = if (inHome) emptyList() else entries.dropLast(1)
            )
        }
        return TwoPaneScene(
            key = "settings",
            slots = slots,
            list = entries[list],
            page = entries[top].takeIf { top > list },
            chat = null,
            arrow = top > list + 1,
            stack = entries.map { it.contentKey },
            // From the first page Back leaves Settings: the list beside it is no step.
            previousEntries = if (top <= list + 1) entries.take(list) else entries.dropLast(1)
        )
    }
}

/**
 * [list] is null for the chats, [page] while nothing was chosen yet. [chat] stands in the place of Home, which is the
 * [page] then. [stack] has the keys of all pages, bottom to top.
 */
class TwoPaneScene(
    override val key: Any,
    private val slots: PaneSlots,
    val list: NavEntry<NavKey>?,
    val page: NavEntry<NavKey>?,
    val chat: NavEntry<NavKey>?,
    val arrow: Boolean,
    private val stack: List<Any>,
    override val previousEntries: List<NavEntry<NavKey>>
) : Scene<NavKey> {
    override val entries = listOfNotNull(list, page, chat)

    override val content: @Composable () -> Unit = {
        Row(Modifier.fillMaxSize()) {
            val title = stringResource(if (list == null) R.string.sessions_title else R.string.settings_title)
            Box(
                Modifier
                    .width(ListWidth)
                    .fillMaxHeight()
                    .consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.End))
                    .semantics {
                        isTraversalGroup = true
                        paneTitle = title
                    }
                    .focusGroup()
                    .testTag("left pane")
            ) { if (list == null) slots.chats() else list.Content() }
            VerticalDivider()
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clipToBounds()
                    .consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
                    .semantics { isTraversalGroup = true }
                    .focusGroup()
                    .testTag("right pane")
            ) { RightPane(Right(page, chat, arrow, stack), slots.choose) }
        }
    }

    /** Never the slots: they are made once. */
    override fun equals(other: Any?) = other is TwoPaneScene && key == other.key && entries == other.entries &&
        arrow == other.arrow && stack == other.stack && previousEntries == other.previousEntries

    override fun hashCode() = 31 * key.hashCode() + stack.hashCode()
}

private val ListWidth = 360.dp

private class Right(val page: NavEntry<NavKey>?, val chat: NavEntry<NavKey>?, val arrow: Boolean, val stack: List<Any>)

/** Moves by itself, while the list stands still. */
@Composable
private fun RightPane(right: Right, choose: @Composable () -> Unit) = AnimatedContent(
    targetState = right,
    modifier = Modifier.fillMaxSize(),
    transitionSpec = {
        val from = initialState.page?.contentKey
        val to = targetState.page?.contentKey
        when {
            from != null && to != null && from in targetState.stack.dropLast(1) -> slideOver()
            from != null && to != null && to in initialState.stack.dropLast(1) -> slideBack()
            else -> fadeIn(tween(Durations.MEDIUM)) togetherWith fadeOut(tween(Durations.MEDIUM))
        }
    },
    contentKey = { it.page?.contentKey },
    label = "right pane"
) { shown ->
    // The page that leaves counts as stopped at once: listening and reading aloud end.
    val leaving = transition.targetState == EnterExitState.PostExit
    val owner = rememberLifecycleOwner(if (leaving) Lifecycle.State.CREATED else Lifecycle.State.RESUMED)
    CompositionLocalProvider(
        LocalLifecycleOwner provides owner,
        LocalPane provides Pane(shown.arrow),
        LocalChatInHome provides shown.chat
    ) {
        Box(Modifier.fillMaxSize()) { shown.page?.Content() ?: choose() }
    }
}

/** The same page on top: only the number of panes has changed. */
fun AnimatedContentTransitionScope<Scene<NavKey>>.samePage() =
    initialState.entries.lastOrNull()?.contentKey == targetState.entries.lastOrNull()?.contentKey

fun stay(): ContentTransform = EnterTransition.None togetherWith ExitTransition.None
