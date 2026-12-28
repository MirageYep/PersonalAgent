package io.github.mirageyep.personalagent.domain.speech

import io.github.mirageyep.personalagent.domain.chat.ContextWindowPlanner

/** Puts what was heard into a text. */
object Dictation {
    /** [spoken] with the spaces that it needs between [before] and [after]. */
    fun join(before: String, spoken: String, after: String): String {
        val text = spoken.trim()
        if (text.isEmpty()) return ""
        val left = before.lastOrNull()
        val right = after.firstOrNull()
        val spaceBefore = left != null && !left.isWhitespace() && left !in OPENING && !touches(left, text.first())
        val spaceAfter = right != null && right.isLetterOrDigit() && !touches(text.last(), right)
        return (if (spaceBefore) " " else "") + text + (if (spaceAfter) " " else "")
    }

    /** Chinese has no spaces, and neither have its signs. */
    private fun touches(left: Char, right: Char) = isWide(left) || isWide(right)

    private fun isWide(c: Char) = ContextWindowPlanner.isCjk(c) || c.code in 0x3000..0x303F || c.code in 0xFF00..0xFFEF

    private const val OPENING = "([{<\"“‘«¿¡/@#"
}
