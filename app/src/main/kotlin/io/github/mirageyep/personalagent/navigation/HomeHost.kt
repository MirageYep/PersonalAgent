package io.github.mirageyep.personalagent.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.HistoricalChange
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker1D
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.rememberLifecycleOwner
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.theme.Durations
import io.github.mirageyep.personalagent.core.designsystem.theme.EmphasizedEasing
import io.github.mirageyep.personalagent.core.designsystem.theme.slidingEdge
import io.github.mirageyep.personalagent.core.ui.LocalPageCovered
import io.github.mirageyep.personalagent.core.ui.wideWindow
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * A page that slides over Home from one of its edges and covers all of it: [progress] 0 is closed, 1 is open. A finger
 * can hold it anywhere in between; letting go settles it on the nearer side, or the way it was flung.
 */
@Stable
class SidePageState(open: Boolean = false) {
    var progress by mutableFloatStateOf(if (open) 1f else 0f)
        private set

    /** Where it rests or is headed: it counts as open from the moment it starts to open. */
    var isOpen by mutableStateOf(open)
        private set

    /** Some of it is on the screen. */
    val isVisible: Boolean get() = progress > 0f

    private val mutex = MutatorMutex()

    suspend fun open() = animateTo(true)

    suspend fun close() = animateTo(false)

    suspend fun snapTo(open: Boolean) = mutex.mutate {
        isOpen = open
        progress = if (open) 1f else 0f
    }

    /** Stops a running animation, so that a finger can take over. */
    internal suspend fun stop() = mutex.mutate(MutatePriority.UserInput) {}

    /** Moves it by a share of the width, toward open when positive. */
    internal fun dragBy(fraction: Float) {
        progress = (progress + fraction).coerceIn(0f, 1f)
    }

    /** After a drag. [velocity] is in widths per second, toward open when positive. */
    internal suspend fun settle(velocity: Float) = animateTo(
        when {
            velocity > FLING -> true
            velocity < -FLING -> false
            else -> progress > 0.5f
        }
    )

    private suspend fun animateTo(open: Boolean) = mutex.mutate {
        isOpen = open
        animate(progress, if (open) 1f else 0f, animationSpec = tween(Durations.LONG, easing = EmphasizedEasing)) {
                v,
                _
            ->
            progress = v
        }
    }

    companion object {
        /** About 400 dp a second on a phone, as for Material's drawer. */
        private const val FLING = 1f

        val Saver: Saver<SidePageState, Boolean> = Saver({ it.isOpen }, { SidePageState(it) })
    }
}

@Composable
fun rememberSidePageState(): SidePageState = rememberSaveable(saver = SidePageState.Saver) { SidePageState() }

/** Home moves less than the page that covers it and is dimmed, as a screen below another one (`slideOver`). */
private const val PARALLAX = 4
private const val DIMMED = 0.5f

/**
 * Home between its two neighbors, without a navigation bar: a swipe toward the end pulls in the [chats] from the start, a
 * swipe toward the start pulls in the [tasks] from the end. Both cover the whole screen, and Back closes whichever is
 * open. In the middle stands [home], or the chat that was opened there ([LocalChatInHome]), which Back closes next. In a
 * wide window the chats stand beside it instead (PLAN §9.6.6).
 */
