package io.github.mirageyep.personalagent.domain.threads

import io.github.mirageyep.personalagent.domain.search.SearchQuery
import io.github.mirageyep.personalagent.domain.search.SearchText

/** Short, single-line excerpts of messages for lists and search results. */
object Snippets {
    private const val BEFORE = 30
    private const val LENGTH = 140

    /** [matches] are the places to mark. */
    data class Excerpt(val text: String, val matches: List<IntRange>)

    /** Of all parts of the text that begin at a match, the one with the most different words of [query]. */
    fun around(markdown: String, query: SearchQuery): Excerpt {
        val text = plain(markdown)
        val anywhere = query.places(text, anywhere = false) == null
        val places = query.places(text, anywhere) ?: return Excerpt(cut(text, 0), emptyList())
        var from = 0
        var most = 0
        places.forEachIndexed { i, first ->
            val start = startBefore(text, first.range.first)
            val words = HashSet<Int>()
            var next = i
            while (next < places.size && places[next].range.last < start + LENGTH) words += places[next++].part
            if (words.size > most) {
                most = words.size
                from = start
            }
        }
        val prefix = if (from > 0) "…" else ""
        val excerpt = prefix + cut(text, from)
        // Not on the "…" at the end.
        val last = if (text.length - from > LENGTH) excerpt.length - 2 else excerpt.lastIndex
        val matches =
            query.find(text, anywhere).orEmpty()
                .map { it.first - from + prefix.length..minOf(it.last - from + prefix.length, last) }
                .filter { it.first >= prefix.length && !it.isEmpty() }
        return Excerpt(excerpt, matches)
    }

    /** One line without the most common Markdown markers. */
    fun plain(markdown: String): String = SearchText.plain(markdown)

    /** Starts at a word, unless there is no space nearby (Chinese, Japanese). */
    private fun startBefore(text: String, at: Int): Int {
        if (at <= BEFORE) return 0
        val space = text.indexOf(' ', at - BEFORE)
        return if (space in 0 until at) space + 1 else at - BEFORE
    }

    private fun cut(text: String, from: Int): String =
        if (text.length - from <= LENGTH) text.substring(from) else text.substring(from, from + LENGTH).trimEnd() + "…"
}

/** Turns Markdown into readable plain text. Good enough for copying and previews; it is not a full parser. */
object MarkdownText {
    private val fencedBlock = Regex("(?ms)^ {0,3}(`{3,}|~{3,})[^\\n]*\\n(.*?)^ {0,3}\\1[^\\n]*$")
    private val openFence = Regex("(?m)^ {0,3}(`{3,}|~{3,})[^\\n]*\\n?")
    private val code = Regex("(`+)([^\\n]+?)\\1")
    private val image = Regex("!\\[([^\\]]*)]\\([^)]*\\)")
    private val link = Regex("\\[([^\\]]+)]\\(([^)\\s]*)[^)]*\\)")
    private val lineMarker = Regex("(?m)^ {0,3}(#{1,6} +|> ?)")
    private val rule = Regex("(?m)^ {0,3}(-( *-){2,}|\\*( *\\*){2,}|_( *_){2,}) *$\\n?")
    private val tableRule = Regex("(?m)^ *\\|? *:?-{3,}:? *(\\| *:?-{3,}:? *)+\\|? *$\\n?")
    private val bold = Regex("(\\*\\*|__)(?=\\S)(.+?)(?<=\\S)\\1")
    private val italic = Regex("(?<![\\w*])([*_])(?=\\S)([^*_\\n]+?)(?<=\\S)\\1(?![\\w*])")
    private val strike = Regex("~~(.+?)~~")
    private val held = Regex("\u0000(\\d+)\u0000")

    fun strip(markdown: String): String {
        // Code is set aside first, so that the other rules cannot change it.
        val kept = ArrayList<String>()
        fun hold(s: String): String {
            kept += s
            return "\u0000${kept.lastIndex}\u0000"
        }
        val text =
            markdown
                .replace(fencedBlock) { hold(it.groupValues[2].trimEnd()) }
                .replace(openFence, "")
                .replace(code) { hold(it.groupValues[2].trim()) }
                .replace(image, "$1")
                .replace(link) { m ->
                    val (label, url) = m.destructured
                    if (label == url || url.isEmpty()) label else "$label ($url)"
                }
                .replace(rule, "")
                .replace(tableRule, "")
                .replace(lineMarker, "")
                .replace(bold, "$2")
                .replace(strike, "$1")
                .replace(italic, "$2")
        return held.replace(text) { kept[it.groupValues[1].toInt()] }.trim()
    }
}
