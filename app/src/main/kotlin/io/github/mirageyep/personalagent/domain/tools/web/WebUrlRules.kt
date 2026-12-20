package io.github.mirageyep.personalagent.domain.tools.web

import java.net.IDN
import java.net.URI
import java.net.URISyntaxException

/** Where an address points: the internet, this phone or its network, or nowhere a web page can be. */
enum class AddressClass { PUBLIC, LOCAL, NEVER }

/** Why an address is refused before anything is sent. */
enum class UrlRefusal { SCHEME, USER_INFO, INVALID, LOCAL }

sealed interface WebUrl {
    /** [url] is normalized: lower-case scheme and host, ASCII host, no fragment, no default port. */
    data class Ok(val url: String, val host: String, val https: Boolean, val local: Boolean) : WebUrl

    data class Refused(val reason: UrlRefusal) : WebUrl
}

/**
 * Which addresses `web_fetch` may open (PLAN §9.3.4). Separate from the provider `UrlPolicy`: providers on the LAN are
 * allowed on purpose, web pages on it are not. The same ranges are checked again on every DNS answer and when the
 * socket connects (`data/web`), so redirects, IP literals and DNS rebinding are covered.
 */
object WebUrlRules {
    const val MAX_URL_CHARS = 2_048
    private val LOCAL_SUFFIXES = listOf(".local", ".lan", ".home.arpa", ".internal")
    private val NUMERIC_LABEL = Regex("[0-9]+|0x[0-9a-f]*")

    fun check(raw: String, allowLocal: Boolean): WebUrl {
        val text = raw.trim().replace(" ", "%20")
        if (text.isEmpty() || text.length > MAX_URL_CHARS) return WebUrl.Refused(UrlRefusal.INVALID)
        val uri =
            try {
                URI(text)
            } catch (e: URISyntaxException) {
                return WebUrl.Refused(UrlRefusal.INVALID)
            }
        val scheme = uri.scheme?.lowercase() ?: return WebUrl.Refused(UrlRefusal.SCHEME)
        if (scheme != "http" && scheme != "https") return WebUrl.Refused(UrlRefusal.SCHEME)
        val authority = uri.rawAuthority ?: return WebUrl.Refused(UrlRefusal.INVALID)
        if ('@' in authority) return WebUrl.Refused(UrlRefusal.USER_INFO)
        val (rawHost, rawPort) = splitAuthority(authority) ?: return WebUrl.Refused(UrlRefusal.INVALID)
        val host = asciiHost(rawHost) ?: return WebUrl.Refused(UrlRefusal.INVALID)
        val port =
            rawPort?.let { p ->
                p.toIntOrNull()?.takeIf { it in 1..65_535 } ?: return WebUrl.Refused(UrlRefusal.INVALID)
            }
        val kind = classifyHost(host)
        if (kind == AddressClass.NEVER) return WebUrl.Refused(UrlRefusal.INVALID)
        if (kind == AddressClass.LOCAL && !allowLocal) return WebUrl.Refused(UrlRefusal.LOCAL)
        val https = scheme == "https"
        val defaultPort = if (https) 443 else 80
        val url =
            buildString {
                append(scheme).append("://")
                append(if (':' in host) "[$host]" else host)
                if (port != null && port != defaultPort) append(':').append(port)
                append(uri.rawPath?.ifEmpty { null } ?: "/")
                uri.rawQuery?.let { append('?').append(it) }
            }
        if (url.length > MAX_URL_CHARS) return WebUrl.Refused(UrlRefusal.INVALID)
        return WebUrl.Ok(url, host, https, kind == AddressClass.LOCAL)
    }

    private fun splitAuthority(authority: String): Pair<String, String?>? {
        if (authority.startsWith("[")) {
            val end = authority.indexOf(']')
            if (end < 0) return null
            val rest = authority.substring(end + 1)
            if (rest.isNotEmpty() && !rest.startsWith(":")) return null
            return authority.substring(1, end) to rest.removePrefix(":").ifEmpty { null }
        }
        val colon = authority.lastIndexOf(':')
        if (colon < 0) return authority to null
        return authority.substring(0, colon) to authority.substring(colon + 1).ifEmpty { null }
    }