@Composable
fun HomeHost(
    modifier: Modifier = Modifier,
    chatsState: SidePageState = rememberSidePageState(),
    tasksState: SidePageState = rememberSidePageState(),
    chats: @Composable () -> Unit = {},
    tasks: @Composable () -> Unit = {},
    onCloseChat: () -> Unit = {},
    home: @Composable () -> Unit
) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val wide = wideWindow()
    LaunchedEffect(wide) { if (wide) chatsState.snapTo(false) }
    val covered = chatsState.isOpen || tasksState.isOpen
    // The keyboard belongs to the page that is left: Home's when one opens, that of the search when the chats close.
    var typingInChats by remember { mutableStateOf(false) }
    LaunchedEffect(covered) { if (covered || typingInChats) focus.clearFocus() }
    // Before the chat's own and those of the pages, which come first that way. Not left to the display: that would show
    // the page below as soon as a back gesture begins, and here the two share one place.
    BackHandler(enabled = LocalChatInHome.current != null, onBack = onCloseChat)
    var width by remember { mutableIntStateOf(0) }
    // +1 when the tasks come in from the right.
    val fromEnd = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    Box(modifier.fillMaxSize().onSizeChanged { width = it.width }) {
        val openTasks = stringResource(R.string.tasks_title)
        // Read when a finger comes down: the drag itself makes a page visible and must not end the gesture.
        val canSwipe by rememberUpdatedState(!chatsState.isVisible && !tasksState.isVisible)
        val chatsBeside by rememberUpdatedState(wide)
        val hidden by
            remember(chatsState, tasksState) {
                derivedStateOf { chatsState.progress == 1f || tasksState.progress == 1f }
            }
        Box(
            Modifier
                .fillMaxSize()
                // The Tab key goes on in the page that covers it.
                .focusProperties { onEnter = { if (covered) cancelFocusChange() } }
                .focusGroup()
                .swipeToNeighbor(
                    neighbor = { toEnd ->
                        when {
                            !toEnd -> tasksState
                            chatsBeside -> null
                            else -> chatsState
                        }
                    },
                    canStart = { canSwipe },
                    fromEnd = fromEnd,
                    scope = scope
                ).graphicsLayer {
                    // One of the two is always 0.
                    val shift = tasksState.progress - chatsState.progress
                    translationX = -fromEnd * shift * size.width / PARALLAX
                    alpha = 1f - abs(shift) * (1f - DIMMED)
                }.then(
                    // Covered, it is out of reach for screen readers too.
                    if (hidden) {
                        Modifier.clearAndSetSemantics {}
                    } else {
                        Modifier.semantics {
                            customActions =
                                listOf(
                                    CustomAccessibilityAction(openTasks) {
                                        scope.launch { tasksState.open() }
                                        true
                                    }
                                )
                        }
                    }
                )
        ) {
            CompositionLocalProvider(LocalPageCovered provides covered) {
                HomePlace(hidden = { hidden }, start = home)
            }
        }
        val saved = rememberSaveableStateHolder()
        if (!wide) {
            SidePage(
                chatsState,
                // From the left, unless the language is read from the right.
                side = -fromEnd,
                width = width,
                title = stringResource(R.string.sessions_title),
                modifier = Modifier.onFocusChanged { typingInChats = it.hasFocus }.testTag("chats page")
            ) { saved.SaveableStateProvider("chats") { chats() } }
        }
        SidePage(
            tasksState,
            side = fromEnd,
            width = width,
            title = stringResource(R.string.tasks_title),
            modifier = Modifier.testTag("tasks page")
        ) { saved.SaveableStateProvider("tasks") { tasks() } }
    }
}

/**
 * What stands between the neighbors: [start], where a new chat begins, or the chat that was opened there. The two change
 * in place, without a page that moves, and unseen while a neighbor covers them ([hidden]).
 */
@Composable
private fun HomePlace(hidden: () -> Boolean, start: @Composable () -> Unit) {
    // It keeps what was typed while a chat has its place.
    val saved = rememberSaveableStateHolder()
    AnimatedContent(
        targetState = LocalChatInHome.current,
        modifier = Modifier.fillMaxSize(),
        transitionSpec = {
            if (hidden()) stay() else fadeIn(tween(Durations.MEDIUM)) togetherWith fadeOut(tween(Durations.MEDIUM))
        },
        contentKey = { it?.contentKey },
        label = "home"
    ) { chat ->
        // The one that leaves counts as stopped at once: reading aloud ends.
        val leaving = transition.targetState == EnterExitState.PostExit
        val owner = rememberLifecycleOwner(if (leaving) Lifecycle.State.CREATED else Lifecycle.State.RESUMED)
        CompositionLocalProvider(LocalLifecycleOwner provides owner) {
            Box(Modifier.fillMaxSize()) {
                if (chat == null) saved.SaveableStateProvider("start") { start() } else chat.Content()
            }
        }
    }
}

