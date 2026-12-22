package io.github.mirageyep.personalagent.screenshots

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.llm.StopReason
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.CodingTools
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.ToolKind
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus
import io.github.mirageyep.personalagent.domain.tools.CommandRisk
import io.github.mirageyep.personalagent.domain.tools.LineDiff
import io.github.mirageyep.personalagent.domain.tools.ToolBlock
import io.github.mirageyep.personalagent.domain.tools.ToolPreview
import io.github.mirageyep.personalagent.feature.chat.ChatActions
import io.github.mirageyep.personalagent.feature.chat.ChatMessageUi
import io.github.mirageyep.personalagent.feature.chat.ChatScreen
import io.github.mirageyep.personalagent.feature.chat.ChatUiState
import io.github.mirageyep.personalagent.feature.chat.PauseReason
import io.github.mirageyep.personalagent.feature.chat.ReplyBlock
import io.github.mirageyep.personalagent.feature.chat.ToolState
import io.github.mirageyep.personalagent.feature.chat.ToolUi
import io.github.mirageyep.personalagent.testing.assertEverythingIsLabelled
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Coding tools in chat: approval cards, tool cards, pause and the blocked banner (PLAN §9.2.8). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class ChatToolsScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun show(darkTheme: Boolean = false, fontScale: Float = 1f, content: @Composable () -> Unit) {
        composeRule.setContent {
            CupcakeTheme(darkTheme = darkTheme, reduceMotion = true) {
                CompositionLocalProvider(
                    LocalInspectionMode provides true,
                    LocalDensity provides Density(LocalDensity.current.density, fontScale),
                    content = content
                )
            }
        }
    }

    private fun capture(name: String) = composeRule.also {
        it.assertEverythingIsLabelled(name)
    }.onRoot().captureRoboImage(
        "src/test/screenshots/$name.png",
        roborazziOptions = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f))
    )

    private fun tool(
        id: String,
        name: String,
        target: String,
        state: ToolState = ToolState.DONE,
        status: ToolRunStatus? = ToolRunStatus.OK,
        output: String? = null,
        exitCode: Int? = null,
        added: Int? = null,
        removed: Int? = null,
        preview: ToolPreview? = null
    ) = ReplyBlock.Tool(
        ToolUi(
            id, name,
            CodingTools.kinds.getValue(
                name
            ),
            target, state, status, output, exitCode, added, removed, preview
        )
    )

    private val run = ToolPreview.Command("sh hello.sh", "~/cupcake/demo", 60, emptySet())

    private fun waiting(blocks: List<ReplyBlock>) = ChatUiState(
        loading = false,
        title = "Hello script",
        modelName = "Claude Sonnet 5.5",
        persona = BuiltinPersonas.all(0).first(),
        toolsOn = true,
        generating = true,
        messages =
            listOf(
                ChatMessageUi("1", fromUser = true, text = "Write a script that says hello and run it."),
                ChatMessageUi(
                    "2",
                    fromUser = false,
                    text = "",
                    status = MessageStatus.STREAMING,
                    modelName = "Claude Sonnet 5.5",
                    blocks = blocks
                )
            )
    )

    private val beforeRun =
        listOf(
            ReplyBlock.Text("t1", "I'll look at the folder, write the script and run it."),
            tool("a", CodingTools.LIST_DIR, "."),
            tool("b", CodingTools.WRITE_FILE, "hello.sh", added = 2, removed = 0)
        )

    @Test
    fun chat_tools_waiting() {
        show {
            ChatScreen(
                waiting(
                    beforeRun + tool("c", CodingTools.RUN_SHELL, "sh hello.sh", ToolState.WAITING, null, preview = run)
                ),
                ChatActions()
            )
        }
        capture("chat_tools_waiting")
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-night-xhdpi")
    fun chat_tools_diff_dark() {
        val old = "def add(a, b):\n    return a - b\n\n\nprint(add(2, 3))\n"
        val new = "def add(a, b):\n    return a + b\n\n\nprint(add(2, 3))\n"
        val change = ToolPreview.FileChange("~/cupcake/demo/calc.py", false, LineDiff.diff(old, new), 5, 54, emptySet())
        show(darkTheme = true) {
            ChatScreen(
                waiting(
                    listOf(
                        tool("a", CodingTools.READ_FILE, "calc.py"),
                        ReplyBlock.Text("t1", "The sign is wrong in `add`."),
                        tool("b", CodingTools.EDIT_FILE, "calc.py", ToolState.WAITING, null, preview = change)
                    )
                ),
                ChatActions()
            )
        }
        capture("chat_tools_diff_dark")
    }

    private val done =
        ChatUiState(
            loading = false,
            title = "Hello script",
            modelName = "Claude Sonnet 5.5",
            persona = BuiltinPersonas.all(0).first(),
            toolsOn = true,
            messages =
                listOf(
                    ChatMessageUi("1", fromUser = true, text = "Write a script that says hello and run it."),
                    ChatMessageUi(
                        "2",
                        fromUser = false,
                        text = "Done.",
                        modelName = "Claude Sonnet 5.5",
                        inputTokens = 4_800,
                        outputTokens = 260,
                        costUsd = 0.012,
                        stopReason = StopReason.END_TURN,
                        steps = 3,
                        changedThings = true,
                        blocks =
                            beforeRun +
                                tool(
                                    "c",
                                    CodingTools.RUN_SHELL,
                                    "sh hello.sh",
                                    output = "exit_code: 0 (after 0.1 s)\nstdout:\nHello from Termux\nstderr:\n(empty)",
                                    exitCode = 0
                                ) +
                                ReplyBlock.Text(
                                    "t2",
                                    "Done. `hello.sh` prints **Hello from Termux**. Run it with `sh hello.sh`."
                                )
                    ),
                    ChatMessageUi("3", fromUser = true, text = "Now list every file, again and again."),
                    ChatMessageUi(
                        "4",
                        fromUser = false,
                        text = "",
                        modelName = "Claude Sonnet 5.5",
                        stopReason = StopReason.TOOL_USE,
                        paused = PauseReason.STEP_LIMIT,
                        canContinue = true,
                        steps = 6,
                        blocks =
                            listOf(
                                tool("d", CodingTools.SEARCH_TEXT, "TODO"),
                                tool("e", CodingTools.RUN_SHELL, "rm -rf build", status = ToolRunStatus.DENIED),
                                tool("f", CodingTools.RUN_SHELL, "sleep 600", status = ToolRunStatus.TIMED_OUT),
                                tool("g", CodingTools.LIST_DIR, ".", status = ToolRunStatus.SKIPPED)
                            )
                    )
                )
        )

    @Test
    fun chat_tools_done() {
        show { ChatScreen(done, ChatActions()) }
        composeRule.onNodeWithText("sh hello.sh").performClick()
        capture("chat_tools_done")
    }

    @Test
    fun chat_tools_failed() {
        val (question, reply) = done.messages
        val failed =
            reply.copy(
                text = "Done. `hel",
                status = MessageStatus.ERROR,
                providerId = "p1",
                stopReason = null,
                errorCode = "connection_lost",
                errorMessage = "Software caused connection abort",
                canContinue = true,
                blocks = reply.blocks.dropLast(1) + ReplyBlock.Text("t2", "Done. `hel")
            )
        show { ChatScreen(done.copy(messages = listOf(question, failed)), ChatActions()) }
        capture("chat_tools_failed")
    }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun chat_tools_zh() {
        show {
            ChatScreen(
                waiting(
                    listOf(
                        ReplyBlock.Text("t1", "我先看看文件夹，然后运行脚本。"),
                        tool("a", CodingTools.LIST_DIR, "."),
                        tool(
                            "c",
                            CodingTools.RUN_SHELL,
                            "pip install requests",
                            ToolState.WAITING,
                            null,
                            preview = ToolPreview.Command(
                                "pip install requests",
                                "~/cupcake",
                                120,
                                setOf(CommandRisk.INSTALLS, CommandRisk.NETWORK)
                            )
                        )
                    )
                ).copy(title = "脚本", toolBlock = ToolBlock.TERMUX_PERMISSION),
                ChatActions()
            )
        }
        capture("chat_tools_zh")
    }

    @Test
    fun chat_tools_font2x() {
        show(fontScale = 2f) {
            ChatScreen(
                waiting(
                    listOf(
                        tool(
                            "c",
                            CodingTools.RUN_SHELL,
                            "rm -rf build",
                            ToolState.WAITING,
                            null,
                            preview = run.copy(command = "rm -rf build", risks = setOf(CommandRisk.DELETES))
                        )
                    )
                ),
                ChatActions()
            )
        }
        capture("chat_tools_font2x")
    }
}
