package io.github.mirageyep.personalagent.core.designsystem.component

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.delete
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import io.github.mirageyep.personalagent.core.common.cutText

/**
 * A [TextFieldState] for a field whose text lives elsewhere, such as in a ViewModel.
 *
 * [value] usually comes back a little later than it was typed. Putting it into the field then would undo what was typed
 * in the meantime, so only values this field did not send itself are taken over.
 *
 * With [saved] the text is part of the state that Android writes to disk. Secrets must not be: after a rotation the
 * ViewModel brings them back, and after the end of the process they are gone.
 */
@Composable
internal fun rememberLinkedTextFieldState(
    value: String,
    onValueChange: (String) -> Unit,
    saved: Boolean = true
): TextFieldState {
    val state = if (saved) rememberTextFieldState(value) else remember { TextFieldState(value) }
    val sent = remember { ArrayDeque<String>() }
    val currentValue by rememberUpdatedState(value)
    val currentOnChange by rememberUpdatedState(onValueChange)
    LaunchedEffect(value) {
        val echo = sent.indexOf(value)
        if (echo >= 0) {
            repeat(echo + 1) { sent.removeFirst() }
        } else if (state.text.toString() != value) {
            state.setTextAndPlaceCursorAtEnd(value)
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect {
            if (it != currentValue) {
                sent += it
                currentOnChange(it)
            }
        }
    }
    return state
}

/** Cuts a long text in the field already, so that it shows what is saved. */
fun cutAt(max: Int) = InputTransformation {
    val fits = cutText(asCharSequence().toString(), max).length
    if (fits < length) delete(fits, length)
}
