package io.github.mirageyep.personalagent.domain.chat

import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.llm.ProviderReplay
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.PartType

/** Collects stream events into ordered message parts. Written by the stream, read by the UI/database ticker. */
internal class ResponseAccumulator(private val messageId: String, private val ids: IdGenerator) {
    private class Part(val id: String, val type: PartType) {
        val text = StringBuilder()
        var signature: String? = null
        var replay: ProviderReplay? = null
        var closed = false
    }

    private val parts = ArrayList<Part>()

    /** Increases whenever the visible content changes. */
    @get:Synchronized
    var version = 0
        private set

    @get:Synchronized
    var usage: TokenUsage? = null
        private set

    @get:Synchronized
    var stopReason: StopReason? = null
        private set

    /** When the first answer text arrived; reasoning before it counts as thinking time. */
    @get:Synchronized
    var firstTextAt: Long? = null
        private set

    @Synchronized
    fun add(event: StreamEvent, now: Long) {
        when (event) {
            is StreamEvent.TextDelta -> {
                if (event.text.isEmpty()) return
                if (firstTextAt == null) firstTextAt = now
                open(PartType.TEXT).text.append(event.text)
                version++
            }

            is StreamEvent.ThinkingDelta -> {
                if (event.text.isEmpty()) return
                open(PartType.THINKING).text.append(event.text)
                version++
            }

            is StreamEvent.ThinkingComplete -> open(PartType.THINKING).apply {
                signature = event.signature
                replay = event.replay
                closed = true
            }

            is StreamEvent.UsageUpdate -> usage = usage?.mergedWith(event.usage) ?: event.usage

            is StreamEvent.Completed -> {
                stopReason = event.stopReason
                event.usage?.let { usage = usage?.mergedWith(it) ?: it }
            }

            else -> Unit // tool calls arrive with the agent loop (Phase 10)
        }
    }

    @Synchronized
    fun parts(): List<MessagePart> = parts.filter { it.text.isNotEmpty() || it.replay != null }.mapIndexed { index, p ->
        MessagePart(
            id = p.id,
            messageId = messageId,
            idx = index,
            type = p.type,
            text = p.text.toString(),
            signature = p.signature,
            replayFormat = p.replay?.apiFormat,
            replayModelId = p.replay?.modelId,
            replayJson = p.replay?.json
        )
    }

    private fun open(type: PartType): Part {
        parts.lastOrNull()?.takeIf { it.type == type && !it.closed }?.let { return it }
        return Part(ids.newId(), type).also { parts += it }
    }
}
