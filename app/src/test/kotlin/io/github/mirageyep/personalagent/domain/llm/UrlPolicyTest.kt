package io.github.mirageyep.personalagent.domain.llm

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

class UrlPolicyTest {
    @Test
    fun `host classification`() {
        val cases =
            mapOf(
                "localhost" to HostKind.LOOPBACK,
                "127.0.0.1" to HostKind.LOOPBACK,
                "127.8.9.1" to HostKind.LOOPBACK,
                "::1" to HostKind.LOOPBACK,
                "[::1]" to HostKind.LOOPBACK,
                "10.0.2.2" to HostKind.PRIVATE,
                "172.16.0.1" to HostKind.PRIVATE,
                "172.31.255.255" to HostKind.PRIVATE,
                "172.32.0.1" to HostKind.PUBLIC,
                "192.168.1.2" to HostKind.PRIVATE,
                "169.254.1.1" to HostKind.PRIVATE,
                "100.64.0.1" to HostKind.PRIVATE,
                "100.127.255.1" to HostKind.PRIVATE,
                "100.128.0.1" to HostKind.PUBLIC,
                "fd12:3456::1" to HostKind.PRIVATE,
                "fe80::1%wlan0" to HostKind.PRIVATE,
                "2001:db8::1" to HostKind.PUBLIC,
                "::ffff:192.168.0.1" to HostKind.PRIVATE,
                "nas.local" to HostKind.PRIVATE,
                "box.lan" to HostKind.PRIVATE,
                "router.home.arpa" to HostKind.PRIVATE,
                "svc.internal" to HostKind.PRIVATE,
                "pc.tail1234.ts.net" to HostKind.PRIVATE,
                "api.anthropic.com" to HostKind.PUBLIC,
                "8.8.8.8" to HostKind.PUBLIC,
                "999.1.1.1" to HostKind.PUBLIC,
                "localhost.evil.com" to HostKind.PUBLIC
            )
        cases.forEach { (host, kind) -> assertWithMessage(host).that(UrlPolicy.hostKind(host)).isEqualTo(kind) }
    }

    @Test
    fun `https is required for public hosts unless opted in`() {
        assertThat(UrlPolicy.check("https://api.openai.com/v1")).isInstanceOf(UrlCheck.Ok::class.java)
        assertThat(UrlPolicy.check("http://api.example.com/v1")).isEqualTo(UrlCheck.Rejected(UrlProblem.INSECURE_HTTP))
        assertThat(
            UrlPolicy.check("http://api.example.com/v1", allowInsecureHttp = true)
        ).isInstanceOf(UrlCheck.Ok::class.java)
        assertThat(UrlPolicy.check("http://192.168.1.2:11434/v1")).isInstanceOf(UrlCheck.Ok::class.java)
        assertThat(UrlPolicy.check("http://localhost:1234/v1")).isInstanceOf(UrlCheck.Ok::class.java)
    }

    @Test
    fun `invalid urls are rejected`() {
        assertThat(UrlPolicy.check("  ")).isEqualTo(UrlCheck.Rejected(UrlProblem.EMPTY))
        assertThat(UrlPolicy.check("api.openai.com/v1")).isEqualTo(UrlCheck.Rejected(UrlProblem.MALFORMED))
        assertThat(UrlPolicy.check("ftp://host/x")).isEqualTo(UrlCheck.Rejected(UrlProblem.UNSUPPORTED_SCHEME))
        assertThat(
            UrlPolicy.check("https://user:pass@host/v1")
        ).isEqualTo(UrlCheck.Rejected(UrlProblem.CREDENTIALS_IN_URL))
        assertThat(UrlPolicy.check("https://exa mple.com")).isEqualTo(UrlCheck.Rejected(UrlProblem.MALFORMED))
    }

    @Test
    fun `ok result is normalized`() {
        val ok = UrlPolicy.check(" https://API.example.com/v1/ ") as UrlCheck.Ok
        assertThat(ok.url).isEqualTo("https://API.example.com/v1")
        assertThat(ok.host).isEqualTo("api.example.com")
        assertThat(ok.isHttps).isTrue()
    }

    @Test
    fun `join avoids double slashes`() {
        assertThat(UrlPolicy.join("https://x/v1/", "/chat/completions")).isEqualTo("https://x/v1/chat/completions")
        assertThat(UrlPolicy.join("https://x/v1", "models")).isEqualTo("https://x/v1/models")
    }
}
