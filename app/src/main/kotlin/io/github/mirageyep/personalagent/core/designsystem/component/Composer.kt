package io.github.mirageyep.personalagent.core.designsystem.component

import android.content.res.Configuration
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.util.lerp
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.theme.EmphasizedEasing
import io.github.mirageyep.personalagent.core.designsystem.theme.LocalReduceMotion
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing
import io.github.mirageyep.personalagent.core.designsystem.theme.onPaperContainer
import io.github.mirageyep.personalagent.core.designsystem.theme.paper
import io.github.mirageyep.personalagent.core.ui.lowWindow
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Whether the panel of a [Composer] is open, and how far on its way it is. */
@Stable
class ComposerPanelState(open: Boolean = false) {
    var isOpen by mutableStateOf(open)
        private set

    /** 0 closed, 1 open. It turns the plus and pulls the panel out, so the two are always equally far. */
    internal val turn = Animatable(if (open) 1f else 0f)

    /** How much of the panel stands behind the keyboard already, which uncovers it or comes over it. */
    internal var behindKeyboard by mutableFloatStateOf(0f)

    /** The share of the panel's height that holds the composer up. */
    internal val rise: Float get() = max(turn.value, behindKeyboard)

    /** From the last time it was measured, in pixels. */
    internal var height = 0

    fun open() {
        isOpen = true
    }

    fun close() {
        isOpen = false
    }

    companion object {
        val Saver: Saver<ComposerPanelState, Boolean> = Saver({ it.isOpen }, { ComposerPanelState(it) })
    }
}

@Composable
fun rememberComposerPanelState(): ComposerPanelState = rememberSaveable(saver = ComposerPanelState.Saver) {
    ComposerPanelState()
}

