package io.github.mirageyep.personalagent.domain.search

import io.github.mirageyep.personalagent.domain.chat.ContextWindowPlanner
import io.github.mirageyep.personalagent.domain.threads.MarkdownText
import java.text.Normalizer

/** What a search compares (PLAN §9.6.3). The drawer, Notes, Memory and `search_notes` all use it. */
object SearchText {
    private val whitespace = Regex("\\s+")

    /** Longer words count with their beginning only. */
    private const val MAX_WORD = 40

    /** Latin letters without their accents, for U+00C0–024F and U+1E00–1EFF. */
    private val latin = plainLetters(0x00C0..0x024F)
    private val moreLatin = plainLetters(0x1E00..0x1EFF)

    private fun plainLetters(codes: IntRange) = CharArray(codes.count()) { i ->
        val c = (codes.first + i).toChar()
        Normalizer.normalize(c.toString(), Normalizer.Form.NFD).first()
    }

    /** What is compared and shown: without the signs of Markdown, in one line, letters composed (NFC). */
    fun plain(markdown: String): String =
        Normalizer.normalize(MarkdownText.strip(markdown).replace(whitespace, " ").trim(), Normalizer.Form.NFC)

    /** For comparing. As long as [plain], so a place in one is the same place in the other. */
    fun fold(plain: String): String = String(CharArray(plain.length) { fold(plain[it]) })

    private fun fold(c: Char): Char {
        val code = c.code
        val simple =
            when {
                code < 0x80 -> c
                code in 0x00C0..0x024F -> latin[code - 0x00C0]
                code in 0x1E00..0x1EFF -> moreLatin[code - 0x1E00]
                code in 0xFF01..0xFF5E -> (code - 0xFEE0).toChar()
                c == '’' || c == '‘' -> '\''
                Character.getType(c) == Character.SPACE_SEPARATOR.toInt() -> ' '
                else -> c
            }
        return Character.toLowerCase(simple)
    }

    /** Every word once, for the index. Chinese has no spaces, so all pairs of neighbors stand for its words. */
    fun terms(plain: String): Set<String> {
        val terms = LinkedHashSet<String>()
        forEachRun(fold(plain)) { run, cjk ->
            if (cjk) {
                for (i in 0..run.length - 2) terms += run.substring(i, i + 2)
                terms += run.takeLast(1)
            } else {
                terms += word(run)
            }
        }
        return terms
    }

    /** What the index is asked for a [part] of a query, for FTS4. Every text that has the part has all of these. */
    internal fun matchOf(part: String): List<String> {
        val runs = ArrayList<Pair<String, Boolean>>()
        var end = 0
        forEachRun(part) { run, cjk ->
            runs += run to cjk
            end = part.indexOf(run, end) + run.length
        }
        return runs.flatMapIndexed { i, (run, cjk) ->
            when {
                cjk && run.length > 1 -> (0..run.length - 2).map { "\"${run.substring(it, it + 2)}\"" }

                cjk -> listOf("\"$run*\"")

                // The last word may go on in the text.
                i == runs.lastIndex && end == part.length -> listOf("\"${word(run)}*\"")

                else -> listOf("\"${word(run)}\"")
            }
        }
    }

    private fun word(run: String) = if (run.codePointCount(0, run.length) <=
        MAX_WORD
    ) {
        run
    } else {
        run.substring(0, run.offsetByCodePoints(0, MAX_WORD))
    }

    /** A letter or digit of a script that puts spaces between its words. */
    internal fun isWordCharAt(text: String, index: Int): Boolean {
        val c = text[index]
        if (ContextWindowPlanner.isCjk(c)) return false
        val code =
            if (c.isLowSurrogate() && index > 0) text.codePointBefore(index + 1) else text.codePointAt(index)
        return Character.isLetterOrDigit(code)
    }

    private inline fun forEachRun(folded: String, action: (run: String, cjk: Boolean) -> Unit) {
        var from = 0
        while (from < folded.length) {
            val kind = kindAt(folded, from)
            var to = from + 1
            while (to < folded.length && kindAt(folded, to) == kind) to++
            if (kind != OTHER) action(folded.substring(from, to), kind == CJK)
            from = to
        }
    }

    private const val OTHER = 0
    private const val WORD = 1
    private const val CJK = 2

    private fun kindAt(text: String, index: Int): Int = when {
        isWordCharAt(text, index) -> WORD
        ContextWindowPlanner.isCjk(text[index]) && text[index].isLetterOrDigit() -> CJK
        else -> OTHER
    }
}
