package io.github.mirageyep.personalagent.core.designsystem.component

import android.view.KeyEvent
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.theme.Spacing

/**
 * Message composer in two halves: the text field above, and a row of controls below, with the [more] button (the
 * plus) next to Send. The caller owns [state] (`rememberTextFieldState()` in UI, or a `TextFieldState` in a ViewModel).
 * Send is enabled only when there is text (or [hasAttachments]) and [canSend] is true (for example, a model is
 * configured).
 *
 * While [generating], the send button becomes a stop button. On a hardware keyboard Enter sends and Shift+Enter adds
 * a line; on-screen Enter adds a line unless [enterToSend].
 */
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
    /** Shown above the text field, inside the composer. */
    header: @Composable () -> Unit = {},
    focusRequester: FocusRequester? = null,
    /** Lines the empty field takes, so the composer reads as a place to write. */
    minLines: Int = 2,
    /** The lower half, from the start: choices such as the model and how hard it thinks. */
    controls: @Composable RowScope.() -> Unit = {},
    /** Next to Send: the plus button with its menu. */
    more: (@Composable () -> Unit)? = null,
    /** Next to Send: the microphone. It takes the place of Send while there is nothing to send, so the chips have room. */
    voice: (@Composable () -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    val sendEnabled = canSend && !generating && (state.text.isNotBlank() || hasAttachments)
    val style = MaterialTheme.typography.bodyLarge
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = modifier
    ) {
        Column {
            header()
            BasicTextField(
                state = state,
                textStyle = style.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = minLines, maxHeightInLines = 8),
                // Inside the field, so screen readers announce it as the field's hint.
                decorator = { field ->
                    Box {
                        if (state.text.isEmpty()) {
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
                        .fillMaxWidth()
                        // Clear of the round corners: about 12dp from the curve, not only from the straight edges.
                        .padding(start = Spacing.xl, end = Spacing.xl, top = Spacing.l, bottom = Spacing.xs)
                        // Chinese and Japanese lines are a little taller: every script gets the same box.
                        .heightIn(min = LineHeight * minLines)
                        .then(if (focusRequester == null) Modifier else Modifier.focusRequester(focusRequester))
                        .onPreviewKeyEvent { event ->
                            val enter = event.key == Key.Enter || event.key == Key.NumPadEnter
                            val onScreen = event.nativeKeyEvent.flags and KeyEvent.FLAG_SOFT_KEYBOARD != 0
                            if (!enter || event.isShiftPressed || onScreen) return@onPreviewKeyEvent false
                            if (event.type == KeyEventType.KeyDown && sendEnabled) onSend()
                            true
                        },
                keyboardOptions =
                    KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = if (enterToSend) ImeAction.Send else ImeAction.Default
                    ),
                onKeyboardAction = { default ->
                    if (!enterToSend) {
                        default()
                    } else if (sendEnabled) {
                        onSend()
                    }
                }
            )
            Row(
                // The chips' text lines up with the field's; Send sits evenly inside the round corner.
                Modifier.fillMaxWidth().padding(start = Spacing.m, end = Spacing.s, bottom = Spacing.s),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    content = controls
                )
                more?.invoke()
                voice?.invoke()
                if (voice == null || generating || state.text.isNotBlank() || hasAttachments) {
                    SendButton(
                        icon = if (generating) R.drawable.ic_stop else R.drawable.ic_arrow_upward,
                        description =
                            stringResource(if (generating) R.string.composer_stop else R.string.composer_send),
                        onClick = if (generating) onStop else onSend,
                        enabled = generating || sendEnabled
                    )
                }
            }
        }
    }
}

/** Room for one line of body text in any script. */
private val LineHeight = 28.dp

/** The plus next to Send. Its [menu] is anchored to it, so a bubble opens from the button. */
@Composable
fun ComposerPlusButton(onClick: () -> Unit, modifier: Modifier = Modifier, menu: @Composable () -> Unit = {}) {
    Box(modifier) {
        IconButton(onClick = onClick) {
            Icon(
                painterResource(R.drawable.ic_add),
                contentDescription = stringResource(R.string.composer_more),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        menu()
    }
}

/** A disc with an even 14dp margin inside the composer's 32dp corner; the touch target fills that margin. */
@Composable
private fun SendButton(@DrawableRes icon: Int, description: String, onClick: () -> Unit, enabled: Boolean) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(Spacing.minTouchTarget), contentAlignment = Alignment.Center) {
        FilledIconButton(
            onClick = onClick,
            enabled = enabled,
            colors =
                IconButtonDefaults.filledIconButtonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary,
                    disabledContainerColor = colors.surfaceContainerHigh,
                    disabledContentColor = colors.onSurfaceVariant
                ),
            modifier = Modifier.size(36.dp)
        ) {
            Icon(painterResource(icon), contentDescription = description, modifier = Modifier.size(20.dp))
        }
    }
}
