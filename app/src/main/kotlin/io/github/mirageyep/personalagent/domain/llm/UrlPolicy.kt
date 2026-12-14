package io.github.mirageyep.personalagent.domain.llm

import java.net.URI
import java.net.URISyntaxException

enum class HostKind { LOOPBACK, PRIVATE, PUBLIC }

enum class UrlProblem { EMPTY, MALFORMED, UNSUPPORTED_SCHEME, CREDENTIALS_IN_URL, INSECURE_HTTP }

sealed interface UrlCheck {
    data class Ok(val url: String, val host: String, val hostKind: HostKind, val isHttps: Boolean) : UrlCheck

    data class Rejected(val problem: UrlProblem) : UrlCheck
}

/**
 * Cleartext policy (PLAN §3.5). Android's network security config cannot express IP ranges, so cleartext is
 * allowed there and enforced here: HTTPS is required unless the host is loopback or private/LAN, or the provider
 * opted into insecure HTTP.
 */
object UrlPolicy {
    private val LAN_SUFFIXES = listOf(".local", ".lan", ".home.arpa", ".internal", ".ts.net")

    fun check(baseUrl: String, allowInsecureHttp: Boolean = false): UrlCheck {
        val trimmed = baseUrl.trim()
        if (trimmed.isEmpty()) return UrlCheck.Rejected(UrlProblem.EMPTY)
        val uri =
            try {
                URI(trimmed)
            } catch (e: URISyntaxException) {
                return UrlCheck.Rejected(UrlProblem.MALFORMED)
            }
        val scheme = uri.scheme?.lowercase() ?: return UrlCheck.Rejected(UrlProblem.MALFORMED)
        if (scheme != "http" && scheme != "https") return UrlCheck.Rejected(UrlProblem.UNSUPPORTED_SCHEME)
        if (uri.rawUserInfo != null) return UrlCheck.Rejected(UrlProblem.CREDENTIALS_IN_URL)
        val host = uri.host?.removePrefix("[")?.removeSuffix("]")?.lowercase()
        if (host.isNullOrEmpty()) return UrlCheck.Rejected(UrlProblem.MALFORMED)
        val kind = hostKind(host)
        val https = scheme == "https"
        if (!https && kind == HostKind.PUBLIC && !allowInsecureHttp) return UrlCheck.Rejected(UrlProblem.INSECURE_HTTP)
        return UrlCheck.Ok(trimmed.trimEnd('/'), host, kind, https)
    }

    fun hostKind(rawHost: String): HostKind {
        val host = rawHost.trim().removePrefix("[").removeSuffix("]").lowercase().trimEnd('.')
        if (host == "localhost" || host.endsWith(".localhost")) return HostKind.LOOPBACK
        ipv4(host)?.let { return ipv4Kind(it) }
        if (host.contains(':')) return ipv6Kind(host)
        return if (LAN_SUFFIXES.any { host.endsWith(it) }) HostKind.PRIVATE else HostKind.PUBLIC
    }

    /** `base` without trailing slashes + `path` with exactly one leading slash. */
    fun join(base: String, path: String): String = base.trim().trimEnd('/') + "/" + path.trimStart('/')

    private fun ipv4(host: String): IntArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val octets = parts.map { p ->
            p.toIntOrNull()?.takeIf { p.isNotEmpty() && p.length <= 3 && it in 0..255 }
                ?: return null
        }
        return octets.toIntArray()
    }

    private fun ipv4Kind(o: IntArray): HostKind = when {
        o[0] == 127 -> HostKind.LOOPBACK

        o[0] == 10 -> HostKind.PRIVATE

        o[0] == 172 && o[1] in 16..31 -> HostKind.PRIVATE

        o[0] == 192 && o[1] == 168 -> HostKind.PRIVATE

        o[0] == 169 && o[1] == 254 -> HostKind.PRIVATE

        o[0] == 100 && o[1] in 64..127 -> HostKind.PRIVATE

        // CGNAT, Tailscale
        else -> HostKind.PUBLIC
    }

    private fun ipv6Kind(host: String): HostKind {
        val h = host.substringBefore('%')
        if (h == "::1") return HostKind.LOOPBACK
        if (h.startsWith("::ffff:")) ipv4(h.removePrefix("::ffff:"))?.let { return ipv4Kind(it) }
        val first = h.substringBefore(':').padStart(4, '0')
        val value = first.toIntOrNull(16) ?: return HostKind.PUBLIC
        return when {
            value and 0xFE00 == 0xFC00 -> HostKind.PRIVATE

            // fc00::/7 unique local
            value and 0xFFC0 == 0xFE80 -> HostKind.PRIVATE

            // fe80::/10 link local
            else -> HostKind.PUBLIC
        }
    }
}

/** Android 17 local-network permission gate (PLAN §3.5). */
fun interface LanAccess {
    /** True when a connection to [host] would be blocked until the user grants local network access. */
    fun isBlocked(host: String): Boolean
}
