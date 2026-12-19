package io.github.mirageyep.personalagent.domain.tools.web

/** A downloaded page as it came from the server. [bytes] is at most [WebPageFetcher.MAX_BYTES] long. */
class FetchedPage(
    val requestedUrl: String,
    val finalUrl: String,
    val status: Int,
    val contentType: String?,
    val bytes: ByteArray,
    /** More bytes followed; only the first [WebPageFetcher.MAX_BYTES] were read. */
    val truncated: Boolean,
    /** The content type is not readable, so the body was not read. */
    val bodySkipped: Boolean,
    val contentLength: Long?
)

enum class FetchFailure {
    DNS,
    BLOCKED_ADDRESS,
    LAN_PERMISSION,
    BLOCKED_REDIRECT,
    TOO_MANY_REDIRECTS,
    CONNECT,
    TIMEOUT,
    TLS
}

class WebFetchException(val failure: FetchFailure, val detail: String? = null) : Exception(detail ?: failure.name)

/** Downloads web pages through a client that never reaches local addresses unless [fetch] allows them. */
interface WebPageFetcher {
    /** [url] has passed [WebUrlRules]. Redirects are followed and checked again. Throws [WebFetchException]. */
    suspend fun fetch(url: String, allowLocal: Boolean): FetchedPage

    companion object {
        const val MAX_BYTES = 2 * 1024 * 1024
        const val MAX_REDIRECTS = 5
    }
}
