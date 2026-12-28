package io.github.mirageyep.personalagent.domain.search

import io.github.mirageyep.personalagent.domain.chat.ContextWindowPlanner
import java.text.Normalizer

/** What has to be in a text: all [parts], in any order. */
class SearchQuery private constructor(
    /** As [SearchText.fold] writes them. */
    val parts: List<String>,
    /** For FTS4. Null without a single letter or digit. */
    val match: String?,
    /** For `LIKE`: the longest piece as it was typed, without spaces and apostrophes. */
    val longest: String
) {
    /** Where a part stands in a text. */
    internal class Place(val part: Int, val range: IntRange)

    /** Four or more Chinese characters in a row: spaces between the words could find more. */
    val isLongRun: Boolean = parts.any { p -> p.length >= LONG_RUN && p.all { ContextWindowPlanner.isCjk(it) } }

    /**
     * Where the parts stand in [plain], in order and without overlaps. Null if one of them is missing. Without
     * [anywhere], a word counts only from its beginning.
     */
    fun find(plain: String, anywhere: Boolean = true): List<IntRange>? = places(plain, anywhere)?.let(::join)

    /** Where any of the parts stand, for a text that need not have all of them. */
    fun marks(plain: String): List<IntRange> {
        val folded = SearchText.fold(plain)
        return join(parts.indices.flatMap { placesOf(it, folded, anywhere = true) }.sortedBy { it.range.first })
    }

    internal fun places(plain: String, anywhere: Boolean): List<Place>? {
        val folded = SearchText.fold(plain)
        return parts.indices.flatMap { i -> placesOf(i, folded, anywhere).ifEmpty { return null } }
            .sortedBy { it.range.first }
    }

    private fun placesOf(index: Int, folded: String, anywhere: Boolean): List<Place> {
        val part = parts[index]
        val fromBeginning = !anywhere && SearchText.isWordCharAt(part, 0)
        val places = ArrayList<Place>()
        var at = folded.indexOf(part)
        while (at >= 0) {
            if (fromBeginning && at > 0 && SearchText.isWordCharAt(folded, at - 1)) {
                at = folded.indexOf(part, at + 1)
            } else {
                places += Place(index, at until at + part.length)
                at = folded.indexOf(part, at + part.length)
            }
        }
        return places
    }

    private fun join(places: List<Place>): List<IntRange> {
        val ranges = ArrayList<IntRange>()
        for (place in places) {
            val last = ranges.lastOrNull()
            if (last == null || place.range.first > last.last) {
                ranges += place.range
            } else if (place.range.last > last.last) {
                ranges[ranges.lastIndex] = last.first..place.range.last
            }
        }
        return ranges
    }

    companion object {
        private const val MAX_PARTS = 8
        private const val MAX_PART = 100
        private const val LONG_RUN = 4
        private const val QUOTES = "\"“”„＂"

        /** Null when there is nothing to look for. */
        fun of(typed: String): SearchQuery? {
            val pieces = split(Normalizer.normalize(typed, Normalizer.Form.NFC)).take(MAX_PARTS)
            val parts = pieces.map(SearchText::fold).distinct()
            if (parts.isEmpty()) return null
            val match = parts.flatMap(SearchText::matchOf).distinct().joinToString(" ").ifEmpty { null }
            val longest = pieces.flatMap { it.split(' ', '\'', '’', '‘') }.maxByOrNull { it.length }.orEmpty()
            return SearchQuery(parts, match, longest)
        }

        /** At spaces, but not between quotation marks. A missing second mark means: to the end. */
        private fun split(typed: String): List<String> {
            val pieces = ArrayList<String>()
            val piece = StringBuilder()
            var quoted = false

            fun end() {
                val text = piece.trim().let { if (it.length > MAX_PART) cut(it) else it }
                if (text.isNotEmpty()) pieces += text.toString()
                piece.clear()
            }
            for (c in typed) {
                when {
                    c in QUOTES -> {
                        end()
                        quoted = !quoted
                    }

                    !c.isWhitespace() -> piece.append(c)

                    !quoted -> end()

                    !piece.endsWith(' ') -> piece.append(' ')
                }
            }
            end()
            return pieces
        }

        /** Never through the middle of a character. */
        private fun cut(text: CharSequence): CharSequence =
            text.subSequence(0, if (text[MAX_PART - 1].isHighSurrogate()) MAX_PART - 1 else MAX_PART).trimEnd()
    }
}
