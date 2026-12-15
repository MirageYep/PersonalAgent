package io.github.mirageyep.personalagent.feature.chat

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.chat.ApprovalDecision
import io.github.mirageyep.personalagent.domain.chat.ToolActivity
import io.github.mirageyep.personalagent.domain.model.CodingTools
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.model.ToolKind
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus
import io.github.mirageyep.personalagent.domain.tools.ToolBlock
import io.github.mirageyep.personalagent.domain.tools.ToolPreview
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class ToolCardsTest {
    @get:Rule
    val rule = createComposeRule()

    private val decisions = mutableListOf<Pair<String, ApprovalDecision>>()
    private val continued = mutableListOf<String>()
    private val banner = mutableListOf<ToolBlock>()

    private fun show(state: ChatUiState) = rule.setContent {
        CupcakeTheme(reduceMotion = true) {
            ChatScreen(
                state,
                ChatActions(
                    onDecide = { id, d -> decisions += id to d },
                    onContinue = { continued += it },
                    onToolBanner = { banner += it }
                )
            )
        }
    }

    private fun waiting() = ChatUiState(
        loading = false,
        title = "T",
        modelName = "Sonnet",
        generating = true,
        messages =
            listOf(
                ChatMessageUi("q", fromUser = true, text = "Run it"),
                ChatMessageUi(
                    "a",
                    fromUser = false,
                    text = "",
                    status = MessageStatus.STREAMING,
                    blocks =
                        listOf(
                            ReplyBlock.Tool(
                                ToolUi(
                                    "c1",
                                    CodingTools.RUN_SHELL,
                                    ToolKind.RUN,
                                    "make",
                                    ToolState.WAITING,
                                    preview = ToolPreview.Command("make", "~/cupcake", 60, emptySet())
                                )
                            )
                        )
                )
            )
    )

    @Test
    fun `allow, allow for the thread and deny`() {
        var state = waiting()
        show(state)
        rule.onNodeWithText("Run this command?").assertIsDisplayed()
        rule.onNodeWithText("Allow").performClick()
        rule.onNodeWithText("Don't ask again for Run command in this thread").performClick()
        rule.onNodeWithText("Allow").performClick()
        rule.onNodeWithText("Deny").performClick()
        assertThat(decisions)
            .containsExactly(
                "c1" to ApprovalDecision.ALLOW_ONCE,
                "c1" to ApprovalDecision.ALLOW_IN_THREAD,
                "c1" to ApprovalDecision.DENY
            ).inOrder()
    }

    @Test
    fun `continue is offered on a paused reply, and the banner acts`() {
        show(
            ChatUiState(
                loading = false,
                title = "T",
                modelName = "Sonnet",
                toolsOn = true,
                toolBlock = ToolBlock.TERMUX_NOT_INSTALLED,
                messages =
                    listOf(
                        ChatMessageUi("q", fromUser = true, text = "Loop"),
                        ChatMessageUi(
                            "a",
                            fromUser = false,
                            text = "",
                            paused = PauseReason.STEP_LIMIT,
                            canContinue = true,
                            steps = 12,
                            blocks =
                                listOf(
                                    ReplyBlock.Tool(
                                        ToolUi(
                                            "c1",
                                            CodingTools.LIST_DIR,
                                            ToolKind.READ,
                                            ".",
                                            ToolState.DONE,
                                            ToolRunStatus.OK
                                        )
                                    )
                                )
                        )
                    )
            )
        )
        rule.onNodeWithText("Paused after 12 steps").assertIsDisplayed()
        rule.onNodeWithText("Continue").performClick()
        rule.onNodeWithText("Set up Termux").performClick()
        assertThat(continued).containsExactly("a")
        assertThat(banner).containsExactly(ToolBlock.TERMUX_NOT_INSTALLED)
    }

    @Test
    fun `parts become blocks with results, waiting state and pause`() {
        fun call(id: String, idx: Int, args: String) = MessagePart(
            "p$idx",
            "m",
            idx,
            PartType.TOOL_CALL,
            toolCallId = id,
            toolName = CodingTools.RUN_SHELL,
            toolArgsJson = args
        )
        val m =
            Message(
                id = "m",
                conversationId = "c",
                parentId = "q",
                seq = 1,
                role = MessageRole.ASSISTANT,
                status = MessageStatus.STREAMING,
                createdAt = 0,
                parts =
                    listOf(
                        MessagePart("t", "m", 0, PartType.TEXT, text = "Building."),
                        call("a", 1, """{"command":"make"}"""),
                        MessagePart(
                            "r",
                            "m",
                            2,
                            PartType.TOOL_RESULT,
                            text = "exit_code: 2",
                            toolCallId = "a",
                            toolName = CodingTools.RUN_SHELL,
                            toolResultJson = """{"exitCode":2}""",
                            isError = false,
                            toolStatus = ToolRunStatus.OK
                        ),
                        call("b", 3, """{"command":"make test"}"""),
                        call("c", 4, """{"comm""")
                    )
            )
        val activity =
            ToolActivity(
                "m",
                "b",
                CodingTools.RUN_SHELL,
                ToolKind.RUN,
                ToolActivity.State.WAITING,
                ToolPreview.Command("make test", "~", 60, emptySet()),
                0
            )
        val blocks = m.toolBlocks(activity)
        assertThat(blocks.map { it.key }).containsExactly("t", "a", "b", "c").inOrder()
        val (a, b, c) = blocks.drop(1).map { (it as ReplyBlock.Tool).tool }
        assertThat(a.state to a.exitCode).isEqualTo(ToolState.DONE to 2)
        assertThat(a.target).isEqualTo("make")
        assertThat(b.state).isEqualTo(ToolState.WAITING)
        assertThat(c.state to c.target).isEqualTo(ToolState.PREPARING to "")
        val stopped = m.copy(status = MessageStatus.CANCELLED)
        assertThat((stopped.toolBlocks(null).last() as ReplyBlock.Tool).tool.state).isEqualTo(ToolState.NOT_RUN)
        assertThat(stopped.canContinue()).isTrue()
        assertThat(
            m.copy(status = MessageStatus.COMPLETE, parts = m.parts.take(3)).pauseReason()
        ).isEqualTo(PauseReason.STEP_LIMIT)
        assertThat(
            m.copy(parts = m.parts.take(3) + MessagePart("x", "m", 5, PartType.TEXT, text = "ok")).stepCount()
        ).isEqualTo(2)
        assertThat(m.didChangeThings()).isTrue()
    }
}
