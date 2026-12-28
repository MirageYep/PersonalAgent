package io.github.mirageyep.personalagent.feature.checkins

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.placeCursorAtEnd

/**
 * Puts question number [question] of [questions] into a composer, quoted, below what is typed there. An earlier question
 * without an answer makes room for it. Returns whether nothing of the user's was there.
 */
fun TextFieldState.quoteCheckIn(questions: Array<String>, question: Int): Boolean {
    val quotes = questions.map { "> $it" }
    val typed = text.trim().toString()
    val unused = typed.isEmpty() || typed in quotes
    if (unused) clearText()
    edit {
        if (length > 0) append("\n\n")
        append(quotes[question] + "\n\n")
        placeCursorAtEnd()
    }
    return unused
}
