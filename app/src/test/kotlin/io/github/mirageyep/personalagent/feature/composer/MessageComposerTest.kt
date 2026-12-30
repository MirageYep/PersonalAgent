package io.github.mirageyep.personalagent.feature.composer

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.component.ComposerPanelState
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.core.ui.LocalPageCovered
import io.github.mirageyep.personalagent.domain.media.PhotoAccess
import io.github.mirageyep.personalagent.domain.media.RecentPhoto
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.feature.attachments.DraftImages
import io.github.mirageyep.personalagent.feature.attachments.ImageUi
import io.github.mirageyep.personalagent.feature.home.Greeting
import io.github.mirageyep.personalagent.feature.home.TodayScreen
import io.github.mirageyep.personalagent.feature.home.TodayUiState
import io.github.mirageyep.personalagent.feature.modes.ModeUi
import io.github.mirageyep.personalagent.feature.switcher.ModelSheetActions
import io.github.mirageyep.personalagent.feature.switcher.ModelSheetContent
import io.github.mirageyep.personalagent.feature.switcher.ModelSheetState
import io.github.mirageyep.personalagent.feature.switcher.SwitcherGroup
import io.github.mirageyep.personalagent.feature.switcher.SwitcherModel
import io.github.mirageyep.personalagent.feature.switcher.SwitcherUiState
import kotlin.math.roundToInt
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The capsule, the panel under its plus and the sheet of its model (DEC-044). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class MessageComposerTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val levels = listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.MAX)

    private fun model(ref: String, name: String) =
        SwitcherModel(ref, name, ref, "Anthropic", ModelCapabilities(reasoningEfforts = levels), null, null)

    private val models =
        SwitcherUiState(
            loading = false,
            groups =
                listOf(
                    SwitcherGroup(
                        "a",
                        "Anthropic",
                        listOf(model("h", "Claude Haiku 5.5"), model("o", "Claude Opus 5.6"))
                    )
                )
        )

    private var state by mutableStateOf(
        ComposerUiState(
            modelName = "Claude Haiku 5.5",
            target = ModelSheetState(models, "h", levels, ReasoningEffort.MAX),
            vision = true,
            photos =
                RecentPhotosUi(
                    PhotoAccess.ALL,
                    List(12) {
                        RecentPhoto("content://pictures/$it", 1_798_416_000_000L - it)
                    }
                )
        )
    )
    private val panel = ComposerPanelState()
    private val draft = TextFieldState()
    private var covered by mutableStateOf(false)
    private var sheet by mutableStateOf(false)
    private val log = mutableListOf<String>()
    private lateinit var focus: FocusManager

    private val actions =
        ComposerActions(
            onSend = { log += "send $it" },
            target =
                ModelSheetActions(
                    onModel = { log += "model $it" },
                    onEffort = { log += "level ${it?.value}" },
                    onMode = { log += "mode $it" },
                    onManageModels = { log += "models" }
                ),
            onPickImages = { log += "images" },
            onPickFiles = { log += "files" },
            onShowPhotos = { log += "show" },
            onAllowPhotos = { log += "allow" },
            onPhoto = { log += "photo ${it.substringAfterLast('/')}" },
            onTerminal = { log += "terminal $it" },
            onPersona = { log += "persona" },
            onIncognito = { log += "incognito $it" },
            onOpenNotes = { log += "notes" },
            onOpenMemory = { log += "memory" }
        )

    private fun launch(reduceMotion: Boolean = true) = rule.setContent {
        CupcakeTheme(reduceMotion = reduceMotion) {
            focus = LocalFocusManager.current
            CompositionLocalProvider(LocalPageCovered provides covered) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    MessageComposer(
                        draft,
                        state,
                        actions,
                        "Message…",
                        panel = panel,
                        modelSheet = sheet,
                        onModelSheet = { sheet = it }
                    )
                }
            }
        }
    }

    private val field get() = rule.onNode(hasSetTextAction())
    private val send get() = rule.onNodeWithContentDescription("Send")
    private val plus get() = rule.onNodeWithContentDescription("Add to message")
    private val pill get() = rule.onNodeWithContentDescription("Model: Claude Haiku 5.5, thinking level: max")

    private fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    @Test
    fun `a tap stretches the capsule and shows the model and its level, and it goes back when nothing was written`() {
        launch()
        pill.assertDoesNotExist()
        val atRest = send.getUnclippedBoundsInRoot().right
        val hint = field.getUnclippedBoundsInRoot().left
        field.performClick()
        pill.assertIsDisplayed()
        rule.onNodeWithText("Haiku 5.5", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("Max", useUnmergedTree = true).assertExists()
        // Both ends move out by the same.
        val out = send.getUnclippedBoundsInRoot().right - atRest
        assertThat(out).isGreaterThan(24.dp)
        assertThat((hint - field.getUnclippedBoundsInRoot().left).value).isWithin(1f).of(out.value)

        field.performTextInput("Hi")
        rule.runOnIdle { focus.clearFocus() }
        rule.waitForIdle()
        pill.assertIsDisplayed()
        send.assertIsEnabled().performClick()
        assertThat(log).containsExactly("send Hi")
        field.performTextClearance()
        rule.runOnIdle { focus.clearFocus() }
        rule.waitForIdle()
        pill.assertDoesNotExist()
        assertThat(send.getUnclippedBoundsInRoot().right).isEqualTo(atRest)
    }

    @Test
    fun `the plus turns by an eighth as far as the panel has risen`() {
        rule.mainClock.autoAdvance = false
        launch(reduceMotion = false)
        rule.mainClock.advanceTimeByFrame()
        val density = rule.activity.resources.displayMetrics.density
        fun lift() = rule.activity.window.decorView.height - send.getUnclippedBoundsInRoot().bottom.value * density
        plus.performClick()
        // The capsule stretches at the same time, so first let that be over: then only the panel moves.
        rule.mainClock.advanceTimeBy(1_000)
        val open = lift()
        assertThat(panel.turn.value).isEqualTo(1f)
        assertThat(panel.height).isGreaterThan((180 * density).roundToInt())
        rule.onNodeWithContentDescription("Close").performClick()
        val seen = mutableListOf<Float>()
        repeat(12) {
            rule.mainClock.advanceTimeByFrame()
            val turn = panel.turn.value
            seen += turn
            // The capsule may shrink meanwhile, which moves its buttons a little.
            assertThat(open - lift()).isWithin(24 * density).of(panel.height * (1f - turn))
        }
        assertThat(seen.count { it > 0.02f && it < 0.98f }).isAtLeast(5)
        assertThat(seen).isInOrder(reverseOrder<Float>())
        rule.mainClock.advanceTimeBy(1_000)
        assertThat(panel.turn.value).isEqualTo(0f)
    }

    @Test
    fun `the panel has the pictures and below them seven things in order, and Back closes only the panel`() {
        launch()
        plus.performClick()
        rule.waitForIdle()
        assertThat(log).containsExactly("show")
        val names = listOf("Image", "File", "Terminal", "Persona", "Incognito", "Notes", "Memory")
        val tops = names.map { rule.onNodeWithText(it).getUnclippedBoundsInRoot() }
        assertThat(tops.map { it.left.value }).isInStrictOrder()
        assertThat(tops.map { it.top }.toSet()).hasSize(1)
        val picture = rule.onNode(isPicture(chosen = false) and isFirst).getUnclippedBoundsInRoot()
        assertThat(picture.bottom).isLessThan(tops.first().top)
        rule.onNodeWithText("Memory").performScrollTo().assertIsDisplayed()

        back()
        assertThat(rule.activity.isFinishing).isFalse()
        rule.onNodeWithText("Memory").assertDoesNotExist()
        plus.assertIsDisplayed()
    }

    private fun isPicture(chosen: Boolean) = SemanticsMatcher("a picture, chosen: $chosen") {
        val description = it.config.getOrElseNullable(SemanticsProperties.ContentDescription) { null }
        val on = it.config.getOrElseNullable(SemanticsProperties.ToggleableState) { null }
        description?.singleOrNull()?.startsWith("Picture from") == true &&
            on == androidx.compose.ui.state.ToggleableState(chosen)
    }

    /** The leftmost one. */
    private val isFirst = SemanticsMatcher("the first") { it.boundsInRoot.left < 40 * it.layoutInfo.density.density }

    @Test
    fun `a tap on a picture attaches it while the panel stays open`() {
        launch()
        plus.performClick()
        rule.onNode(isPicture(chosen = false) and isFirst).performClick()
        assertThat(log).containsExactly("show", "photo 0").inOrder()
        state =
            state.copy(images = DraftImages(listOf(ImageUi("0.jpg", "/none")), sources = setOf("content://pictures/0")))
        rule.waitForIdle()
        rule.onNode(isPicture(chosen = true)).assertIsOn().performClick()
        assertThat(log.last()).isEqualTo("photo 0")
        send.assertIsEnabled()

        // No room for more: the chosen one can only be taken out.
        val full = List(8) { ImageUi("$it.jpg", "/none") }
        state = state.copy(images = DraftImages(full, sources = setOf("content://pictures/0")))
        rule.waitForIdle()
        rule.onNode(isPicture(chosen = true)).assertIsEnabled()
        rule.onAllNodes(isPicture(chosen = false)).fetchSemanticsNodes().forEach {
            assertThat(SemanticsProperties.Disabled in it.config).isTrue()
        }
    }

    @Test
    fun `a picture that was just taken begins the row`() {
        launch()
        plus.performClick()
        rule.waitForIdle()
        val taken = RecentPhoto("content://pictures/new", 1_798_416_060_000L)
        state = state.copy(photos = state.photos.copy(photos = listOf(taken) + state.photos.photos.orEmpty()))
        rule.waitForIdle()
        rule.onNode(isPicture(chosen = false) and isFirst).performClick()
        assertThat(log.last()).isEqualTo("photo new")
    }

    @Test
    fun `the pictures are read again when somebody comes back to the open panel`() {
        launch()

        fun leaveAndComeBack() {
            rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
            rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            rule.waitForIdle()
        }
        leaveAndComeBack()
        assertThat(log).isEmpty()
        plus.performClick()
        rule.waitForIdle()
        assertThat(log).containsExactly("show")
        leaveAndComeBack()
        assertThat(log).containsExactly("show", "show")
    }

    @Test
    fun `in a window that is far too narrow nothing breaks`() {
        state = state.copy(terminal = true, incognito = true)
        var width by mutableStateOf(220.dp)
        rule.setContent {
            CupcakeTheme(reduceMotion = true) {
                Box(Modifier.width(width)) { MessageComposer(draft, state, actions, "Message…", panel = panel) }
            }
        }
        plus.assertIsDisplayed()
        for (narrow in listOf(150.dp, 60.dp, 10.dp, 0.dp)) {
            width = narrow
            rule.waitForIdle()
        }
        width = 220.dp
        rule.waitForIdle()
        plus.assertIsDisplayed()
    }

    @Test
    fun `switches leave the panel open, and what leads elsewhere closes it`() {
        launch()
        plus.performClick()
        rule.onNodeWithText("Terminal").assertIsOff().performClick()
        assertThat(log.last()).isEqualTo("terminal true")
        assertThat(panel.isOpen).isTrue()
        state = state.copy(terminal = true)
        rule.waitForIdle()
        // It is on, and stands above the text with a way to turn it off.
        rule.onNodeWithContentDescription("Terminal mode on. Turn off").performClick()
        assertThat(log.last()).isEqualTo("terminal false")
        rule.onNodeWithText("Incognito").performClick()
        assertThat(log.last()).isEqualTo("incognito true")

        for ((name, did) in listOf(
            "Image" to "images",
            "File" to "files",
            "Persona" to "persona",
            "Notes" to "notes",
            "Memory" to "memory"
        )) {
            if (!panel.isOpen) plus.performClick()
            rule.onNodeWithText(name).performScrollTo().performClick()
            rule.waitForIdle()
            assertThat(log.last()).isEqualTo(did)
            assertThat(panel.isOpen).isFalse()
        }
    }

    @Test
    fun `without access the panel asks for it, and a model that cannot see says so`() {
        state = state.copy(photos = RecentPhotosUi(), vision = false)
        launch()
        plus.performClick()
        rule.onNodeWithText("Show pictures").performClick()
        assertThat(log.last()).isEqualTo("allow")
        rule.onNodeWithText("Image").performClick()
        rule.waitForIdle()
        // No picker opens: the reason stands above the panel, as long as that is open.
        assertThat(log.last()).isEqualTo("allow")
        val reason = rule.onNodeWithText("Claude Haiku 5.5 is listed as text only.", substring = true)
        reason.assertIsDisplayed()

        // Only some pictures: others can be chosen at the end of the row.
        state = state.copy(photos = RecentPhotosUi(PhotoAccess.SOME, listOf(RecentPhoto("content://pictures/1", 1))))
        rule.onNodeWithText("Choose more").performClick()
        assertThat(log.count { it == "allow" }).isEqualTo(2)
        back()
        reason.assertDoesNotExist()
        plus.performClick()
        reason.assertDoesNotExist()
        rule.onNode(isPicture(chosen = false)).performClick()
        reason.assertIsDisplayed()
        assertThat(log.none { it.startsWith("photo") }).isTrue()
    }

    @Test
    fun `the panel closes when another page comes over it, or when the field is tapped`() {
        launch()
        plus.performClick()
        rule.waitForIdle()
        assertThat(panel.isOpen).isTrue()
        covered = true
        rule.waitForIdle()
        assertThat(panel.isOpen).isFalse()
        covered = false
        plus.performClick()
        field.performClick()
        rule.waitForIdle()
        assertThat(panel.isOpen).isFalse()
    }

    @Test
    fun `the sheet chooses the model and the level, and stays open for both`() {
        state = state.copy(target = state.target.copy(modes = listOf(ModeUi("1", "Deep work", current = true))))
        launch()
        field.performClick()
        pill.performClick()
        rule.onNodeWithText("Deep work").assertIsSelected()
        rule.onNodeWithText("Claude Haiku 5.5").assertIsSelected()
        rule.onNodeWithText("max").assertIsSelected()
        rule.onNodeWithText("Claude Opus 5.6").performClick()
        rule.onNodeWithText("high").performClick()
        rule.onNodeWithText("Default").performClick()
        assertThat(log).containsExactly("model o", "level high", "level null").inOrder()
        assertThat(sheet).isTrue()

        // A model without levels says so.
        state = state.copy(target = state.target.copy(efforts = emptyList(), effort = null))
        rule.onNodeWithText("This model has no levels to choose from.").assertIsDisplayed()
        rule.onNodeWithContentDescription("Manage models").performClick()
        rule.waitForIdle()
        assertThat(log.last()).isEqualTo("models")
        assertThat(sheet).isFalse()
    }

    @Test
    fun `in a long list the sheet opens at the model in use, and the search stays above it`() {
        val many = List(60) { model("m$it", "Model number $it") }
        val long = SwitcherUiState(loading = false, groups = listOf(SwitcherGroup("a", "Anthropic", many)))
        state = state.copy(target = state.target.copy(models = long, modelRef = "m44"))
        launch()
        sheet = true
        rule.onNodeWithText("Model number 44").assertIsDisplayed().assertIsSelected()
        rule.onNodeWithText("Model number 0").assertDoesNotExist()

        // What is tapped stays where it is, although the choice changes.
        val before = rule.onNodeWithText("Model number 46").assertIsDisplayed().getUnclippedBoundsInRoot()
        rule.onNodeWithText("Model number 46").performClick()
        state = state.copy(target = state.target.copy(modelRef = "m46"))
        rule.waitForIdle()
        assertThat(rule.onNodeWithText("Model number 46").getUnclippedBoundsInRoot()).isEqualTo(before)

        rule.onNodeWithText("Search").assertIsDisplayed().performTextInput("number 7")
        rule.onNodeWithText("Model number 7").assertIsDisplayed()
        rule.onNodeWithText("Model number 46").assertDoesNotExist()
    }

    @Test
    fun `the sheet does not stay scrolled when the model is in sight once the keyboard has gone`() {
        val many = List(60) { model("m$it", "Model number $it") }
        val long = SwitcherUiState(loading = false, groups = listOf(SwitcherGroup("a", "Anthropic", many)))
        var height by mutableStateOf(420.dp)
        rule.setContent {
            CupcakeTheme(reduceMotion = true) {
                Box(Modifier.height(height)) {
                    ModelSheetContent(state.target.copy(models = long, modelRef = "m5"), ModelSheetActions())
                }
            }
        }
        rule.onNodeWithText("Model number 5").assertIsDisplayed()
        rule.onNodeWithText("Model number 0").assertDoesNotExist()
        height = 800.dp
        rule.waitForIdle()
        rule.onNodeWithText("Model number 5").assertIsDisplayed()
        rule.onNodeWithText("Model number 0").assertIsDisplayed()
    }

    /** The one on the screen, as high as [height]. */
    private fun keyboard(height: Dp) {
        rule.runOnUiThread {
            val pixels = with(rule.density) { height.roundToPx() }
            val ime = WindowInsetsCompat.Type.ime()
            val insets =
                WindowInsetsCompat.Builder().setInsets(ime, Insets.of(0, 0, 0, pixels)).setVisible(ime, pixels > 0)
            ViewCompat.dispatchApplyWindowInsets(rule.activity.window.decorView, insets.build())
        }
        rule.waitForIdle()
    }

    private fun SemanticsNodeInteraction.standsWithin(height: Dp) {
        val bounds = getUnclippedBoundsInRoot()
        assertThat(bounds.top.value).isAtLeast(0f)
        assertThat(bounds.bottom.value).isAtMost(height.value)
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land-xhdpi")
    fun `on a phone on its side the bar at the top makes room, so the text is in sight above the keyboard`() {
        val home = TodayUiState(Greeting.Evening, modelName = "Claude Haiku 5.5", needsProvider = false)
        rule.setContent { CupcakeTheme(reduceMotion = true) { TodayScreen(home, panel = panel) } }
        val chats = rule.onNodeWithContentDescription("Chats")
        chats.assertIsDisplayed()
        field.performClick()
        chats.assertIsDisplayed()

        keyboard(248.dp)
        chats.assertDoesNotExist()
        field.standsWithin(411.dp - 248.dp)
        send.standsWithin(411.dp - 248.dp)
        keyboard(0.dp)
        chats.assertIsDisplayed()

        plus.performClick()
        chats.assertDoesNotExist()
        field.standsWithin(411.dp)
        rule.onNodeWithText("Incognito").standsWithin(411.dp)
        back()
        chats.assertIsDisplayed()
    }

    @Test
    fun `without room for everything it is cut off above the text`() {
        state = state.copy(images = DraftImages(listOf(ImageUi("1", "/picture"))), terminal = true)
        rule.setContent {
            CupcakeTheme(reduceMotion = true) {
                Box(Modifier.height(330.dp), contentAlignment = Alignment.BottomCenter) {
                    MessageComposer(draft, state, actions, "Message…", panel = panel)
                }
            }
        }
        plus.performClick()
        rule.waitForIdle()
        assertThat(rule.onNodeWithContentDescription("Image 1").getUnclippedBoundsInRoot().top.value).isLessThan(0f)
        field.standsWithin(330.dp)
        send.standsWithin(330.dp)
        rule.onNodeWithText("Incognito").standsWithin(330.dp)
    }

    @Test
    fun `Send waits for a model that can answer`() {
        state = ComposerUiState()
        launch()
        field.performClick()
        rule.onNodeWithContentDescription("Model: Choose a model").assertIsDisplayed()
        field.performTextInput("Hi")
        send.assertIsNotEnabled()
        // Swiping over the empty row of a composer without pictures is nothing.
        field.performTouchInput { swipeLeft() }
    }
}
