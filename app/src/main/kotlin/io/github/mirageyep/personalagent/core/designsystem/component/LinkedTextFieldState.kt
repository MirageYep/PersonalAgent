package io.github.mirageyep.personalagent.core.designsystem.component

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/**
 * A [TextFieldState] for a field whose text lives elsewhere, such as in a ViewModel.
 *
 * [value] usually comes back a little later than it was typed. Putting it into the field then would undo what was typed
 * in the meantime, so only values this field did not send itself are taken over.
 *
 * What [onValueChange] leaves out never comes back, and the field would go on showing it: use [cutAt] and [keepOnly].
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
    val link = remember { Link(value) }
    val currentValue by rememberUpdatedState(value)
    val currentOnChange by rememberUpdatedState(onValueChange)
    LaunchedEffect(value) {
        if (!link.cameBack(value) && state.text.toString() != value) {
            link.received(value)
            state.setTextAndPlaceCursorAtEnd(value)
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() to currentValue }.collectLatest {
            // Read again: the field may have taken over a change from elsewhere since.
            val text = state.text.toString()
            if (text != link.last) {
                link.sent(text)
                currentOnChange(text)
            }
            delay(SETTLED_MS)
            if (text == currentValue) link.onItsWay.clear()
        }
    }
    return state
}

/** What a field and its owner told each other. [last] is what both know, or will know soon. */
private class Link(last: String) {
    var last = last
        private set

    /** Sent and not back yet, oldest first. The owner may skip some: of many quick changes it shows only the newest. */
    val onItsWay = ArrayDeque<String>()

    fun sent(text: String) {
        last = text
        onItsWay += text
    }

    /** A change from elsewhere. What this field sent before counts no more; if it comes back after all, it is newer. */
    fun received(text: String) {
        last = text
        onItsWay.clear()
    }

    /** True for a text that this field sent. The ones before it were skipped. */
    fun cameBack(text: String): Boolean {
        val i = onItsWay.indexOf(text)
        repeat(i + 1) { onItsWay.removeFirst() }
        return i >= 0
    }
}

/**
 * Nothing takes this long to come back. What is still missing then was skipped, and has to be forgotten: the same text
 * may come later as a change from elsewhere.
 */
private const val SETTLED_MS = 1_000L

/** One line, or a field that starts with [lines] and grows. */
fun lineLimits(lines: Int): TextFieldLineLimits =
    if (lines == 1) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(minHeightInLines = lines)

/** Cuts a long text in the field already, so that it shows what is saved. */
fun cutAt(max: Int) = InputTransformation {
    val fits = cutText(asCharSequence().toString(), max).length
    if (fits < length) delete(fits, length)
}

/** Drops all other characters in the field already, so that it shows what is saved. */
fun keepOnly(allowed: (Char) -> Boolean) = InputTransformation {
    for (i in length - 1 downTo 0) if (!allowed(charAt(i))) delete(i, i + 1)
}
