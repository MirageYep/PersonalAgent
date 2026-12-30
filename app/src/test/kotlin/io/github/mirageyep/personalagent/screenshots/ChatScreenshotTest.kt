package io.github.mirageyep.personalagent.screenshots

import android.graphics.Bitmap
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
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
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.speech.SpeakerState
import io.github.mirageyep.personalagent.feature.attachments.DraftImages
import io.github.mirageyep.personalagent.feature.attachments.ImageUi
import io.github.mirageyep.personalagent.feature.chat.ChatActions
import io.github.mirageyep.personalagent.feature.chat.ChatMessageUi
import io.github.mirageyep.personalagent.feature.chat.ChatScreen
import io.github.mirageyep.personalagent.feature.chat.ChatUiState
import io.github.mirageyep.personalagent.feature.chat.MessageDetails
import io.github.mirageyep.personalagent.feature.chat.MessageDetailsContent
import io.github.mirageyep.personalagent.feature.chat.SummaryUi
import io.github.mirageyep.personalagent.feature.chat.Variants
import io.github.mirageyep.personalagent.feature.memory.MemoryUi
import io.github.mirageyep.personalagent.feature.memory.RememberedKind
import io.github.mirageyep.personalagent.feature.memory.RememberedUi
import io.github.mirageyep.personalagent.feature.reading.ReadingUi
import io.github.mirageyep.personalagent.testing.assertEverythingIsLabelled
import java.io.File
import java.time.LocalDate
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val TALL = "w411dp-h1400dp-xhdpi"
private const val TALL_NIGHT = "w411dp-h1400dp-night-xhdpi"