/** A neighbor of Home. [side] is +1 when it comes in from the right, -1 from the left. */
@Composable
private fun SidePage(
    state: SidePageState,
    side: Float,
    width: Int,
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    // Also while it is open but dragged all the way out, so that letting go still settles it.
    if (!state.isVisible && !state.isOpen) return
    val scope = rememberCoroutineScope()
    val drag = rememberDraggableState { dx -> if (width > 0) state.dragBy(-dx * side / width) }
    // After Home and before the page's own, so that a search in the chats ends before the page closes.
    BackHandler(enabled = state.isOpen) { scope.launch { state.close() } }
    // The Surface keeps touches from reaching Home below.
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier =
            modifier
                .fillMaxSize()
                .graphicsLayer { translationX = side * (1f - state.progress) * size.width }
                .slidingEdge(MaterialTheme.colorScheme.outlineVariant, left = side > 0)
                .draggable(
                    drag,
                    Orientation.Horizontal,
                    onDragStarted = { state.stop() },
                    onDragStopped = { v -> state.settle(if (width > 0) -v * side / width else 0f) }
                ).semantics {
                    isTraversalGroup = true
                    paneTitle = title
                },
        content = content
    )
}

/**
 * Pulls in a neighbor with a horizontal drag. Whatever inside takes a touch comes first, such as a block of code that
 * scrolls sideways; vertical drags are left to the lists. [neighbor] is asked with the direction, toward the end or not.
 *
 * It stays attached for the whole gesture and asks [canStart] only when a finger comes down. A drag that it took always
 * ends with an open or a closed page. It is closed when Android takes the touch away, as for a back gesture from the edge,
 * which begins as a swipe here too.
 */
private fun Modifier.swipeToNeighbor(
    neighbor: (toEnd: Boolean) -> SidePageState?,
    canStart: () -> Boolean,
    fromEnd: Float,
    scope: CoroutineScope
): Modifier = pointerInput(fromEnd) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (!canStart() || size.width <= 0) return@awaitEachGesture
        val slop = viewConfiguration.touchSlop
        val pace = Pace(down)
        var total = Offset.Zero
        val state: SidePageState
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
            if (!change.pressed || change.isConsumed) return@awaitEachGesture
            pace.add(change)
            total += change.positionChange()
            if (total.getDistance() < slop) continue
            if (abs(total.x) <= abs(total.y)) return@awaitEachGesture
            state = neighbor(total.x * fromEnd > 0f) ?: return@awaitEachGesture
            change.consume()
            break
        }
        // How much of the page a move to the right opens.
        val share = (if (total.x > 0f) 1f else -1f) / size.width
        scope.launch(start = CoroutineStart.UNDISPATCHED) { state.stop() }
        var lifted: PointerInputChange? = null
        try {
            // From where the finger came down, so the page follows it exactly.
            state.dragBy(total.x * share)
            while (true) {
                // Before anything inside: from here on the gesture belongs to the page.
                val change =
                    awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) {
                    // A touch that was taken away ends as consumed.
                    lifted = change.takeUnless { it.isConsumed }
                    break
                }
                pace.add(change)
                state.dragBy(change.positionChange().x * share)
                change.consume()
            }
        } finally {
            val velocity = lifted?.let { pace.until(it) * share }
            scope.launch { if (velocity == null) state.close() else state.settle(velocity) }
        }
    }
}

/**
 * How fast a finger that came [down] moves sideways, in pixels a second. It adds up what moved the finger: Compose's
 * usual curve through the points can be wrong even about the direction when many of them come at almost the same time.
 */
private class Pace(down: PointerInputChange) {
    private val tracker = VelocityTracker1D(isDataDifferential = true)
    private var last = HistoricalChange(down.uptimeMillis, down.position)

    fun add(move: PointerInputChange) {
        // Moves can come in batches.
        for (point in move.historical + HistoricalChange(move.uptimeMillis, move.position)) {
            tracker.addDataPoint(point.uptimeMillis, point.position.x - last.position.x)
            last = point
        }
    }

    /** At the end: a finger that rested before it was [lifted] has no speed. */
    fun until(lifted: PointerInputChange): Float =
        if (lifted.uptimeMillis - last.uptimeMillis > RESTING) 0f else tracker.calculateVelocity()

    private companion object {
        /** In milliseconds, as in Compose. */
        const val RESTING = 40
    }
}
