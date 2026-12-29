package io.github.mirageyep.personalagent.screenshots

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.MemoryType
import io.github.mirageyep.personalagent.domain.threads.ThreadGroup
import io.github.mirageyep.personalagent.feature.chat.ChatActions
import io.github.mirageyep.personalagent.feature.chat.ChatMessageUi
import io.github.mirageyep.personalagent.feature.chat.ChatScreen
import io.github.mirageyep.personalagent.feature.chat.ChatUiState
import io.github.mirageyep.personalagent.feature.home.Greeting
import io.github.mirageyep.personalagent.feature.home.TodayScreen
import io.github.mirageyep.personalagent.feature.home.TodayUiState
import io.github.mirageyep.personalagent.feature.memory.MemoryActions
import io.github.mirageyep.personalagent.feature.memory.MemoryScreen
import io.github.mirageyep.personalagent.feature.memory.MemorySettingsActions
import io.github.mirageyep.personalagent.feature.memory.MemorySettingsScreen
import io.github.mirageyep.personalagent.feature.memory.MemoryUi
import io.github.mirageyep.personalagent.feature.memory.MemoryUiState
import io.github.mirageyep.personalagent.feature.settings.SettingsPage
import io.github.mirageyep.personalagent.feature.settings.SettingsScreen
import io.github.mirageyep.personalagent.feature.settings.SettingsUiState
import io.github.mirageyep.personalagent.feature.threads.ThreadRowUi
import io.github.mirageyep.personalagent.feature.threads.ThreadsActions
import io.github.mirageyep.personalagent.feature.threads.ThreadsScreen
import io.github.mirageyep.personalagent.feature.threads.ThreadsUiState
import io.github.mirageyep.personalagent.navigation.ChatKey
import io.github.mirageyep.personalagent.navigation.ChooseSetting
import io.github.mirageyep.personalagent.navigation.HomeHost
import io.github.mirageyep.personalagent.navigation.HomeKey
import io.github.mirageyep.personalagent.navigation.MemoryKey
import io.github.mirageyep.personalagent.navigation.MemorySettingsKey
import io.github.mirageyep.personalagent.navigation.PaneSlots
import io.github.mirageyep.personalagent.navigation.SettingsKey
import io.github.mirageyep.personalagent.navigation.TwoPanes
import io.github.mirageyep.personalagent.navigation.withRole
import io.github.mirageyep.personalagent.testing.assertEverythingIsLabelled
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Two panes, put together by the app's own [TwoPanes] (PLAN §9.6.6). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = WIDE)
class WideScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun snap(
        name: String,
        vararg above: NavKey,
        darkTheme: Boolean = false,
        fontScale: Float = 1f,
        open: String? = null
    ) {
        composeRule.setContent {
            CupcakeTheme(darkTheme = darkTheme, reduceMotion = true) {
                CompositionLocalProvider(
                    LocalInspectionMode provides true,
                    LocalDensity provides Density(LocalDensity.current.density, fontScale)
                ) {
                    val slots =
                        PaneSlots(
                            chats = {
                                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                                    ThreadsScreen(threads, ThreadsActions(), selected = open, onNewChat = {})
                                }
                            },
                            choose = { ChooseSetting() }
                        )
                    val keys = listOf(HomeKey) + above
                    val entries = keys.map { key -> NavEntry<NavKey>(key) { Page(it) }.withRole(key) }
                    Surface(Modifier.fillMaxSize()) { checkNotNull(TwoPanes(slots, true).scene(entries)).content() }
                }
            }
        }
        composeRule.assertEverythingIsLabelled(name)
        composeRule.onRoot().captureRoboImage("src/test/screenshots/$name.png", roborazziOptions = Options)
    }

    @Composable
    private fun Page(key: NavKey) = when (key) {
        HomeKey -> HomeHost {
            TodayScreen(
                TodayUiState(greeting = Greeting.Evening, modelName = "Claude Sonnet 5.5", needsProvider = false)
            )
        }

        is ChatKey -> ChatScreen(chat, ChatActions(onOpenChats = {}, onNewChat = {}))

        MemoryKey -> MemoryScreen(memories, MemoryActions())

        SettingsKey ->
            SettingsScreen(
                SettingsUiState(appLanguage = null, canChangeLanguage = true, versionName = "0.1.0"),
                onBack = {},
                onOpen = {},
                selected = SettingsPage.MEMORY.takeIf { open }
            )

        MemorySettingsKey -> MemorySettingsScreen(AppSettings(memoryTidy = true), MemorySettingsActions())

        else -> error("No page for $key")
    }

    private var open = false

    /** In Home's place, as a tap in the list opens it. */
    private val openChat = ChatKey("1", inHome = true)

    private val threads =
        ThreadsUiState(
            groups =
                listOf(
                    ThreadGroup.PINNED to listOf(ThreadRowUi("0", "Packing list", "Nov 30", "Passport, charger, book")),
                    ThreadGroup.TODAY to
                        listOf(ThreadRowUi("1", "Half-marathon plan", "21:40", "Sure. Monday stays your rest day.")),
                    ThreadGroup.LAST_7_DAYS to
                        listOf(
                            ThreadRowUi("2", "Gift ideas for Mom, who likes ceramics", "Dec 11", "A studio in Lyon"),
                            ThreadRowUi("3", "周末计划", "Dec 9", "周日多云，适合跑步。")
                        )
                )
        )

    private val chat =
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
                        text =
                            "Sure. Monday stays your **rest day**, and the long run moves:\n\n1. **Wed** 6 km easy\n" +
                                "2. **Sun** 14 km long run\n\n> Slow is fine on the long run.",
                        modelName = "Claude Sonnet 5.5",
                        providerId = "p"
                    )
                )
        )

    private val memories =
        MemoryUiState(
            shown =
                listOf(
                    MemoryUi("1", "Answer in short sentences", MemoryType.INSTRUCTION, "Dec 1", pinned = true),
                    MemoryUi("2", "User trains for a half marathon in April", MemoryType.GOAL, "Dec 12")
                ),
            total = 2
        )

    @Test
    fun wide_home() = snap("wide_home")

    @Test
    fun wide_chat() = snap("wide_chat", openChat, open = "1")

    @Test
    @Config(qualifiers = "w1280dp-h800dp-night-mdpi")
    fun wide_chat_dark() = snap("wide_chat_dark", openChat, darkTheme = true, open = "1")

    @Test
    @Config(qualifiers = "zh-rCN-$WIDE")
    fun wide_chat_zh() = snap("wide_chat_zh", openChat, open = "1")

    @Test
    fun wide_chat_fontScale2() = snap("wide_chat_font2x", openChat, fontScale = 2f, open = "1")

    @Test
    fun wide_memory() = snap("wide_memory", MemoryKey)

    @Test
    fun wide_settings() {
        open = true
        snap("wide_settings", SettingsKey, MemorySettingsKey)
    }

    @Test
    fun wide_settings_empty() = snap("wide_settings_empty", SettingsKey)
}

private val Options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f))

/** A tablet on its side. */
const val WIDE = "w1280dp-h800dp-mdpi"
