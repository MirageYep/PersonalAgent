package io.github.mirageyep.personalagent.domain.speech

import io.github.mirageyep.personalagent.domain.chat.ContextWindowPlanner
import io.github.mirageyep.personalagent.domain.threads.MarkdownText

/** A piece to read. [language] is null when the letters do not tell. */
data class Spoken(val text: String, val language: String?)

/** What a person would read of an answer (PLAN §9.6.4). */
object SpokenText {
    private const val MAX = 400

    private val spaces = Regex("\\s+")
    private val block = Regex("(?ms)^ {0,3}(`{3,}|~{3,})[^\\n]*\\n.*?(?:^ {0,3}\\1[^\\n]*$|\\z)")
    private val image = Regex("!\\[([^\\]]*)]\\([^)]*\\)")
    private val link = Regex("\\[([^\\]]+)]\\([^)]*\\)")
    private val address = Regex("<?https?://(?:www\\.)?([^\\s/?#)>\\]]+)[^\\s)>\\]，。；、]*>?")
    private val tableRule = Regex("^[ |:-]*-{3,}[ |:-]*$")
    private val listMark = Regex("^\\s*(?:[-*+]|\\d{1,3}[.)])\\s+(?:\\[[ xX]]\\s+)?")
    private val sentence = Regex("(?<=[.!?…])[\"”’)]*\\s+|(?<=[。！？])(?![。！？”’」』）])|(?<=[。！？][”’」』）])")
    private val beforeSign = Regex(" +(?=[.,;:!?](?:\\s|$))")
    private val rest = Regex("[,;:，；：、]\\s*|\\s+")

    /** Sentence by sentence, at most 400 characters each. [codeWord] stands for a block of code. */
    fun pieces(markdown: String, codeWord: String): List<Spoken> {
        val text =
            markdown
                .replace(block, "\n\n$codeWord\n\n")
                .replace(image, "$1")
                .replace(link) { m ->
                    // A number or a sign is the mark of a source.
                    m.groupValues[1].takeIf { label -> label.any(Char::isLetter) }.orEmpty()
                }
                .replace(address, "$1")
        return paragraphs(text).flatMap { p ->
            val language = languageOf(p)
            sentences(p).map { Spoken(it, language) }
        }
    }

    private fun paragraphs(text: String): List<String> {
        val paragraphs = ArrayList<String>()
        val open = StringBuilder()

        fun end() {
            val plain = MarkdownText.strip(open.toString()).replace(spaces, " ").replace(beforeSign, "").trim()
            if (plain.any(Char::isLetterOrDigit)) paragraphs += plain
            open.clear()
        }
        for (line in text.lines()) {
            val trimmed = line.trim()
            when {
                trimmed.isEmpty() || tableRule.matches(trimmed) -> end()

                trimmed.startsWith("|") -> {
                    end()
                    val cells = trimmed.trim('|').split('|').map(String::trim).filter(String::isNotEmpty)
                    open.append(cells.joinToString(", "))
                    end()
                }

                trimmed.startsWith("#") -> {
                    end()
                    open.append(line)
                    end()
                }

                else -> {
                    if (listMark.containsMatchIn(line)) end()
                    open.append(line.replace(listMark, "")).append('\n')
                }
            }
        }
        end()
        return paragraphs
    }

    private fun sentences(paragraph: String): List<String> =
        paragraph.split(sentence).map(String::trim).filter { it.any(Char::isLetterOrDigit) }.flatMap(::short)

    /** Cuts at a comma or a space, and never through a character. */
    private fun short(sentence: String): List<String> {
        val parts = ArrayList<String>()
        var left = sentence
        while (left.length > MAX) {
            val at = rest.findAll(left.substring(0, MAX)).lastOrNull()?.range?.last?.plus(1)?.takeIf { it > MAX / 4 }
            val end = at ?: if (left[MAX - 1].isHighSurrogate()) MAX - 1 else MAX
            parts += left.substring(0, end).trim()
            left = left.substring(end)
        }
        if (left.isNotBlank()) parts += left.trim()
        return parts
    }

    private fun languageOf(text: String): String? {
        val letters = text.filter(Char::isLetter)
        return when {
            letters.any { it.code in 0x3040..0x30FF } -> "ja"
            letters.any { it.code in 0xAC00..0xD7AF } -> "ko"
            letters.isNotEmpty() && letters.count(ContextWindowPlanner::isCjk) * 5 >= letters.length -> "zh"
            else -> null
        }
    }
}