/** Chat goldens. Inspection mode makes syntax highlighting synchronous. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = TALL)
class ChatScreenshotTest {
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

    /** In Home's place, as most chats are shown. */
    @Composable
    private fun Chat(state: ChatUiState, aloud: ReadingUi = ReadingUi()) =
        ChatScreen(state, ChatActions(onOpenChats = {}, onNewChat = {}), aloud = aloud)

    private val answer =
        """
        ## Revised week 3

        Sure. This keeps your **rest day on Monday** and moves the long run:

        1. **Mon** rest
        2. **Wed** 6 km easy, then `4 × 100 m` strides
        3. **Sun** 14 km long run

        | Day | Distance | Pace |
        |-----|----------|------|
        | Wed | 6 km     | 5:50 |
        | Sun | 14 km    | 6:10 |

        > Slow is fine on the long run.

        A small helper for the pace:

        ~~~kotlin
        // Minutes per kilometre
        fun pace(minutes: Double, km: Double): String {
            val p = minutes / km
            return "%d:%02d".format(p.toInt(), ((p % 1) * 60).toInt())
        }
        ~~~

        More in the [training guide](https://example.com).
        """.trimIndent().replace("~~~", "```")

    private val conversation =
        ChatUiState(
            loading = false,
            title = "Half-marathon plan",
            modelName = "Claude Sonnet 5.5",
            persona = BuiltinPersonas.all(0).first(),
            messages =
                listOf(
                    ChatMessageUi("1", fromUser = true, text = "Move my long run to Sunday?"),
                    ChatMessageUi(
                        "2",
                        fromUser = false,
                        text = answer,
                        thinking = "The user wants the long run on **Sunday**. Keep Monday as a rest day.",
                        thinkingMs = 6_200,
                        modelName = "Claude Sonnet 5.5",
                        providerId = "p",
                        inputTokens = 1_234,
                        outputTokens = 340,
                        costUsd = 0.0059,
                        stopReason = StopReason.END_TURN
                    )
                )
        )

    @Test
    fun chat_light() {
        show { Chat(conversation) }
        composeRule.onNodeWithText("Thought for 6 seconds").performClick()
        capture("chat_light")
    }

    @Test
    fun chat_task() {
        show {
            Chat(
                conversation.copy(
                    title = "Morning news",
                    messages =
                        listOf(
                            ChatMessageUi(
                                "0",
                                fromUser = true,
                                text = "Find one good piece of news.",
                                taskId = "news",
                                taskName = "Morning news"
                            ),
                            ChatMessageUi("1", fromUser = false, text = "A lost dog in Oslo is home again."),
                            ChatMessageUi("2", fromUser = true, text = "Where had it been?"),
                            ChatMessageUi("3", fromUser = false, text = "With a baker, three streets away."),
                            ChatMessageUi("4", fromUser = true, text = "Say good evening.", taskId = "gone")
                        )
                )
            )
        }
        composeRule.onNodeWithText("Find one good piece of news.").assertDoesNotExist()
        composeRule.onNodeWithText("Sent by the task “Morning news”").performClick()
        composeRule.onNodeWithText("Find one good piece of news.").assertExists()
        composeRule.onNodeWithText("Sent by a scheduled task").assertExists()
        capture("chat_task")
    }

    @Test
    fun chat_usage_cached() {
        show {
            Chat(
                conversation.copy(
                    messages =
                        listOf(
                            ChatMessageUi("1", fromUser = true, text = "And on Saturday?"),
                            ChatMessageUi(
                                "2",
                                fromUser = false,
                                text = "Saturday stays an easy 5 km.",
                                modelName = "Claude Sonnet 5.5",
                                providerId = "p",
                                inputTokens = 1_234,
                                outputTokens = 340,
                                costUsd = 0.0061,
                                stopReason = StopReason.END_TURN,
                                cachedTokens = 1_100
                            )
                        )
                )
            )
        }
        composeRule.onNodeWithContentDescription(
            "Tokens in: 1234, 1100 of them from the cache, tokens out: 340, $0.0061"
        ).assertExists()
        capture("chat_usage_cached")
    }

    @Test
    @Config(qualifiers = TALL_NIGHT)
    fun chat_dark() {
        show(darkTheme = true) { Chat(conversation) }
        composeRule.onNodeWithText("Thought for 6 seconds").performClick()
        capture("chat_dark")
    }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun chat_zh() {
        show {
            Chat(
                conversation.copy(
                    title = "周末计划",
                    windowStartId = "1",
                    messages =
                        listOf(
                            ChatMessageUi("1", fromUser = true, text = "周日适合跑步吗？"),
                            ChatMessageUi(
                                "2",
                                fromUser = false,
                                text = "适合。周日**多云**，气温 8–12°C：\n\n- 上午风小\n- 记得热身",
                                thinking = "…",
                                thinkingMs = 2_000,
                                modelName = "qwen3-30b",
                                inputTokens = 512,
                                outputTokens = 64
                            ),
                            ChatMessageUi("3", fromUser = true, text = "那下午呢？"),
                            ChatMessageUi(
                                "4",
                                fromUser = false,
                                text = "下午可能",
                                status = MessageStatus.INTERRUPTED,
                                modelName = "qwen3-30b"
                            )
                        )
                )
            )
        }
        capture("chat_zh")
    }

    @Test
    @Config(qualifiers = PHONE)
    fun chat_states() {
        show {
            Chat(
                conversation.copy(
                    messages =
                        listOf(
                            ChatMessageUi("1", fromUser = true, text = "Summarize this"),
                            ChatMessageUi(
                                "2",
                                fromUser = false,
                                text = "Here is the start of",
                                status = MessageStatus.CANCELLED,
                                modelName = "Claude Sonnet 5.5"
                            ),
                            ChatMessageUi("3", fromUser = true, text = "Try again"),
                            ChatMessageUi(
                                "4",
                                fromUser = false,
                                text = "",
                                status = MessageStatus.ERROR,
                                modelName = "Claude Sonnet 5.5",
                                providerId = "p",
                                errorCode = "unauthorized",
                                errorMessage = "invalid x-api-key"
                            )
                        )
                )
            )
        }
        capture("chat_states")
    }

    @Test
    @Config(qualifiers = PHONE)
    fun chat_streaming() {
        show {
            Chat(
                conversation.copy(
                    generating = true,
                    messages =
                        conversation.messages.take(1) +
                            ChatMessageUi(
                                "2",
                                fromUser = false,
                                text = "Sure. Here is the **plan** so",
                                status = MessageStatus.STREAMING,
                                modelName = "Claude Sonnet 5.5"
                            )
                )
            )
        }
        capture("chat_streaming")
    }

    private fun picture(name: String, color: Int, w: Int, h: Int): ImageUi {
        val file = File(System.getProperty("java.io.tmpdir"), "cupcake-$name.png")
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return ImageUi(name, file.path, w, h)
    }

    @Test
    @Config(qualifiers = PHONE)
    fun chat_images_variants() {
        val a = picture("a", 0xFF7FA99B.toInt(), 300, 200)
        val b = picture("b", 0xFFD9A066.toInt(), 200, 200)
        show {
            Chat(
                conversation.copy(
                    vision = true,
                    draftImages = DraftImages(listOf(b), loading = 1),
                    messages =
                        listOf(
                            ChatMessageUi("1", true, "What is in this photo?", images = listOf(a)),
                            ChatMessageUi(
                                "2",
                                false,
                                "A **calm** green field.",
                                modelName = "Claude Sonnet 5.5",
                                variants = Variants(1, 2, "x", null)
                            ),
                            ChatMessageUi("3", true, "And these?", images = listOf(a, b, a, b)),
                            ChatMessageUi("4", false, "Green, then orange.", modelName = "Claude Sonnet 5.5")
                        )
                )
            )
        }
        capture("chat_images_variants")
    }

    @Test
    @Config(qualifiers = PHONE)
    fun message_details() {
        show {
            Surface {
                MessageDetailsContent(
                    conversation.messages.last().copy(
                        details =
                            MessageDetails(
                                createdAt = 1_797_000_000_000,
                                modelId = "claude-sonnet-5-5",
                                providerName = "Anthropic",
                                cacheReadTokens = 1_024,
                                cacheWriteTokens = 600,
                                reasoningTokens = 210,
                                ttftMs = 6_200,
                                durationMs = 9_840,
                                cacheWrite1hTokens = 400
                            )
                    )
                )
            }
        }
        capture("message_details")
    }

    @Test
    @Config(qualifiers = PHONE)
    fun chat_font2x() {
        show(fontScale = 2f) {
            Chat(
                conversation.copy(
                    messages =
                        listOf(
                            conversation.messages.first(),
                            conversation.messages.last().copy(text = "Done: **Sunday**, 14 km.", thinking = "")
                        )
                )
            )
        }
        capture("chat_font2x")
    }

    @Test
    fun chat_memory() {
        show {
            Chat(
                conversation.copy(
                    incognito = true,
                    messages =
                        listOf(
                            conversation.messages[0],
                            conversation.messages[1].copy(
                                text = "Done: long runs are on **Sunday** now.",
                                thinking = "",
                                usedMemories = listOf(MemoryUi("a", "User trains for a half marathon")),
                                remembered =
                                    listOf(
                                        RememberedUi(
                                            "e1",
                                            "b",
                                            "User prefers long runs on Sunday",
                                            RememberedKind.TO_REVIEW
                                        )
                                    )
                            ),
                            ChatMessageUi("3", fromUser = true, text = "I also moved to Lyon"),
                            conversation.messages[1].copy(
                                id = "4",
                                text = "Nice! The path along the Saône is flat.",
                                thinking = "",
                                remembered =
                                    listOf(RememberedUi("e2", "c", "User lives in Lyon", RememberedKind.CHANGED))
                            )
                        )
                )
            )
        }
        capture("chat_memory")
    }

    private val packing =
        conversation.copy(
            title = "Packing list",
            messages =
                listOf(
                    ChatMessageUi("1", fromUser = true, text = "What do I pack for four days in Oslo?"),
                    ChatMessageUi("2", fromUser = false, text = "A warm coat, boots and an umbrella.")
                )
        )
    private val aloud = ReadingUi(possible = true, state = SpeakerState.Reading("2"))

    @Test
    @Config(qualifiers = PHONE)
    fun chat_reading() {
        show { Chat(packing, aloud) }
        capture("chat_reading")
    }

    @Test
    @Config(qualifiers = PHONE)
    fun chat_reading_no_voice_font2x() {
        show(fontScale = 2f) { Chat(packing, aloud.copy(state = SpeakerState.NoVoice("zh"))) }
        capture("chat_reading_no_voice_font2x")
    }

    private val journal = conversation.copy(title = "Journal", journal = true, messages = emptyList())

    @Test
    fun journal_empty() {
        show { Chat(journal) }
        capture("journal_empty")
    }

    @Test
    fun journal() {
        show {
            Chat(
                journal.copy(
                    summary = SummaryUi("", through = 0, beforeId = "3"),
                    messages =
                        listOf(
                            ChatMessageUi(
                                "1",
                                fromUser = true,
                                text = "Mia called. We will bake together on Sunday.",
                                day = LocalDate.of(2026, 12, 23)
                            ),
                            ChatMessageUi("2", fromUser = false, text = "That sounds lovely. What will you bake?"),
                            ChatMessageUi(
                                "3",
                                fromUser = true,
                                text = "Cinnamon rolls! They came out a little dark.",
                                day = LocalDate.of(2026, 12, 27)
                            ),
                            ChatMessageUi("4", fromUser = false, text = "The dark ones are often the best.")
                        )
                )
            )
        }
        capture("journal")
    }
}
