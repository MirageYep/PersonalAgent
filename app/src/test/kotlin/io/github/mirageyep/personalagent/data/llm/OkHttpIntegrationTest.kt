package io.github.mirageyep.personalagent.data.llm

import com.google.common.truth.Truth.assertThat
import com.sun.net.httpserver.HttpServer
import io.github.mirageyep.personalagent.data.llm.anthropic.AnthropicAdapter
import io.github.mirageyep.personalagent.domain.llm.ChatRequest
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.LlmMessage
import io.github.mirageyep.personalagent.domain.llm.NetKind
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.model.ProviderOptions
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test

/** Real OkHttp engine against a local server: chunked SSE, idle timeout, and socket close on cancel. */
class OkHttpIntegrationTest {
    private lateinit var server: HttpServer
    private val clientGone = CountDownLatch(1)
    private val client = HttpClientFactory.create(debugLogging = false)
    private val head = LlmTestSupport.fixture("anthropic_text.sse").substringBefore("event: content_block_start")

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/fast/v1/messages") { ex ->
            ex.responseHeaders.add("Content-Type", "text/event-stream")
            ex.sendResponseHeaders(200, 0)
            ex.responseBody.use { out ->
                // Odd-sized chunks with flushes so lines straddle TCP writes.
                LlmTestSupport.fixture("anthropic_text.sse").toByteArray().toList().chunked(37).forEach {
                    out.write(it.toByteArray())
                    out.flush()
                    Thread.sleep(2)
                }
            }
        }
        stallContext("stall", keepAlive = false)
        stallContext("stall-keepalive", keepAlive = true)
        server.start()
    }

    /** Sends the stream head, then stays open; with [keepAlive] it writes comments so a hang-up surfaces. */
    private fun stallContext(path: String, keepAlive: Boolean) {
        server.createContext("/$path/v1/messages") { ex ->
            ex.responseHeaders.add("Content-Type", "text/event-stream")
            ex.sendResponseHeaders(200, 0)
            try {
                ex.responseBody.write(head.toByteArray())
                ex.responseBody.flush()
                repeat(200) {
                    Thread.sleep(50)
                    if (keepAlive) {
                        ex.responseBody.write(": ping\n\n".toByteArray())
                        ex.responseBody.flush()
                    }
                }
            } catch (e: IOException) {
                clientGone.countDown()
            } finally {
                runCatching { ex.close() }
            }
        }
    }

    @After
    fun stop() {
        server.stop(0)
        client.close()
    }

    private fun target(path: String, idleSec: Int = 300) = LlmTestSupport.target(
        LlmTestSupport.provider(
            baseUrl = "http://127.0.0.1:${server.address.port}/$path",
            options = ProviderOptions(streamIdleTimeoutSec = idleSec)
        )
    )

    private val request = ChatRequest("claude-sonnet-5-5", null, listOf(LlmMessage.user("Hi")), 100)

    @Test
    fun `streams chunked sse over a real socket`() = runBlocking {
        val events = AnthropicAdapter(client).stream(target("fast"), request).toList()
        assertThat(
            events.filterIsInstance<StreamEvent.TextDelta>().joinToString("") {
                it.text
            }
        ).isEqualTo("Hello there!")
        assertThat((events.last() as StreamEvent.Completed).stopReason).isEqualTo(StopReason.END_TURN)
    }

    @Test
    fun `silent stream hits the idle timeout`() = runBlocking {
        val error = runCatching {
            AnthropicAdapter(client).stream(target("stall", idleSec = 1), request).toList()
        }.exceptionOrNull()
        assertThat(error).isNotNull()
        assertThat(ErrorMapper.fromThrowable(error!!, lanHost = false)).isInstanceOf(LlmError.Timeout::class.java)
    }

    @Test
    fun `a connection that breaks off mid-reply is lost, not unreachable`() {
        // Reset as when Android cuts a background app's network, or just closed.
        for (reset in listOf(true, false)) {
            val error = ErrorMapper.fromThrowable(breakOff(reset), lanHost = false)
            assertThat((error as LlmError.Network).kind).isEqualTo(NetKind.RESET)
            assertThat(error.code).isEqualTo("connection_lost")
        }
    }

    /** Answers with the head of a stream over a plain socket, then drops the connection. */
    private fun breakOff(reset: Boolean): Throwable =
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { socket ->
            val answer =
                thread {
                    socket.accept().use {
                        val request = it.getInputStream().bufferedReader()
                        while (request.readLine().isNotEmpty()) Unit
                        val chunk = "${head.toByteArray().size.toString(16)}\r\n$head\r\n"
                        val type = "Content-Type: text/event-stream\r\nTransfer-Encoding: chunked"
                        it.getOutputStream().write("HTTP/1.1 200 OK\r\n$type\r\n\r\n$chunk".toByteArray())
                        it.getOutputStream().flush()
                        // Time to be read: a reset discards what still waits in the socket.
                        Thread.sleep(200)
                        if (reset) it.setSoLinger(true, 0)
                    }
                }
            val provider = LlmTestSupport.provider(baseUrl = "http://127.0.0.1:${socket.localPort}")
            val received = Collections.synchronizedList(ArrayList<StreamEvent>())
            val error = runCatching {
                runBlocking {
                    AnthropicAdapter(client).stream(LlmTestSupport.target(provider), request).collect { received += it }
                }
            }.exceptionOrNull()
            answer.join()
            assertThat(received).isNotEmpty()
            checkNotNull(error)
        }

    @Test
    fun `cancelling the collector closes the socket`() = runBlocking {
        val received = Collections.synchronizedList(ArrayList<StreamEvent>())
        val job =
            launch(Dispatchers.IO) {
                AnthropicAdapter(client).stream(target("stall-keepalive"), request).collect { received += it }
            }
        withTimeout(5_000) { while (received.isEmpty()) delay(10) }
        withTimeout(5_000) { job.cancelAndJoin() }
        assertThat(received.first()).isInstanceOf(StreamEvent.Started::class.java)
        // The server keeps writing keep-alive comments; a closed socket makes its next write fail.
        assertThat(clientGone.await(5, TimeUnit.SECONDS)).isTrue()
    }
}
