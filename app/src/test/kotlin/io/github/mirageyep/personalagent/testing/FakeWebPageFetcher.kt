package io.github.mirageyep.personalagent.testing

import io.github.mirageyep.personalagent.domain.tools.web.FetchedPage
import io.github.mirageyep.personalagent.domain.tools.web.WebPageFetcher

/** Answers from a map of pages; anything else is a 404. */
class FakeWebPageFetcher : WebPageFetcher {
    val fetched = mutableListOf<Pair<String, Boolean>>()
    val pages = HashMap<String, FetchedPage>()
    var failure: Exception? = null

    fun html(url: String, body: String, type: String = "text/html; charset=utf-8") {
        pages[url] = FetchedPage(url, url, 200, type, body.toByteArray(), false, false, null)
    }

    override suspend fun fetch(url: String, allowLocal: Boolean): FetchedPage {
        fetched += url to allowLocal
        failure?.let { throw it }
        return pages[url] ?: FetchedPage(url, url, 404, "text/html", ByteArray(0), false, false, null)
    }
}
