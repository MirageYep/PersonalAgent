package io.github.mirageyep.personalagent.data.llm.sse

import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

data class SseEvent(val event: String?, val data: String, val id: String?)

/**
 * Incremental Server-Sent Events decoder (PLAN §4.7). Feed it arbitrary byte chunks; it splits lines on `\n`,
 * `\r\n` or `\r` (also across chunk boundaries), strips a leading UTF-8 BOM, skips `:` comments, joins multi-line
 * `data:` with `\n`, dispatches on a blank line and flushes a pending event at EOF. `[DONE]` is left to adapters.
 * Lines are split at byte level (CR/LF never occur inside UTF-8 sequences) and decoded whole.
 */
class SseDecoder {
    private val line = ByteArrayOutputStream(256)
    private var lastWasCr = false
    private var bomState = 0 // 0..2 bytes of BOM matched, 3 = done
    private var eventType: String? = null
    private var lastId: String? = null
    private val data = StringBuilder()
    private var hasData = false

    fun feed(bytes: ByteArray, length: Int = bytes.size): List<SseEvent> {
        val out = ArrayList<SseEvent>()
        for (i in 0 until length) {
            val b = bytes[i]
            if (bomState < 3) {
                if (b == BOM[bomState]) {
                    bomState++
                    continue
                }
                // Not a BOM after all: replay the matched prefix as content.
                for (j in 0 until bomState) line.write(BOM[j].toInt())
                bomState = 3
            }
            when (b) {
                LF -> {
                    if (lastWasCr) {
                        lastWasCr = false
                    } else {
                        endLine(out)
                    }
                }

                CR -> {
                    endLine(out)
                    lastWasCr = true
                }

                else -> {
                    lastWasCr = false
                    line.write(b.toInt())
                }
            }
        }
        return out
    }

    fun finish(): List<SseEvent> {
        val out = ArrayList<SseEvent>()
        if (line.size() > 0) endLine(out)
        dispatch(out)
        return out
    }

    private fun endLine(out: MutableList<SseEvent>) {
        val text = String(line.toByteArray(), Charsets.UTF_8)
        line.reset()
        if (text.isEmpty()) {
            dispatch(out)
            return
        }
        if (text.startsWith(":")) return
        val colon = text.indexOf(':')
        val field = if (colon < 0) text else text.substring(0, colon)
        var value = if (colon < 0) "" else text.substring(colon + 1)
        if (value.startsWith(" ")) value = value.substring(1)
        when (field) {
            "data" -> {
                if (hasData) data.append('\n')
                data.append(value)
                hasData = true
            }

            "event" -> eventType = value

            "id" -> if ('\u0000' !in value) lastId = value

            else -> Unit // "retry" and unknown fields are ignored
        }
    }

    private fun dispatch(out: MutableList<SseEvent>) {
        if (hasData) out.add(SseEvent(eventType?.takeIf { it.isNotEmpty() }, data.toString(), lastId))
        data.setLength(0)
        hasData = false
        eventType = null
    }

    private companion object {
        const val LF: Byte = 0x0A
        const val CR: Byte = 0x0D
        val BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
    }
}

/** Reads SSE events from a response body until EOF. Cancellation of the collector stops reading. */
fun ByteReadChannel.sseEvents(): Flow<SseEvent> = flow {
    val decoder = SseDecoder()
    val buffer = ByteArray(8 * 1024)
    while (true) {
        val n = readAvailable(buffer, 0, buffer.size)
        if (n < 0) break
        if (n == 0) continue
        for (event in decoder.feed(buffer, n)) emit(event)
    }
    for (event in decoder.finish()) emit(event)
}
