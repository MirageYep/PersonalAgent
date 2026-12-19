package io.github.mirageyep.personalagent.domain.tools.web

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class WebUrlRulesTest {
    private fun ok(url: String, allowLocal: Boolean = false) = WebUrlRules.check(url, allowLocal) as WebUrl.Ok

    private fun refused(url: String, allowLocal: Boolean = false) =
        (WebUrlRules.check(url, allowLocal) as WebUrl.Refused).reason

    @Test
    fun `addresses are normalized`() {
        assertThat(ok("  HTTPS://Example.COM/A/b?x=1#top ").url).isEqualTo("https://example.com/A/b?x=1")
        assertThat(ok("https://example.com").url).isEqualTo("https://example.com/")
        assertThat(ok("https://example.com:443/x").url).isEqualTo("https://example.com/x")
        assertThat(ok("http://example.com:8080/x").url).isEqualTo("http://example.com:8080/x")
        assertThat(ok("https://bücher.example/").host).isEqualTo("xn--bcher-kva.example")
        assertThat(ok("https://example.com/a b").url).isEqualTo("https://example.com/a%20b")
        val plain = ok("http://example.com/")
        assertThat(plain.https to plain.local).isEqualTo(false to false)
    }

    @Test
    fun `other schemes, credentials and broken addresses are refused`() {
        assertThat(refused("ftp://example.com/")).isEqualTo(UrlRefusal.SCHEME)
        assertThat(refused("file:///etc/passwd")).isEqualTo(UrlRefusal.SCHEME)
        assertThat(refused("example.com/page")).isEqualTo(UrlRefusal.SCHEME)
        assertThat(refused("https://user:pw@example.com/")).isEqualTo(UrlRefusal.USER_INFO)
        assertThat(refused("https://")).isEqualTo(UrlRefusal.INVALID)
        assertThat(refused("https://example.com:0/")).isEqualTo(UrlRefusal.INVALID)
        assertThat(refused("https://example.com:70000/")).isEqualTo(UrlRefusal.INVALID)
        assertThat(refused("https://example.com/" + "a".repeat(2_100))).isEqualTo(UrlRefusal.INVALID)
        assertThat(refused("https://exa%6dple.com/")).isEqualTo(UrlRefusal.INVALID)
    }

    @Test
    fun `local names and addresses are refused unless allowed`() {
        val local =
            listOf(
                "http://localhost:8080/", "http://app.localhost/", "http://router/", "http://nas.local/",
                "http://pi.lan/", "http://x.home.arpa/", "http://svc.internal/", "http://127.0.0.1/",
                "http://10.1.2.3/", "http://172.16.0.1/", "http://172.31.255.255/", "http://192.168.1.2:11434/",
                "http://169.254.169.254/latest/meta-data/", "http://100.64.0.1/", "http://[::1]/", "http://[fe80::1]/",
                "http://[fd12:3456::1]/", "http://[::ffff:192.168.1.1]/", "http://[64:ff9b::a00:1]/",
                "http://[2002:c0a8:101::1]/"
            )
        for (url in local) {
            assertThat(refused(url)).isEqualTo(UrlRefusal.LOCAL)
            assertThat(ok(url, allowLocal = true).local).isTrue()
        }
        assertThat(ok("http://172.32.0.1/").local).isFalse()
        assertThat(ok("http://[2001:db8::1]/").local).isFalse()
        assertThat(ok("http://8.8.8.8/").local).isFalse()
        assertThat(ok("http://[::ffff:8.8.8.8]/").local).isFalse()
    }

    @Test
    fun `addresses no page can have are always refused`() {
        val never =
            listOf(
                "http://0.0.0.0/", "http://0.1.2.3/", "http://224.0.0.1/", "http://239.255.255.250/",
                "http://240.0.0.1/", "http://255.255.255.255/", "http://[::]/", "http://[ff02::1]/",
                // Numbers that resolvers may read as addresses.
                "http://2130706433/", "http://0x7f.1/", "http://0177.0.0.1/", "http://127.1/", "http://1.2.3.4.5/"
            )
        for (url in never) assertThat(refused(url, allowLocal = true)).isEqualTo(UrlRefusal.INVALID)
    }

    @Test
    fun `resolved addresses use the same ranges`() {
        fun v4(vararg b: Int) = WebUrlRules.classifyBytes(ByteArray(4) { b[it].toByte() })
        assertThat(v4(93, 184, 216, 34)).isEqualTo(AddressClass.PUBLIC)
        assertThat(v4(192, 168, 0, 1)).isEqualTo(AddressClass.LOCAL)
        assertThat(v4(0, 0, 0, 0)).isEqualTo(AddressClass.NEVER)
        assertThat(WebUrlRules.classifyBytes(WebUrlRules.parseIpv6("::ffff:127.0.0.1")!!)).isEqualTo(AddressClass.LOCAL)
        assertThat(WebUrlRules.parseIpv6("1:2:3:4:5:6:7:8:9")).isNull()
        assertThat(WebUrlRules.parseIpv6("1::2::3")).isNull()
        assertThat(WebUrlRules.parseIpv6("fe80::1%eth0")).isNull()
        assertThat(WebUrlRules.classifyHost("example.com")).isEqualTo(AddressClass.PUBLIC)
        assertThat(WebUrlRules.classifyHost("1e100.net")).isEqualTo(AddressClass.PUBLIC)
    }
}
