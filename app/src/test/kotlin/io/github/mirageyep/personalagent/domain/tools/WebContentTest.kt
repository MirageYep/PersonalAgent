package io.github.mirageyep.personalagent.domain.tools

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.CodingTools
import io.github.mirageyep.personalagent.domain.model.EverydayTools
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus
import org.junit.Test

class WebContentTest {
    private fun call(id: String, name: String, args: String) =
        MessagePart("c$id", "m", 0, PartType.TOOL_CALL, toolCallId = id, toolName = name, toolArgsJson = args)

    private fun result(id: String, name: String, status: ToolRunStatus) =
        MessagePart("r$id", "m", 1, PartType.TOOL_RESULT, toolCallId = id, toolName = name, toolStatus = status)

    private fun shell(command: String, status: ToolRunStatus = ToolRunStatus.OK) = WebContent.inParts(
        listOf(
            call("t0", CodingTools.RUN_SHELL, """{"command":"ls"}"""),
            call("t1", CodingTools.RUN_SHELL, """{"command":"$command"}"""),
            result("t1", CodingTools.RUN_SHELL, status)
        )
    )

    @Test
    fun `a command that read a page counts once it ran`() {
        val curl = "curl -s https://example.com"
        for (ran in listOf(ToolRunStatus.OK, ToolRunStatus.TIMED_OUT, ToolRunStatus.CANCELLED)) {
            assertThat(shell(curl, ran)).isTrue()
        }
        for (not in listOf(ToolRunStatus.DENIED, ToolRunStatus.SKIPPED, ToolRunStatus.NOT_RUN, ToolRunStatus.ERROR)) {
            assertThat(shell(curl, not)).isFalse()
        }
        assertThat(shell("echo hi")).isFalse()
        // Still waiting for the user: there is no result yet.
        assertThat(WebContent.inParts(listOf(call("t1", CodingTools.RUN_SHELL, """{"command":"$curl"}""")))).isFalse()
    }

    @Test
    fun `pages and searches count, other tools do not`() {
        assertThat(WebContent.inParts(listOf(result("t1", EverydayTools.WEB_FETCH, ToolRunStatus.OK)))).isTrue()
        assertThat(WebContent.inParts(listOf(result("t1", EverydayTools.WEB_FETCH, ToolRunStatus.ERROR)))).isFalse()
        assertThat(WebContent.inParts(listOf(MessagePart("s", "m", 0, PartType.SERVER_TOOL_RESULT)))).isTrue()
        assertThat(WebContent.inParts(listOf(result("t1", EverydayTools.SEARCH_NOTES, ToolRunStatus.OK)))).isFalse()
        // A result without its call, or with arguments that cannot be read.
        assertThat(WebContent.inParts(listOf(result("t1", CodingTools.RUN_SHELL, ToolRunStatus.OK)))).isFalse()
        val broken = call("t1", CodingTools.RUN_SHELL, """{"command":"curl""")
        assertThat(WebContent.inParts(listOf(broken, result("t1", CodingTools.RUN_SHELL, ToolRunStatus.OK)))).isFalse()
    }
}
