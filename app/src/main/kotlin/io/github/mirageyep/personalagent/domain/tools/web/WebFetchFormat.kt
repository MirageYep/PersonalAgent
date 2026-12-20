package io.github.mirageyep.personalagent.domain.tools.web

/** A page's readable text, ready to be sent in windows. */
data class PageText(
    val requestedUrl: String,
    val finalUrl: String,
    val title: String?,
    /** The media type, for example "text/html". */
    val mediaType: String?,
    val text: String,
    /** Only the first 2 MB were downloaded. */
    val truncated: Boolean
)

/** What `web_fetch` returns (PLAN §9.3.4): a header, the text in a `<web_page>` block, and notes. Never empty. */
object WebFetchFormat {
    const val WINDOW = 20_000
    private const val LINE_SEARCH = 1_000
    const val NO_TEXT = "(The page has no readable text. It may need JavaScript, which web_fetch does not run.)"

    /** The end of the window that starts at [offset]: at a line break near its end, never inside a surrogate pair. */
    fun windowEnd(text: String, offset: Int): Int {
        var end = minOf(text.length, offset + WINDOW)
        if (end < text.length) {
            val lineBreak = text.lastIndexOf('\n', end - 1)
            if (lineBreak >= end - LINE_SEARCH && lineBreak > offset) end = lineBreak + 1
            if (end < text.length && end > offset && text[end - 1].isHighSurrogate()) end--
        }
        return end
    }

    fun format(page: PageText, offset: Int): String {
        val text = page.text
        val end = windowEnd(text, offset)
        return buildString {
            append("URL: ").append(page.finalUrl).append('\n')
            if (page.requestedUrl != page.finalUrl) append("Requested: ").append(page.requestedUrl).append('\n')
            page.title?.let { append("Title: ").append(it).append('\n') }
            append("Characters ").append(offset).append('–').append(end).append(" of ").append(text.length)
            page.mediaType?.let { append(" (").append(it).append(')') }
            append('\n')
            append("<web_page>\n")
            if (text.isEmpty()) {
                append(
                    NO_TEXT
                )
            } else {
                append(text.substring(offset, end).replace("</web_page", "‹/web_page"))
            }
            append("\n</web_page>")
            if (end < text.length) append("\n[More text follows. Call web_fetch with offset=$end to read on.]")
            if (page.truncated) append("\n[The page is larger than 2 MB; only its first 2 MB were read.]")
        }
    }
}
