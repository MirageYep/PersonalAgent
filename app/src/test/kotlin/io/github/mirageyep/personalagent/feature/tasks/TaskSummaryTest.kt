package io.github.mirageyep.personalagent.feature.tasks

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.chat.ToolActivity
import io.github.mirageyep.personalagent.domain.model.CodingTools
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.model.ToolKind
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus
import io.github.mirageyep.personalagent.domain.tools.ToolPreview
import io.github.mirageyep.personalagent.feature.chat.ToolState
import io.github.mirageyep.personalagent.testing.testConversation
import org.junit.Test

class TaskSummaryTest {
    private val thread = testConversation("c", at = 5).copy(toolsEnabled = true, workspaceDir = "todo")

    private fun question(id: String, parent: String? = null, seq: Int = 0) = Message(
        id = id,
        conversationId = "c",
        parentId = parent,
        seq = seq,
        role = MessageRole.USER,
        status = MessageStatus.COMPLETE,
        createdAt = 1,
        parts = listOf(MessagePart("$id-t", id, 0, PartType.TEXT, "Fix the tests"))
    )

    private fun call(message: String, idx: Int, id: String, command: String) = MessagePart(
        "$message-$idx",
        message,
        idx,
        PartType.TOOL_CALL,
        toolCallId = id,
        toolName = CodingTools.RUN_SHELL,
        toolArgsJson = """{"command":"$command"}"""
    )

    private fun result(message: String, idx: Int, id: String, status: ToolRunStatus) = MessagePart(
        "$message-$idx",
        message,
        idx,
        PartType.TOOL_RESULT,
        toolCallId = id,
        toolName = CodingTools.RUN_SHELL,
        toolResultJson = "{}",
        toolStatus = status
    )

    private fun reply(status: MessageStatus, vararg parts: MessagePart) = Message(
        id = "r",
        conversationId = "c",
        parentId = "q",
        seq = 1,
        role = MessageRole.ASSISTANT,
        status = status,
        createdAt = 2,
        parts = parts.toList()
    )

    @Test
    fun `a finished reply is done, with its commands in order`() {
        val done =
            reply(
                MessageStatus.COMPLETE,
                call("r", 0, "a", "npm test"),
                result("r", 1, "a", ToolRunStatus.OK),
                call("r", 2, "b", "npm run lint"),
                result("r", 3, "b", ToolRunStatus.DENIED),
                MessagePart("r-4", "r", 4, PartType.TEXT, "All green.")
            )
        val task = TasksViewModel.summarize(thread, listOf(question("q"), done), null, null, "~/cupcake")
        assertThat(task.state).isEqualTo(TaskState.DONE)
        assertThat(task.folder).isEqualTo("~/cupcake/todo")
        assertThat(task.steps).isEqualTo(2)
        assertThat(task.recent.map { it.target }).containsExactly("npm test", "npm run lint").inOrder()
        assertThat(task.recent.map { it.status }).containsExactly(ToolRunStatus.OK, ToolRunStatus.DENIED).inOrder()
    }

    @Test
    fun `a call that waits for approval needs the user, even while the reply streams`() {
        val saved = reply(MessageStatus.STREAMING)
        val live = reply(MessageStatus.STREAMING, call("r", 0, "a", "rm -rf build"))
        val waiting =
            ToolActivity(
                "r",
                "a",
                CodingTools.RUN_SHELL,
                ToolKind.RUN,
                ToolActivity.State.WAITING,
                ToolPreview.Command("rm -rf build", "~/cupcake/todo", 120, emptySet()),
                since = 3
            )
        val task = TasksViewModel.summarize(thread, listOf(question("q"), saved), live, waiting, "~/cupcake")
        assertThat(task.state).isEqualTo(TaskState.WAITING)
        assertThat(task.recent.single().state).isEqualTo(ToolState.WAITING)
        assertThat(TasksViewModel.summarize(thread, listOf(question("q"), saved), live, null, "~").state)
            .isEqualTo(TaskState.RUNNING)
    }

    @Test
    fun `stopped, failed and untouched chats say so`() {
        val stopped = reply(MessageStatus.CANCELLED, call("r", 0, "a", "sleep 100"))
        assertThat(TasksViewModel.summarize(thread, listOf(question("q"), stopped), null, null, "~").state)
            .isEqualTo(TaskState.STOPPED)
        val failed = reply(MessageStatus.ERROR)
        assertThat(TasksViewModel.summarize(thread, listOf(question("q"), failed), null, null, "~").state)
            .isEqualTo(TaskState.FAILED)
        val idle = TasksViewModel.summarize(thread, emptyList(), null, null, "~")
        assertThat(idle.state).isEqualTo(TaskState.IDLE)
        assertThat(idle.steps).isEqualTo(0)
    }
}
