package io.github.mirageyep.personalagent.data.web

import com.google.common.truth.Truth.assertThat
import com.sun.net.httpserver.HttpServer
import io.github.mirageyep.personalagent.domain.llm.LanAccess
import io.github.mirageyep.personalagent.domain.tools.web.FetchFailure
import io.github.mirageyep.personalagent.domain.tools.web.WebFetchException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

/** The real OkHttp client against a server on this machine: local addresses are refused before anything is sent. */
class WebGuardIntegrationTest {
    private lateinit var server: HttpServer
    private val hits = AtomicInteger()
    private val noLanBlock = LanAccess { false }

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/page") { ex ->
            hits.incrementAndGet()
            val body = "<html><body><p>local page</p></body></html>".toByteArray()
            ex.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
    }

    @After
    fun stop() = server.stop(0)

    private val url get() = "http://127.0.0.1:${server.address.port}/page"

    @Test
    fun `strict mode refuses a local address before any byte is sent`() = runBlocking {
        val fetcher = OkHttpWebPageFetcher(noLanBlock, "test", debugLogging = false)
        val e = runCatching { fetcher.fetch(url, allowLocal = false) }.exceptionOrNull() as WebFetchException
        assertThat(e.failure).isEqualTo(FetchFailure.BLOCKED_ADDRESS)
        assertThat(hits.get()).isEqualTo(0)
    }

    @Test
    fun `with local addresses allowed the same page is read`() = runBlocking {
        val fetcher = OkHttpWebPageFetcher(noLanBlock, "test", debugLogging = false)
        val page = fetcher.fetch(url, allowLocal = true)
        assertThat(page.status).isEqualTo(200)
        assertThat(String(page.bytes)).contains("local page")
        assertThat(hits.get()).isEqualTo(1)
    }

    /**
     * Android cuts a background app's sockets (API 36's APP_BACKGROUND firewall chain). Without retries, a pooled
     * connection that died meanwhile would fail the next fetch, so no connection is kept between fetches.
     */
    @Test
    fun `a connection the server dropped after a fetch is not reused`() = runBlocking {
        val connections = AtomicInteger()
        val dropping = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val serving = thread(isDaemon = true) {
            while (!dropping.isClosed) {
                val socket = runCatching { dropping.accept() }.getOrNull() ?: break
                connections.incrementAndGet()
                socket.use {
                    val reader = it.getInputStream().bufferedReader()
                    while (reader.readLine()?.isNotEmpty() == true) Unit
                    val body = "<html><body><p>dropped later</p></body></html>"
                    // A keep-alive response; then the connection goes away without a word.
                    it.getOutputStream().write(
                        ("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: ${body.length}\r\n\r\n$body")
                            .toByteArray()
                    )
                    it.getOutputStream().flush()
                }
            }
        }
        try {
            val fetcher = OkHttpWebPageFetcher(noLanBlock, "test", debugLogging = false)
            val page = "http://127.0.0.1:${dropping.localPort}/page"
            assertThat(String(fetcher.fetch(page, allowLocal = true).bytes)).contains("dropped later")
            Thread.sleep(200)
            assertThat(String(fetcher.fetch(page, allowLocal = true).bytes)).contains("dropped later")
            assertThat(connections.get()).isEqualTo(2)
        } finally {
            dropping.close()
            serving.join(1_000)
        }
    }

    @Test
    fun `dns answers keep public addresses and refuse local ones`() {
        fun dns(vararg ips: String) = Dns { ips.map { InetAddress.getByName(it) } }
        val proxies = ProxyTracker { null }
        val mixed = GuardedDns(false, noLanBlock, proxies, dns("10.0.0.1", "93.184.216.34"))
        assertThat(mixed.lookup("example.com").map { it.hostAddress }).containsExactly("93.184.216.34")
        val local = GuardedDns(false, noLanBlock, proxies, dns("192.168.1.5"))
        assertThrows(BlockedAddressException::class.java) { local.lookup("rebind.example") }
        val allowed = GuardedDns(true, noLanBlock, proxies, dns("192.168.1.5"))
        assertThat(allowed.lookup("nas.example").map { it.hostAddress }).containsExactly("192.168.1.5")
        val lanBlocked = GuardedDns(true, { true }, proxies, dns("192.168.1.5"))
        assertThat(runCatching { lanBlocked.lookup("nas.example") }.exceptionOrNull())
            .isInstanceOf(BlockedAddressException::class.java)
        assertThat((runCatching { lanBlocked.lookup("nas.example") }.exceptionOrNull() as BlockedAddressException).lan)
            .isTrue()
        val never = GuardedDns(true, noLanBlock, proxies, dns("0.0.0.0"))
        assertThrows(BlockedAddressException::class.java) { never.lookup("zero.example") }
    }

    @Test
    fun `sockets check the address when they connect, except for the proxy Android chose`() {
        val proxies = ProxyTracker { null }
        val strict = GuardedSocketFactory(false, noLanBlock, proxies)
        assertThrows(BlockedAddressException::class.java) {
            strict.createSocket().connect(InetSocketAddress("127.0.0.1", server.address.port), 1_000)
        }
        proxies.hosts += "127.0.0.1"
        strict.createSocket().use { it.connect(InetSocketAddress("127.0.0.1", server.address.port), 1_000) }
    }
}
