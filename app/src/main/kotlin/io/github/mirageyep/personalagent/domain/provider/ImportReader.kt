package io.github.mirageyep.personalagent.domain.provider

/** Reads whatever the user brings to the import page: a link or the contents of an export. */
object ImportReader {
    /** Nothing but an import link, so that it can be opened as one. */
    fun isLink(text: String): Boolean {
        val t = text.trim()
        return t.startsWith("${TransferCodec.SCHEME}:", ignoreCase = true) && t.none { it.isWhitespace() }
    }

    fun read(text: String): ImportResult {
        val t = text.trim()
        return when {
            t.isEmpty() -> ImportResult.Failed(ImportError.EMPTY)
            t.startsWith("${TransferCodec.SCHEME}:", ignoreCase = true) -> TransferCodec.fromDeepLink(t)
            else -> TransferCodec.parse(t)
        }
    }
}
