package io.github.mirageyep.personalagent.domain.chat

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.llm.LlmMessage
import io.github.mirageyep.personalagent.domain.llm.LlmPart
import io.github.mirageyep.personalagent.domain.llm.LlmRole
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.llm.plusOrNull
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.domain.tools.Workspace
import java.time.ZoneId
import org.junit.Test

class AgentLoopLogicTest {
    @Test
    fun `the workspace block sits before the style line, only with tools`() {
        val context = PromptContext(null, UserProfile(), ZoneId.of("UTC"), "en", incognito = false)
        val plain = PromptBuilder.system(context)
        assertThat(plain).doesNotContain("<workspace>")
        val tools = PromptBuilder.system(context.copy(workspace = Workspace("~/cupcake", "demo")))
        assertThat(tools).contains("Project folder: ~/cupcake/demo. Relative paths start there.")
        assertThat(tools.indexOf("</workspace>")).isLessThan(tools.indexOf("Style:"))
        assertThat(tools.replace(Regex("<workspace>[\\s\\S]*</workspace>\n"), "")).isEqualTo(plain)
        assertThat(PromptBuilder.system(context.copy(workspace = Workspace("~/cupcake"))))
            .contains("Project folder: ~/cupcake (the workspace).")
    }

    @Test
    fun `the current turn is never cut`() {
        val big = "x".repeat(35_000) // about 10k tokens
        val messages =
            listOf(LlmMessage.user(big), LlmMessage.assistant(big), LlmMessage.user("now")) +
                LlmMessage(LlmRole.ASSISTANT, listOf(LlmPart.Text(big))) +
                LlmMessage(LlmRole.TOOL, listOf(LlmPart.ToolResult("a", big, false)))
        val first = ContextWindowPlanner.firstIncluded(messages, "", 40_000, 4_000, keepFrom = 2)
        assertThat(first).isEqualTo(2)
    }

    @Test
    fun `old tool output is dropped first and the last two steps are kept`() {
        val big = "y".repeat(35_000)
        fun step(id: String) = listOf(
            LlmMessage(LlmRole.ASSISTANT, listOf(LlmPart.ToolCall(id, "read_file", "{}", null))),
            LlmMessage(LlmRole.TOOL, listOf(LlmPart.ToolResult(id, big, false)))
        )
        val messages = listOf(LlmMessage.user("go")) + step("a") + step("b") + step("c") + step("d")
        val out = GenerationCoordinator.compactToolResults(messages, budget = 25_000)
        val results = out.filter { it.role == LlmRole.TOOL }.map { (it.parts.single() as LlmPart.ToolResult).content }
        assertThat(results[0]).isEqualTo(GenerationCoordinator.OUTPUT_REMOVED)
        assertThat(results[1]).isEqualTo(GenerationCoordinator.OUTPUT_REMOVED)
        assertThat(results[2]).isEqualTo(big)
        assertThat(results[3]).isEqualTo(big)
        assertThat(GenerationCoordinator.compactToolResults(messages, budget = 1_000_000)).isEqualTo(messages)
    }

    @Test
    fun `usage of steps adds up`() {
        val a = TokenUsage(inputTokens = 100, outputTokens = 10, reportedCostUsd = 0.5)
        val b = TokenUsage(inputTokens = 200, cacheReadTokens = 150)
        assertThat(a.plusOrNull(b))
            .isEqualTo(TokenUsage(inputTokens = 300, outputTokens = 10, cacheReadTokens = 150, reportedCostUsd = 0.5))
        assertThat(null.plusOrNull(b)).isEqualTo(b)
        assertThat(a.plusOrNull(null)).isEqualTo(a)
    }
}
