package io.github.mirageyep.personalagent.screenshots

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.llm.WebSource
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.EverydayTools
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.model.ToolCatalog
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus
import io.github.mirageyep.personalagent.domain.tools.AskReason
import io.github.mirageyep.personalagent.domain.tools.ToolPreview
import io.github.mirageyep.personalagent.domain.tools.UrlRisk
import io.github.mirageyep.personalagent.feature.chat.ChatActions
import io.github.mirageyep.personalagent.feature.chat.ChatMessageUi
import io.github.mirageyep.personalagent.feature.chat.ChatScreen
import io.github.mirageyep.personalagent.feature.chat.ChatUiState
import io.github.mirageyep.personalagent.feature.chat.ReplyBlock
import io.github.mirageyep.personalagent.feature.chat.ToolState
import io.github.mirageyep.personalagent.feature.chat.ToolUi
import io.github.mirageyep.personalagent.testing.assertEverythingIsLabelled
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Everyday tools and web search in chat (PLAN §9.3.12). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class ChatEverydayScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun show(darkTheme: Boolean = false, content: @Composable () -> Unit) {
        composeRule.setContent {
            CupcakeTheme(darkTheme = darkTheme, reduceMotion = true) {
                CompositionLocalProvider(LocalInspectionMode provides true, content = content)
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
        outcome: String? = null,
        count: Int? = null,
        itemId: String? = null,
        dueAt: Long? = null,
        preview: ToolPreview? = null,
        askReason: AskReason? = null
    ) = ReplyBlock.Tool(
        ToolUi(
            id,
            name,
            ToolCatalog.kind(name)!!,
            target,
            state,
            if (state == ToolState.DONE) ToolRunStatus.OK else null,
            preview = preview,
            outcome = outcome,
            count = count,
            itemId = itemId,
            dueAt = dueAt,
            askReason = askReason
        )
    )

    private fun chat(
        question: String,
        blocks: List<ReplyBlock>,
        generating: Boolean = false,
        notificationsOn: Boolean = true
    ) = ChatUiState(
        loading = false,
        title = "Everyday",
        modelName = "Claude Sonnet 5.5",
        persona = BuiltinPersonas.all(0).first(),
        generating = generating,
        reminders = mapOf("r1" to ReminderStatus.PENDING),
        notificationsOn = notificationsOn,
        messages =
            listOf(
                ChatMessageUi("1", fromUser = true, text = question),
                ChatMessageUi(
                    "2",
                    fromUser = false,
                    text = "",
                    status = if (generating) MessageStatus.STREAMING else MessageStatus.COMPLETE,
                    modelName = "Claude Sonnet 5.5",
                    blocks = blocks,
                    inputTokens = if (generating) null else 2_400,
                    outputTokens = if (generating) null else 180,
                    webSearches = null
                )
            )
    )

    private val everyday =
        listOf(
            tool("a", EverydayTools.GET_TIME, ""),
            tool(
                "b",
                EverydayTools.CREATE_REMINDER,
                "Stretch",
                outcome = "set",
                itemId = "r1",
                dueAt = 1_766_131_200_000
            ),
            tool("c", EverydayTools.SAVE_NOTE, "Packing list", outcome = "saved", itemId = "n1"),
            tool("d", EverydayTools.SEARCH_NOTES, "packing", outcome = "found", count = 1),
            tool("e", EverydayTools.REMEMBER, "User is vegetarian", outcome = "remembered"),
            ReplyBlock.Text("t", "Done: I set a reminder, saved your packing list and noted that you're vegetarian.")
        )

    @Test
    fun chat_everyday_tools() {
        show {
            ChatScreen(
                chat("Remind me to stretch, note my packing list…", everyday, notificationsOn = false),
                ChatActions()
            )
        }
        capture("chat_everyday_tools")
    }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun chat_everyday_tools_zh() {
        show { ChatScreen(chat("提醒我伸展一下，记下行李清单…", everyday), ChatActions()) }
        capture("chat_everyday_tools_zh")
    }

    @Test
    fun chat_web_fetch_waiting() {
        val preview =
            ToolPreview.Web(
                "http://example.com/article?id=42",
                cached = false,
                setOf(UrlRisk.NOT_ENCRYPTED, UrlRisk.SENDS_DATA)
            )
        show {
            ChatScreen(
                chat(
                    "Sum up http://example.com/article?id=42",
                    listOf(
                        tool(
                            "a",
                            EverydayTools.WEB_FETCH,
                            "http://example.com/article?id=42",
                            ToolState.WAITING,
                            preview = preview
                        )
                    ),
                    generating = true
                ),
                ChatActions()
            )
        }
        capture("chat_web_fetch_waiting")
    }

    @Test
    fun chat_ask_after_web() {
        val note = ToolPreview.NoteChange("Article summary", "Three main points…", null, false, emptySet())
        show {
            ChatScreen(
                chat(
                    "Read it and save a note",
                    listOf(
                        tool("a", EverydayTools.WEB_FETCH, "https://example.com/article"),
                        tool(
                            "b",
                            EverydayTools.SAVE_NOTE,
                            "Article summary",
                            ToolState.WAITING,
                            preview = note,
                            askReason = AskReason.WEB_CONTENT
                        )
                    ),
                    generating = true
                ),
                ChatActions()
            )
        }
        capture("chat_ask_after_web")
    }

    private val searched =
        listOf(
            ReplyBlock.WebSearch(
                "s",
                listOf("weather Berlin today"),
                listOf(
                    WebSource("https://weather.example/berlin", "Berlin weather: sunny, 3°C", "December 19, 2026"),
                    WebSource("https://news.example/berlin-today", "Berlin today")
                ),
                running = false
            ),
            ReplyBlock.Text("t", "It is sunny in Berlin today, about 3°C [\\[1\\]](https://weather.example/berlin).")
        )

    /** OpenAI's answer links its sources inline, so no markers are added; titles come from its citations. */
    private val searchedOpenAi =
        listOf(
            ReplyBlock.WebSearch(
                "s",
                listOf("weather Berlin today"),
                listOf(
                    WebSource("https://weather.example/berlin", "Berlin weather"),
                    WebSource("https://news.example/berlin-today", "")
                ),
                running = false
            ),
            ReplyBlock.Text(
                "t",
                "It is cloudy in Berlin today, about 4 °C ([weather.example](https://weather.example/berlin))."
            )
        )

    @Test
    fun chat_web_search_openai() {
        show { ChatScreen(chat("What's the weather in Berlin today?", searchedOpenAi), ChatActions()) }
        capture("chat_web_search_openai")
    }

    @Test
    fun chat_web_search() {
        show { ChatScreen(chat("What's the weather in Berlin today?", searched), ChatActions()) }
        capture("chat_web_search")
    }

    @Test
    fun chat_web_search_expanded() {
        show { ChatScreen(chat("What's the weather in Berlin today?", searched), ChatActions()) }
        composeRule.onNodeWithText("Searched the web").performClick()
        capture("chat_web_search_expanded")
    }

    @Test
    @Config(qualifiers = PHONE_NIGHT)
    fun chat_web_search_expanded_dark() {
        show(darkTheme = true) { ChatScreen(chat("What's the weather in Berlin today?", searched), ChatActions()) }
        composeRule.onNodeWithText("Searched the web").performClick()
        capture("chat_web_search_expanded_dark")
    }
}
