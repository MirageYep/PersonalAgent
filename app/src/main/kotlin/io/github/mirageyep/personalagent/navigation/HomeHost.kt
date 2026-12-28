package io.github.mirageyep.personalagent.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.theme.Durations
import io.github.mirageyep.personalagent.core.designsystem.theme.EmphasizedEasing
import io.github.mirageyep.personalagent.core.ui.LocalPageCovered
import io.github.mirageyep.personalagent.core.ui.wideWindow
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * A page that slides over Home from the end edge and covers all of it: [progress] 0 is closed, 1 is open. A finger can
 * hold it anywhere in between; letting go settles it on the nearer side, or the way it was flung.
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

/** The drawer takes three quarters of a phone screen, and stays a column on a wide one. */
private val MaxDrawerWidth = 360.dp
private const val DRAWER_SHARE = 0.75f

/** Home moves less than the page that covers it and is dimmed, as a screen below another one (`slideOver`). */
private const val PARALLAX = 4
private const val DIMMED = 0.5f

/**
 * Home, with two neighbors and no navigation bar: the chats in a drawer that a swipe toward the end pulls in from the
 * start (¾ of the width), and the terminal [tasks] on a page that a swipe toward the start pulls in from the end over
 * the whole screen. Back closes whichever is open. In a wide window there is no drawer (PLAN §9.6.6).
 */
@Composable
fun HomeHost(
    modifier: Modifier = Modifier,
    drawerState: DrawerState = rememberDrawerState(DrawerValue.Closed),
    tasksState: SidePageState = rememberSidePageState(),
    drawer: @Composable () -> Unit = {},
    tasks: @Composable () -> Unit = {},
    home: @Composable () -> Unit
) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    // The chats stand beside Home. The drawer stays in the tree, closed and empty: without it Home would lose its state.
    val wide = wideWindow()
    LaunchedEffect(wide) { if (wide) drawerState.snapTo(DrawerValue.Closed) }
    // The keyboard does not stay up over a page without a text field.
    LaunchedEffect(tasksState.isOpen) { if (tasksState.isOpen) focus.clearFocus() }
    BackHandler(enabled = tasksState.isOpen) { scope.launch { tasksState.close() } }
    BoxWithConstraints(modifier) {
        val drawerWidth = min(maxWidth * DRAWER_SHARE, MaxDrawerWidth)
        val width = constraints.maxWidth.toFloat()
        // +1 when the page comes in from the right.
        val fromEnd = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
        val progress = tasksState.progress
        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = !wide && (drawerState.isOpen || !tasksState.isVisible),
            drawerContent = {
                ModalDrawerSheet(
                    drawerState = drawerState,
                    drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    windowInsets = WindowInsets(0.dp),
                    modifier = Modifier.width(drawerWidth).fillMaxHeight().testTag("drawer sheet")
                ) {
                    // Closed, it is off the screen: screen readers must not find it there.
                    val hidden = drawerState.isClosed && !drawerState.isAnimationRunning
                    if (!wide) Box(if (hidden) Modifier.clearAndSetSemantics {} else Modifier) { drawer() }
                }
            }
        ) {
            val openTasks = stringResource(R.string.tasks_title)
            // Read when a finger comes down: the drag itself makes the page visible and must not end the gesture.
            val canSwipe by rememberUpdatedState(
                drawerState.isClosed && !drawerState.isAnimationRunning && !tasksState.isVisible
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .swipeToOpen(tasksState, { canSwipe }, width, fromEnd, scope)
                    .graphicsLayer {
                        translationX = -fromEnd * progress * width / PARALLAX
                        alpha = 1f - progress * (1f - DIMMED)
                    }
                    .then(
                        // Covered, it is out of reach for screen readers too.
                        if (progress == 1f) {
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
                CompositionLocalProvider(
                    LocalPageCovered provides (tasksState.isOpen || drawerState.isOpen),
                    content = home
                )
            }
        }
        val saved = rememberSaveableStateHolder()
        // Also while it is open but dragged all the way out, so that letting go still settles it.
        if (tasksState.isVisible || tasksState.isOpen) {
            val drag = rememberDraggableState { dx -> tasksState.dragBy(-dx * fromEnd / width) }
            // Over the drawer's scrim as well; the Surface keeps touches from reaching Home below.
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .offset { IntOffset(((1f - progress) * width).roundToInt(), 0) }
                        .draggable(
                            drag,
                            Orientation.Horizontal,
                            onDragStarted = { tasksState.stop() },
                            onDragStopped = { v -> tasksState.settle(-v * fromEnd / width) }
                        )
                        .testTag("tasks page")
            ) { saved.SaveableStateProvider("tasks") { tasks() } }
        }
    }
    // After the drawer, so that Back closes it before anything else.
    BackHandler(enabled = drawerState.isOpen) { scope.launch { drawerState.close() } }
}

/**
 * Pulls the page in with a horizontal drag toward the start. It looks at the touch before anything inside (the Initial
 * pass) and takes only such a drag, so that a drag the other way still opens the drawer and vertical ones still scroll.
 *
 * It stays attached for the whole gesture and asks [canStart] only when a finger comes down; however the gesture ends,
 * even cancelled, a drag it took is settled, so the page never stays half open.
 */
private fun Modifier.swipeToOpen(
    state: SidePageState,
    canStart: () -> Boolean,
    width: Float,
    fromEnd: Float,
    scope: CoroutineScope
): Modifier = pointerInput(state, width, fromEnd) {
    if (width <= 0f) return@pointerInput
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!canStart()) return@awaitEachGesture
        val slop = viewConfiguration.touchSlop
        // Moves can come in batches; the tracker takes their history too.
        val tracker = VelocityTracker()
        tracker.addPointerInputChange(down)
        var total = Offset.Zero
        while (true) {
            val change =
                awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                    ?: return@awaitEachGesture
            if (!change.pressed || change.isConsumed) return@awaitEachGesture
            tracker.addPointerInputChange(change)
            total += change.positionChange()
            if (total.getDistance() < slop) continue
            if (-total.x * fromEnd <= 0f || abs(total.x) <= abs(total.y)) return@awaitEachGesture
            change.consume()
            break
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) { state.stop() }
        try {
            // From where the finger came down, so the page follows it exactly.
            state.dragBy(-total.x * fromEnd / width)
            while (true) {
                val change =
                    awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                tracker.addPointerInputChange(change)
                if (!change.pressed) break
                state.dragBy(-change.positionChange().x * fromEnd / width)
                change.consume()
            }
        } finally {
            val velocity = -tracker.calculateVelocity().x * fromEnd / width
            scope.launch { state.settle(velocity) }
        }
    }
}
