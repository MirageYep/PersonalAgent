package io.github.mirageyep.personalagent.domain.tools.web

import io.github.mirageyep.personalagent.core.common.Clock

/**
 * The last pages `web_fetch` read, so reading on with an offset does not download again (PLAN §9.3.4). Offset 0 always
 * downloads. Keyed by the normalized requested address.
 */
class WebPageCache(private val clock: Clock) {
    private val entries = LinkedHashMap<String, Pair<Long, PageText>>(MAX_PAGES, 0.75f, true)

    @Synchronized
    fun get(url: String): PageText? {
        val (at, page) = entries[url] ?: return null
        if (clock.now() - at > TTL_MS) {
            entries.remove(url)
            return null
        }
        return page
    }

    @Synchronized
    fun put(url: String, page: PageText) {
        if (page.text.length > HtmlText.MAX_CHARS) return
        entries[url] = clock.now() to page
        while (entries.size > MAX_PAGES) entries.remove(entries.keys.first())
    }

    companion object {
        const val MAX_PAGES = 4
        const val TTL_MS = 15 * 60 * 1000L
    }
}