/**
 * Where a message is written (DEC-044). At rest it is a capsule of one line, with the plus and Send at its end. A tap
 * stretches it to the full width, and [choice], the model, comes into its lower corner. It stays that way as long as
 * something is written, attached or [busy], and goes back when the typing ends with nothing in it.
 *
 * The plus turns by an eighth while the [panel] rises out of the lower edge, where the keyboard was. For that the composer
 * keeps clear of the keyboard and the navigation bar by itself: it has to stand at the lower edge of the window.
 *
 * The caller owns [state]. Send is enabled only when there is text (or [hasAttachments]) and [canSend] is true. While
 * [generating] it is a stop button. On a hardware keyboard Enter sends and Shift+Enter adds a line; on-screen Enter adds
 * a line unless [enterToSend].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Composer(
    state: TextFieldState,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
    canSend: Boolean = true,
    placeholder: String = stringResource(R.string.composer_hint),
    generating: Boolean = false,
    onStop: () -> Unit = {},
    enterToSend: Boolean = false,
    /** Something other than text is ready to send, such as an image. */
    hasAttachments: Boolean = false,
    /** Something that belongs to it is going on, such as a sheet it opened. */
    busy: Boolean = false,
    focusRequester: FocusRequester = remember { FocusRequester() },
    /** At rest, before the hint: small signs of what is on for the chat. */
    marks: (@Composable () -> Unit)? = null,
    /** Above the text while it is stretched. */
    header: @Composable () -> Unit = {},
    /** In the lower corner while it is stretched. */
    choice: @Composable () -> Unit = {},
    panelState: ComposerPanelState = rememberComposerPanelState(),
    /** What the plus shows; null for a composer without a plus. */
    panel: (@Composable () -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val written by remember(state) { derivedStateOf { state.text.isNotEmpty() } }
    val worthSending by remember(state) { derivedStateOf { state.text.isNotBlank() } }
    val stretched = focused || busy || hasAttachments || written || panelState.isOpen
    val motion: FiniteAnimationSpec<Float> =
        if (LocalReduceMotion.current) snap() else tween(MOVE_MILLIS, easing = EmphasizedEasing)
    val stretch = animateFloatAsState(if (stretched) 1f else 0f, motion, label = "stretch")
    val ime = WindowInsets.ime
    val navigation = WindowInsets.navigationBars
    val imeTarget = WindowInsets.imeAnimationTarget
    val stands =
        remember(panelState, ime, navigation, imeTarget) { Stands(panelState, ime, navigation, imeTarget) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    PanelMotion(panelState, stands, motion, typing = focused)
    KeyboardWatch(panelState, typing = focused, busy = busy)
    // The field was tapped, also when a hardware keyboard keeps the one on the screen away.
    LaunchedEffect(interactions, panelState) {
        interactions.interactions.filterIsInstance<PressInteraction.Release>().collect { panelState.close() }
    }
    BackHandler(enabled = panelState.isOpen) {
        panelState.close()
        focus.clearFocus()
    }

    // What is out of sight is not there, for screen readers neither.
    val showsRest by remember(stretch) { derivedStateOf { stretch.value < 1f } }
    val showsMore by remember(stretch) { derivedStateOf { stretch.value > 0f } }
    val showsPanel by remember(panelState) { derivedStateOf { panelState.isOpen || panelState.rise > 0f } }
    val sendEnabled = canSend && !generating && (worthSending || hasAttachments)
    val edge by animateColorAsState(
        if (stretched) colors.outline.copy(alpha = 0.6f) else colors.outlineVariant,
        label = "edge"
    )
    Box(
        modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        contentAlignment = Alignment.TopCenter
    ) {
        Layout(
            contents =
                listOf(
                    {
                        if (marks != null && (!stretched || showsRest)) {
                            Row(
                                Modifier
                                    .graphicsLayer { alpha = 1f - stretch.value }
                                    // It belongs to the field: a tap on it begins to write.
                                    .pointerInput(focusRequester) {
                                        detectTapGestures { focusRequester.requestFocus() }
                                    }.height(RowHeight)
                                    .padding(start = FieldStart, end = Spacing.s),
                                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                                verticalAlignment = Alignment.CenterVertically
                            ) { marks() }
                        }
                    },
                    {
                        if (stretched || showsMore) Box(Modifier.graphicsLayer { alpha = stretch.value }) { header() }
                    },
                    {
                        Field(
                            state,
                            placeholder,
                            interactions,
                            focusRequester,
                            enterToSend,
                            onSend = { if (sendEnabled) onSend() }
                        )
                    },
                    {
                        if (stretched || showsMore) {
                            Box(
                                Modifier.graphicsLayer {
                                    // Comes in once there is room for it.
                                    val there = ((stretch.value - 0.3f) / 0.7f).coerceIn(0f, 1f)
                                    alpha = there
                                    scaleX = lerp(0.9f, 1f, there)
                                    scaleY = scaleX
                                    transformOrigin = TransformOrigin(0f, 0.5f)
                                }
                            ) { choice() }
                        }
                    },
                    {
                        Row {
                            if (panel != null) {
                                PlusButton(
                                    open = panelState.isOpen,
                                    turn = { panelState.turn.value },
                                    onClick = {
                                        if (panelState.isOpen) {
                                            panelState.close()
                                            if (focused) keyboard?.show()
                                        } else {
                                            panelState.open()
                                            keyboard?.hide()
                                        }
                                    }
                                )
                            }
                            SendButton(
                                icon = if (generating) R.drawable.ic_stop else R.drawable.ic_arrow_upward,
                                description =
                                    stringResource(if (generating) R.string.composer_stop else R.string.composer_send),
                                onClick = if (generating) onStop else onSend,
                                enabled = generating || sendEnabled
                            )
                        }
                    },
                    { if (panel != null && showsPanel) panel() }
                ),
            modifier =
                Modifier
                    .widthIn(max = Spacing.contentMaxWidth)
                    .padding(horizontal = Spacing.m)
                    .layout { measurable, constraints ->
                        val top = Spacing.xs.roundToPx()

                        fun below() = stands.cardBottom(this) + Spacing.s.roundToPx()
                        val card = measurable.measure(constraints.offset(vertical = -top - below()))
                        // Again, because now the height of the panel is known.
                        val below = below()
                        layout(card.width, top + card.height + below) { card.place(0, top) }
                    }.clip(CardShape)
                    .background(colors.paper)
                    .border(1.dp, edge, CardShape)
        ) { slots, constraints ->
            val s = stretch.value
            val full = constraints.maxWidth
            val rest = min((full * REST_SHARE).roundToInt(), RestMaxWidth.roundToPx())
            val width = lerp(rest, full, s)
            val row = RowHeight.roundToPx()
            val end = Spacing.xs.roundToPx()
            val start = PillInset.roundToPx()

            val rising = slots[PANEL].firstOrNull()?.measure(Constraints.fixedWidth(full))
            panelState.height = rising?.height ?: 0
            val signs = slots[MARKS].firstOrNull()?.measure(Constraints())
            val buttons = slots[BUTTONS].first().measure(Constraints())
            val above = slots[HEADER].firstOrNull()?.measure(Constraints.fixedWidth(full))
            val pill =
                slots[CHOICE].firstOrNull()
                    ?.measure(Constraints(maxWidth = max(0, full - buttons.width - start - 2 * end)))
            val controls = max(row, (pill?.height ?: 0) + 2 * end)

            // At rest the signs take the start of the field, and the hint may come close to the plus.
            val aside = if (signs == null) 0 else ((signs.width - FieldStart.roundToPx()) * (1f - s)).roundToInt()
            val beside = max(0, rest - buttons.width - end - aside + Spacing.s.roundToPx())
            val fieldWidth = lerp(beside, full, s)
            // Never more than the window has, whatever stands above and below the text.
            val aboveHeight = above?.height ?: 0
            val panelRoom = stands.panelRoom(this)
            val fieldMax =
                if (constraints.hasBoundedHeight) {
                    max(row, constraints.maxHeight - aboveHeight - controls - row - panelRoom)
                } else {
                    Constraints.Infinity
                }
            val field = slots[FIELD].first().measure(Constraints(fieldWidth, fieldWidth, row, fieldMax))

            // The field's own margin and that of the row are one.
            val whole = aboveHeight + field.height - FieldOverlap.roundToPx() + controls
            val main = lerp(field.height, whole, s)
            // The middle of the buttons, from the lower edge.
            val middle = lerp(field.height / 2, controls / 2, s)
            // In a low window not everything may fit: then the top is cut off, and never the text and its buttons.
            val cut = if (constraints.hasBoundedHeight) max(0, main + panelRoom - constraints.maxHeight) else 0
            val bottom = main - cut
            layout(width, bottom + panelRoom) {
                val top = (aboveHeight * s).roundToInt() - cut
                above?.place((width - full) / 2, top - aboveHeight)
                field.placeRelative(aside, top)
                signs?.placeRelative(0, top + (field.height - signs.height) / 2)
                pill?.placeRelative(start, bottom - middle - pill.height / 2)
                buttons.placeRelative(width - buttons.width - end, bottom - middle - buttons.height / 2)
                rising?.place((width - full) / 2, bottom)
            }
        }
    }
}

/** The places of what the composer holds. */
private const val MARKS = 0
private const val HEADER = 1
private const val FIELD = 2
private const val CHOICE = 3
private const val BUTTONS = 4
private const val PANEL = 5

/**
 * What stands how high above the lower edge of the window. The panel takes the keyboard's place: while the keyboard goes,
 * the text stays where it is or sinks with it, and never dips and rises again.
 */
private class Stands(
    private val panel: ComposerPanelState,
    private val ime: WindowInsets,
    private val navigation: WindowInsets,
    /** Where the keyboard is headed. */
    private val imeTarget: WindowInsets
) {
    /** The lower edge of the text and its controls. */
    fun contentBottom(density: Density): Int {
        val nav = navigation.getBottom(density)
        return max(max(nav, ime.getBottom(density)), nav + (panel.height * panel.rise).roundToInt())
    }

    /** The lower edge of the card. While the panel opens it goes down behind the keyboard. */
    fun cardBottom(density: Density): Int {
        val nav = navigation.getBottom(density)
        val edge = lerp(max(nav, ime.getBottom(density)), nav, panel.turn.value)
        return min(edge, contentBottom(density))
    }

    fun panelRoom(density: Density): Int = contentBottom(density) - cardBottom(density)

    /** The share of the panel that the keyboard hides. */
    fun covered(density: Density): Float {
        val keyboard = ime.getBottom(density) - navigation.getBottom(density)
        return if (panel.height == 0) 0f else (keyboard.toFloat() / panel.height).coerceIn(0f, 1f)
    }

    /** The keyboard has come, or hides the whole panel already. */
    fun keyboardStands(density: Density): Boolean {
        val keyboard = ime.getBottom(density)
        val target = imeTarget.getBottom(density)
        return covered(density) == 1f || (target > navigation.getBottom(density) && keyboard >= target)
    }
}

/** Opens and closes the panel, together with the keyboard whose place it takes. */
@Composable
private fun PanelMotion(
    panel: ComposerPanelState,
    stands: Stands,
    motion: FiniteAnimationSpec<Float>,
    typing: Boolean
) {
    val density = LocalDensity.current
    // With a hardware keyboard the one on the screen stays away.
    val onScreen = LocalConfiguration.current.hardKeyboardHidden != Configuration.HARDKEYBOARDHIDDEN_NO
    val keyboardComes by rememberUpdatedState(typing && onScreen)
    LaunchedEffect(panel, panel.isOpen) {
        if (panel.isOpen) {
            // Its height is known after the next frame; until then the keyboard still holds the text up.
            repeat(2) { if (panel.height == 0) withFrameNanos {} }
            panel.behindKeyboard = max(panel.behindKeyboard, stands.covered(density))
            panel.turn.animateTo(1f, motion)
            panel.behindKeyboard = 0f
        } else if (panel.rise > 0f) {
            coroutineScope {
                val waits = keyboardComes
                if (waits) panel.behindKeyboard = panel.rise
                launch { panel.turn.animateTo(0f, motion) }
                // It stays until the keyboard has come over it, and nothing moves that need not.
                if (waits) {
                    withTimeoutOrNull(KEYBOARD_COMES_MILLIS) {
                        snapshotFlow { stands.keyboardStands(density) }.first { it }
                    }
                }
                animate(panel.behindKeyboard, 0f, animationSpec = motion) { value, _ -> panel.behindKeyboard = value }
            }
        }
    }
}

/** The keyboard on the screen comes in the panel's place. When it goes and nothing follows, the typing has ended. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeyboardWatch(panel: ComposerPanelState, typing: Boolean, busy: Boolean) {
    // Where it is headed, so that the composer moves together with it.
    val target = WindowInsets.imeAnimationTarget
    val density = LocalDensity.current
    val window = LocalWindowInfo.current
    val focus = LocalFocusManager.current
    val ends by rememberUpdatedState(typing && !busy)
    LaunchedEffect(panel, target, density) {
        var shown = target.getBottom(density) > 0
        snapshotFlow { target.getBottom(density) > 0 }.collect { shows ->
            if (shows && !shown) panel.close()
            // Another window takes the keyboard away too, such as a dialog; then the typing goes on after it.
            if (!shows && shown && ends && !panel.isOpen && window.isWindowFocused) focus.clearFocus()
            shown = shows
        }
    }
}

/** In a low window the bar at the top of the page makes room while somebody writes or the [panel] is open. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun topBarMakesRoom(panel: ComposerPanelState): Boolean = lowWindow() && (WindowInsets.isImeVisible || panel.isOpen)

/** A tap beside everything else ends the typing and closes the panel. */
@Composable
fun Modifier.tapEndsTyping(panel: ComposerPanelState): Modifier {
    val focus = LocalFocusManager.current
    return pointerInput(panel, focus) {
        detectTapGestures {
            panel.close()
            focus.clearFocus()
        }
    }
}

@Composable
private fun Field(
    state: TextFieldState,
    placeholder: String,
    interactions: MutableInteractionSource,
    focusRequester: FocusRequester,
    enterToSend: Boolean,
    onSend: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.bodyLarge
    BasicTextField(
        state = state,
        textStyle = style.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 8),
        interactionSource = interactions,
        // The margin is inside, so that a tap anywhere on the capsule begins to write.
        decorator = { field ->
            Box(
                Modifier
                    .padding(start = FieldStart, end = Spacing.l, top = FieldMargin, bottom = FieldMargin)
                    // Chinese and Japanese lines are a little taller: every script gets the same box.
                    .heightIn(min = LineHeight),
                contentAlignment = Alignment.CenterStart
            ) {
                if (state.text.isEmpty()) {
                    // Inside the field, so screen readers announce it as the field's hint.
                    Text(
                        placeholder,
                        style = style,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                field()
            }
        },
        modifier =
            Modifier
                .focusRequester(focusRequester)
                .onPreviewKeyEvent { event ->
                    val enter = event.key == Key.Enter || event.key == Key.NumPadEnter
                    val onScreen = event.nativeKeyEvent.flags and KeyEvent.FLAG_SOFT_KEYBOARD != 0
                    if (!enter || event.isShiftPressed || onScreen) return@onPreviewKeyEvent false
                    if (event.type == KeyEventType.KeyDown) onSend()
                    true
                },
        keyboardOptions =
            KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = if (enterToSend) ImeAction.Send else ImeAction.Default
            ),
        onKeyboardAction = { default -> if (enterToSend) onSend() else default() }
    )
}

/** The plus becomes a cross as [turn] goes from 0 to 1. */
@Composable
private fun PlusButton(open: Boolean, turn: () -> Float, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    IconButton(onClick = onClick) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(DiscSize)
                    .graphicsLayer { alpha = turn() }
                    .background(colors.onPaperContainer, CircleShape)
            )
            Icon(
                painterResource(R.drawable.ic_add),
                contentDescription = stringResource(if (open) R.string.action_close else R.string.composer_more),
                tint = colors.onSurfaceVariant,
                modifier = Modifier.graphicsLayer { rotationZ = 45f * turn() }
            )
        }
    }
}

