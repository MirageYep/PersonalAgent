package io.github.mirageyep.personalagent.data.llm

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.data.llm.sse.SseDecoder
import io.github.mirageyep.personalagent.data.llm.sse.SseEvent
import io.github.mirageyep.personalagent.data.llm.sse.sseEvents
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Test

class SseDecoderTest {
    private fun decodeWhole(text: String): List<SseEvent> = decode(text.toByteArray(), chunk = Int.MAX_VALUE)

    private fun decode(bytes: ByteArray, chunk: Int): List<SseEvent> {
        val d = SseDecoder()
        val out = ArrayList<SseEvent>()
        var i = 0
        while (i < bytes.size) {
            val n = minOf(chunk, bytes.size - i)
            out += d.feed(bytes.copyOfRange(i, i + n))
            i += n
        }
        out += d.finish()
        return out
    }

    @Test
    fun `basic events with event names, ids and one optional space`() {
        val events = decodeWhole("event: a\nid: 7\ndata: hello\n\ndata:no-space\n\n")
        assertThat(events).containsExactly(SseEvent("a", "hello", "7"), SseEvent(null, "no-space", "7")).inOrder()
    }

    @Test
    fun `multi-line data is joined with newlines`() {
        assertThat(decodeWhole("data: one\ndata: two\ndata:\n\n").single().data).isEqualTo("one\ntwo\n")
    }

    @Test
    fun `crlf, lone cr and lf line endings all work`() {
        val expected = listOf(SseEvent("x", "1", null), SseEvent(null, "2", null))
        assertThat(decodeWhole("event: x\r\ndata: 1\r\n\r\ndata: 2\r\n\r\n")).isEqualTo(expected)
        assertThat(decodeWhole("event: x\rdata: 1\r\rdata: 2\r\r")).isEqualTo(expected)
        assertThat(decodeWhole("event: x\ndata: 1\n\ndata: 2\n\n")).isEqualTo(expected)
    }

    @Test
    fun `comments and unknown fields are ignored, events without data are dropped`() {
        val events = decodeWhole(": keep-alive\n\nretry: 100\nfoo: bar\n\nevent: lonely\n\ndata: real\n\n")
        assertThat(events).containsExactly(SseEvent(null, "real", null))
    }

    @Test
    fun `utf-8 bom is stripped and a lookalike prefix is kept`() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        assertThat(decode(bom + "data: hi\n\n".toByteArray(), 1).single().data).isEqualTo("hi")
        val notBom = byteArrayOf(0xEF.toByte(), 0xBB.toByte()) + "x\n\n".toByteArray()
        assertThat(decode(notBom, 1)).isEmpty() // "�x" line is an unknown field
    }

    @Test
    fun `pending event is flushed at eof`() {
        assertThat(decodeWhole("data: tail").single().data).isEqualTo("tail")
    }

    @Test
    fun `any chunking gives the same result, including split crlf and split multibyte chars`() {
        val text = "event: delta\r\ndata: {\"text\":\"héllo 你好 🧁\"}\r\n\r\n: ping\r\ndata: [DONE]\r\n\r\n"
        val whole = decodeWhole(text)
        assertThat(whole).hasSize(2)
        assertThat(whole[0].data).contains("你好 🧁")
        for (chunk in 1..9) assertThat(decode(text.toByteArray(), chunk)).isEqualTo(whole)
    }

    @Test
    fun `reads from a byte channel`() = runTest {
        val events = ByteReadChannel(LlmTestSupport.fixture("anthropic_text.sse")).sseEvents().toList()
        assertThat(events.map { it.event }).containsAtLeast("message_start", "ping", "message_stop").inOrder()
    }
}
