package io.github.mirageyep.personalagent.domain.tools.web

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.IllegalCharsetNameException
import java.nio.charset.UnsupportedCharsetException

/** What a response holds, by content type or by its first bytes. Only HTML and TEXT are read. */
enum class ContentKind { HTML, TEXT, PDF, BINARY }

/** Content types and character sets (PLAN §9.3.4). */
object WebText {
    private val GB18030: Charset = Charset.forName("GB18030")
    private val WINDOWS_1252: Charset = Charset.forName("windows-1252")
    private val META_CHARSET = Regex("""<meta[^>]*?charset\s*=\s*["']?\s*([a-z0-9_\-:.]+)""")
    private val XML_ENCODING = Regex("""^<\?xml[^>]*?encoding\s*=\s*["']([a-z0-9_\-:.]+)""")

    /** The media type without parameters, lower-case; null when missing. */
    fun mediaType(contentType: String?): String? =
        contentType?.substringBefore(';')?.trim()?.lowercase()?.ifEmpty { null }

    /** Null when the type says nothing useful (missing or octet-stream): the body is sniffed instead. */
    fun kindOf(contentType: String?): ContentKind? {
        val type = mediaType(contentType) ?: return null
        return when {
            type == "application/octet-stream" -> null

            type == "text/html" || type == "application/xhtml+xml" -> ContentKind.HTML

            type == "application/pdf" -> ContentKind.PDF

            type.startsWith("text/") || type == "application/json" || type.endsWith("+json") ||
                type == "application/xml" || type.endsWith("+xml") || type == "application/x-ndjson" -> ContentKind.TEXT

            else -> ContentKind.BINARY
        }
    }

    /** From the first bytes (the first 4 KiB are enough). */
    fun sniff(head: ByteArray): ContentKind {
        if (head.startsWith("%PDF-")) return ContentKind.PDF
        val start = String(head, 0, minOf(head.size, 1_024), Charsets.ISO_8859_1)
            .removePrefix("\u00EF\u00BB\u00BF").trimStart().lowercase()
        if (start.startsWith("<!doctype html") || start.startsWith("<html") || start.startsWith("<head") ||
            start.startsWith("<body") || start.startsWith("<!--")
        ) {
            return ContentKind.HTML
        }
        val sample = head.take(4_096)
        val control = sample.count { b ->
            val c = b.toInt() and 0xff
            c < 0x20 && c != 0x09 && c != 0x0a && c != 0x0d
        }
        return if (sample.any { it == 0.toByte() } ||
            control > sample.size / 10
        ) {
            ContentKind.BINARY
        } else {
            ContentKind.TEXT
        }
    }

    /** The `charset` parameter of a content type. */
    fun charsetParam(contentType: String?): String? = contentType?.split(';')?.drop(1)
        ?.map { it.trim() }?.firstOrNull { it.startsWith("charset=", ignoreCase = true) }
        ?.substringAfter('=')?.trim()?.trim('"', '\'')?.ifEmpty { null }

    /**
     * Decodes in this order: a byte order mark, the header's charset, for HTML a `<meta>` charset and for XML its
     * `encoding` in the first 2,048 bytes, UTF-8 if the bytes are valid UTF-8, then GB18030 when the app is in
     * Chinese, else windows-1252. Bad bytes are replaced. [truncated]: the body was cut at the size limit, so its last
     * character may be incomplete.
     */
    fun decode(
        bytes: ByteArray,
        contentType: String?,
        kind: ContentKind,
        chinese: Boolean,
        truncated: Boolean = false
    ): String {
        bom(bytes)?.let { (charset, skip) -> return String(bytes, skip, bytes.size - skip, charset) }
        val declared =
            charsetParam(contentType)
                ?: declaredInside(bytes, kind)
        declared?.let { return String(bytes, charsetFor(it)) }
        strictUtf8(bytes)?.let { return it }
        // A page cut at the size limit may end inside a character: up to three bytes are left out for the check.
        if (truncated) {
            for (cut in 1..minOf(3, bytes.size - 1)) strictUtf8(bytes.copyOf(bytes.size - cut))?.let { return it }
        }
        return String(bytes, if (chinese) GB18030 else WINDOWS_1252)
    }

    private fun declaredInside(bytes: ByteArray, kind: ContentKind): String? {
        val head = String(bytes, 0, minOf(bytes.size, 2_048), Charsets.ISO_8859_1).lowercase()
        return when (kind) {
            ContentKind.HTML -> META_CHARSET.find(head)?.groupValues?.get(1)
            else -> XML_ENCODING.find(head.trimStart())?.groupValues?.get(1)
        }
    }

    /** Labels as WHATWG maps them, for the ones that matter here; unknown or unsupported ones read as UTF-8. */
    fun charsetFor(label: String): Charset = when (label.trim().lowercase()) {
        "gb2312", "gbk", "x-gbk", "chinese", "csgb2312", "iso-ir-58", "gb18030" -> GB18030

        "latin1", "iso-8859-1", "iso8859-1", "l1", "ascii", "us-ascii", "cp1252", "windows-1252" -> WINDOWS_1252

        "utf8", "utf-8", "unicode-1-1-utf-8" -> Charsets.UTF_8

        else -> try {
            Charset.forName(label.trim())
        } catch (e: IllegalCharsetNameException) {
            Charsets.UTF_8
        } catch (e: UnsupportedCharsetException) {
            Charsets.UTF_8
        }
    }

    private fun bom(bytes: ByteArray): Pair<Charset, Int>? = when {
        bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() ->
            Charsets.UTF_8 to 3

        bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> Charsets.UTF_16BE to 2

        bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> Charsets.UTF_16LE to 2

        else -> null
    }

    private fun strictUtf8(bytes: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (e: CharacterCodingException) {
        null
    }

    private fun ByteArray.startsWith(prefix: String): Boolean =
        size >= prefix.length && prefix.indices.all { this[it] == prefix[it].code.toByte() }
}