/** A disc with an even margin inside the round end of the composer; the touch target fills that margin. */
@Composable
private fun SendButton(@DrawableRes icon: Int, description: String, onClick: () -> Unit, enabled: Boolean) {
    val colors = MaterialTheme.colorScheme
    val disc by animateColorAsState(if (enabled) colors.primary else colors.onPaperContainer, label = "disc")
    val sign by animateColorAsState(if (enabled) colors.onPrimary else colors.onSurfaceVariant, label = "sign")
    Box(Modifier.size(Spacing.minTouchTarget), contentAlignment = Alignment.Center) {
        FilledIconButton(
            onClick = onClick,
            enabled = enabled,
            colors =
                IconButtonDefaults.filledIconButtonColors(
                    containerColor = disc,
                    contentColor = sign,
                    disabledContainerColor = disc,
                    disabledContentColor = sign
                ),
            modifier = Modifier.size(DiscSize).semantics { contentDescription = description }
        ) {
            Crossfade(icon, label = "send or stop") {
                Icon(painterResource(it), contentDescription = null, modifier = Modifier.size(22.dp))
            }
        }
    }
}

/** At rest the composer has a round end at either side. The disc and the model's pill are concentric with it. */
private val RowHeight = 56.dp
private val CardShape = RoundedCornerShape(RowHeight / 2)
private val DiscSize = 40.dp

/** From the card's edge to the pill in its corner, on both sides of the corner. All that stands in the card begins here. */
val PillInset = 10.dp
internal val PillHeight = 36.dp

private val FieldStart = 20.dp
private val FieldMargin = 14.dp

/** How far the row of controls reaches into the field's lower margin. */
private val FieldOverlap = 8.dp

/** Room for one line of body text in any script. */
private val LineHeight = 28.dp

/** At rest: this share of the width it has when it is stretched, and never more than that much. */
private const val REST_SHARE = 0.84f
private val RestMaxWidth = 480.dp

private const val MOVE_MILLIS = 300

/** A keyboard that starts anew can take this long. */
private const val KEYBOARD_COMES_MILLIS = 600L