    private fun asciiHost(raw: String): String? {
        val host = raw.lowercase().trimEnd('.')
        if (host.isEmpty() || '%' in host) return null
        if (':' in host) return host.takeIf { parseIpv6(it) != null }
        return try {
            IDN.toASCII(host).lowercase().takeIf { it.isNotEmpty() }
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /** For a host name or IP literal, as found in a URL (lower-case, ASCII, no brackets). */
    fun classifyHost(host: String): AddressClass {
        if (host.isEmpty()) return AddressClass.NEVER
        if (':' in host) return parseIpv6(host)?.let(::classifyBytes) ?: AddressClass.NEVER
        val labels = host.split('.').filter { it.isNotEmpty() }
        if (labels.isNotEmpty() && labels.all { NUMERIC_LABEL.matches(it) }) {
            // Only a plain dotted quad is an address; "2130706433", "0x7f.1" or "0177.0.0.1" may be read as one.
            return parseDottedQuad(host)?.let(::classifyBytes) ?: AddressClass.NEVER
        }
        return when {
            host == "localhost" || host.endsWith(".localhost") -> AddressClass.LOCAL
            '.' !in host -> AddressClass.LOCAL
            LOCAL_SUFFIXES.any { host.endsWith(it) } -> AddressClass.LOCAL
            else -> AddressClass.PUBLIC
        }
    }

    /** For a resolved address: 4 or 16 bytes. */
    fun classifyBytes(bytes: ByteArray): AddressClass {
        val u = bytes.map { it.toInt() and 0xff }
        return when (u.size) {
            4 -> classifyV4(u)
            16 -> classifyV6(u)
            else -> AddressClass.NEVER
        }
    }

    private fun classifyV4(o: List<Int>): AddressClass = when {
        o[0] == 0 -> AddressClass.NEVER

        // Multicast (224/4), reserved (240/4) and the broadcast address.
        o[0] >= 224 -> AddressClass.NEVER

        o[0] == 127 || o[0] == 10 -> AddressClass.LOCAL

        o[0] == 172 && o[1] in 16..31 -> AddressClass.LOCAL

        o[0] == 192 && o[1] == 168 -> AddressClass.LOCAL

        o[0] == 169 && o[1] == 254 -> AddressClass.LOCAL

        o[0] == 100 && o[1] in 64..127 -> AddressClass.LOCAL

        else -> AddressClass.PUBLIC
    }

    private fun classifyV6(u: List<Int>): AddressClass = when {
        u.all { it == 0 } -> AddressClass.NEVER

        u.subList(0, 15).all { it == 0 } && u[15] == 1 -> AddressClass.LOCAL

        u[0] == 0xff -> AddressClass.NEVER

        u[0] == 0xfe && (u[1] and 0xc0) == 0x80 -> AddressClass.LOCAL

        (u[0] and 0xfe) == 0xfc -> AddressClass.LOCAL

        // IPv4 inside IPv6 is judged by the IPv4 address: mapped, NAT64, 6to4 and the old compatible form.
        u.subList(0, 10).all { it == 0 } && u[10] == 0xff && u[11] == 0xff -> classifyV4(u.subList(12, 16))

        u[0] == 0x00 && u[1] == 0x64 && u[2] == 0xff && u[3] == 0x9b && u.subList(4, 12).all { it == 0 } ->
            classifyV4(u.subList(12, 16))

        u[0] == 0x20 && u[1] == 0x02 -> classifyV4(u.subList(2, 6))

        u.subList(0, 12).all { it == 0 } -> classifyV4(u.subList(12, 16))

        else -> AddressClass.PUBLIC
    }

    /** "1.2.3.4" only: four decimal parts, 0–255, no leading zeros. */
    fun parseDottedQuad(text: String): ByteArray? {
        val parts = text.split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        parts.forEachIndexed { i, p ->
            if (p.isEmpty() || p.length > 3 || p.any { !it.isDigit() } || (p.length > 1 && p[0] == '0')) return null
            val v = p.toInt()
            if (v > 255) return null
            bytes[i] = v.toByte()
        }
        return bytes
    }

    /** An IPv6 literal without brackets or zone, as 16 bytes; never resolves names. */
    fun parseIpv6(text: String): ByteArray? {
        if ('%' in text || text.isEmpty()) return null
        var s = text
        var tail: ByteArray? = null
        val lastColon = s.lastIndexOf(':')
        if (lastColon < 0) return null
        if ('.' in s.substring(lastColon + 1)) {
            tail = parseDottedQuad(s.substring(lastColon + 1)) ?: return null
            s = s.substring(0, lastColon + 1) + "0:0"
        }
        val compressed = s.indexOf("::")
        if (compressed != s.lastIndexOf("::")) return null
        val groups =
            if (compressed >= 0) {
                val head = s.substring(0, compressed).split(':').filter { it.isNotEmpty() }
                val rest = s.substring(compressed + 2).split(':').filter { it.isNotEmpty() }
                val missing = 8 - head.size - rest.size
                if (missing < 1) return null
                head + List(missing) { "0" } + rest
            } else {
                s.split(':')
            }
        if (groups.size != 8) return null
        val bytes = ByteArray(16)
        groups.forEachIndexed { i, g ->
            if (g.isEmpty() || g.length > 4) return null
            val v = g.toIntOrNull(16) ?: return null
            bytes[2 * i] = (v shr 8).toByte()
            bytes[2 * i + 1] = v.toByte()
        }
        tail?.copyInto(bytes, 12)
        return bytes
    }
}
