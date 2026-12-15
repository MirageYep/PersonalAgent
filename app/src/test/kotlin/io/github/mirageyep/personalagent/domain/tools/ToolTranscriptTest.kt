package io.github.mirageyep.personalagent.domain.tools

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.llm.LlmMessage
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.llm.LlmRole
import io.github.mirageyep.personalagent.domain.llm.ProviderReplay
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus
import org.junit.Test

class ToolTranscriptTest {
    private var idx = 0

    private fun think(text: String) = MessagePart(
        "p$idx",
        "m",
        idx++,
        PartType.THINKING,
        text = text,
        signature = "sig",
        replayFormat = ApiFormat.ANTHROPIC_MESSAGES,
        replayModelId = "claude",
        replayJson = "{}"
    )

    private fun text(t: String) = MessagePart("p$idx", "m", idx++, PartType.TEXT, text = t)

    private fun call(id: String) = MessagePart(
        "p$idx",
        "m",
        idx++,
        PartType.TOOL_CALL,
        toolCallId = id,
        toolName = "read_file",
        toolArgsJson = """{"path":"$id"}""",
        replayFormat = ApiFormat.ANTHROPIC_MESSAGES,
        replayModelId = "claude",
        replayJson = "{}"
    )

    private fun result(id: String, status: ToolRunStatus = ToolRunStatus.OK, content: String = "content of $id") =
        MessagePart(
            "p$idx",
            "m",
            idx++,
            PartType.TOOL_RESULT,
            text = content,
            toolCallId = id,
            toolName = "read_file",
            isError = status != ToolRunStatus.OK,
            toolStatus = status
        )

    private val replay = ProviderReplay(ApiFormat.ANTHROPIC_MESSAGES, "claude", "{}")

    private fun llmCall(id: String) = LlmPart.ToolCall(id, "read_file", """{"path":"$id"}""", replay)

    @Test
    fun `steps split into assistant and tool messages, with thinking only when replayed`() {
        val parts =
            listOf(
                think("plan"),
                text("Looking."),
                call("a"),
                think("and b"),
                call("b"),
                result("a"),
                result("b", ToolRunStatus.ERROR, "Error: b was not found."),
                think("done"),
                text("All good.")
            )
        assertThat(ToolTranscript.toLlmMessages(parts, replayThinking = true))
            .containsExactly(
                LlmMessage(
                    LlmRole.ASSISTANT,
                    listOf(
                        LlmPart.Thinking("plan", "sig", replay),
                        LlmPart.Text("Looking."),
                        llmCall("a"),
                        LlmPart.Thinking("and b", "sig", replay),
                        llmCall("b")
                    )
                ),
                LlmMessage(
                    LlmRole.TOOL,
                    listOf(
                        LlmPart.ToolResult("a", "content of a", false),
                        LlmPart.ToolResult("b", "Error: b was not found.", true)
                    )
                ),
                LlmMessage(
                    LlmRole.ASSISTANT,
                    listOf(LlmPart.Thinking("done", "sig", replay), LlmPart.Text("All good."))
                )
            ).inOrder()
        val plain = ToolTranscript.toLlmMessages(parts, replayThinking = false)
        assertThat(plain.flatMap { it.parts }.none { it is LlmPart.Thinking }).isTrue()
        assertThat(plain).hasSize(3)
    }

    @Test
    fun `a step of only calls after a result starts a new assistant message`() {
        val parts = listOf(call("a"), result("a"), call("b"), result("b"))
        assertThat(ToolTranscript.toLlmMessages(parts, false).map { it.role })
            .containsExactly(LlmRole.ASSISTANT, LlmRole.TOOL, LlmRole.ASSISTANT, LlmRole.TOOL).inOrder()
    }

    @Test
    fun `missing and running results are repaired, results in call order, strays dropped`() {
        val parts =
            listOf(call("a"), call("b"), call("c"), result("b", ToolRunStatus.RUNNING), result("a"), result("zz"))
        val tool = ToolTranscript.toLlmMessages(parts, false).last()
        assertThat(tool.parts)
            .containsExactly(
                LlmPart.ToolResult("a", "content of a", false),
                LlmPart.ToolResult("b", ToolTranscript.UNKNOWN, true),
                LlmPart.ToolResult("c", ToolTranscript.NOT_RUN, true)
            ).inOrder()
    }

    @Test
    fun `an assistant message with only thinking is dropped`() {
        assertThat(ToolTranscript.toLlmMessages(listOf(think("hmm")), replayThinking = true)).isEmpty()
    }
}
