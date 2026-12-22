package io.github.mirageyep.personalagent.domain.chat

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.llm.StreamEvent
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import org.junit.Test

class ResponseAccumulatorTest {
    private val received = ResponseAccumulator("m1") { "id" }

    private fun add(vararg events: StreamEvent) = events.forEach { received.add(it, now = 1) }

    @Test
    fun `a step counts once the provider answered, also without token counts`() {
        assertThat(received.finishStep()).isNull()

        add(StreamEvent.Started("r", "model"), StreamEvent.TextDelta("Hi"))
        assertThat(received.finishStep()).isEqualTo(TokenUsage())
        assertThat(received.usage).isNull()
        // Nothing came since: asking again gives no second call.
        assertThat(received.finishStep()).isNull()
    }

    @Test
    fun `the usage of a reply adds up the steps that reported one`() {
        add(StreamEvent.TextDelta("a"), StreamEvent.Completed(StopReason.TOOL_USE, TokenUsage(10, 2)))
        assertThat(received.finishStep()).isEqualTo(TokenUsage(10, 2))
        add(StreamEvent.TextDelta("b"))
        assertThat(received.finishStep()).isEqualTo(TokenUsage())
        add(StreamEvent.UsageUpdate(TokenUsage(20)), StreamEvent.UsageUpdate(TokenUsage(outputTokens = 3)))
        assertThat(received.usage).isEqualTo(TokenUsage(30, 5))
        assertThat(received.finishStep()).isEqualTo(TokenUsage(20, 3))
        assertThat(received.usage).isEqualTo(TokenUsage(30, 5))
    }
}
