package io.github.mirageyep.personalagent.screenshots

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.media.PhotoAccess
import io.github.mirageyep.personalagent.domain.media.RecentPhoto
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.feature.attachments.DraftImages
import io.github.mirageyep.personalagent.feature.attachments.ImageUi
import io.github.mirageyep.personalagent.feature.composer.RecentPhotosUi
import io.github.mirageyep.personalagent.feature.home.Greeting
import io.github.mirageyep.personalagent.feature.home.TodayScreen
import io.github.mirageyep.personalagent.feature.home.TodayUiState
import io.github.mirageyep.personalagent.feature.modes.ModeUi
import io.github.mirageyep.personalagent.feature.switcher.SwitcherGroup
import io.github.mirageyep.personalagent.feature.switcher.SwitcherModel
import io.github.mirageyep.personalagent.feature.switcher.SwitcherUiState
import io.github.mirageyep.personalagent.navigation.HomeHost
import io.github.mirageyep.personalagent.testing.assertEverythingIsLabelled
import java.io.File
import kotlin.math.roundToInt
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Goldens of the composer on Home: at rest it is in every golden of Home, here it is in use (DEC-044). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class ComposerScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var view: View

    private fun show(state: TodayUiState, darkTheme: Boolean = false, fontScale: Float = 1f, sheet: Boolean = false) {
        composeRule.setContent {
            view = LocalView.current
            CupcakeTheme(darkTheme = darkTheme, reduceMotion = true) {
                Pictures(fontScale) { HomeHost { TodayScreen(state, modelSheet = sheet) } }
            }
        }
    }

    /** Pictures are there at once. */
    @Composable
    private fun Pictures(fontScale: Float, content: @Composable () -> Unit) = CompositionLocalProvider(
        LocalInspectionMode provides true,
        LocalDensity provides Density(LocalDensity.current.density, fontScale),
        content = content
    )

    private fun capture(name: String) {
        composeRule.waitForIdle()
        composeRule.assertEverythingIsLabelled(name)
        composeRule.onRoot().captureRoboImage("src/test/screenshots/$name.png", roborazziOptions = Options)
    }

    /** With the sheet, which is a window of its own. */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureSheet(name: String) {
        composeRule.waitForIdle()
        composeRule.assertEverythingIsLabelled(name)
        captureScreenRoboImage("src/test/screenshots/$name.png", roborazziOptions = Options)
    }

    private fun write() = composeRule.onNode(hasSetTextAction())

    private fun plus() = composeRule.onNodeWithContentDescription("Add to message")

    private val levels =
        listOf(
            ReasoningEffort.LOW,
            ReasoningEffort.MEDIUM,
            ReasoningEffort.HIGH,
            ReasoningEffort.XHIGH,
            ReasoningEffort.MAX
        )

    private val models =
        run {
            fun model(ref: String, name: String, provider: String) =
                SwitcherModel(ref, name, ref, provider, ModelCapabilities(reasoningEfforts = levels), null, null)
            val claude = listOf("Opus 5.6", "Sonnet 5.6", "Haiku 5.5").map { model(it, "Claude $it", "Anthropic") }
            SwitcherUiState(
                loading = false,
                favorites = listOf(claude[2]),
                groups =
                    listOf(
                        SwitcherGroup("a", "Anthropic", claude),
                        SwitcherGroup("o", "OpenAI", listOf(model("gpt", "GPT-6", "OpenAI"))),
                        SwitcherGroup("h", "Home Ollama", listOf(model("q", "qwen3-30b", "Home Ollama")))
                    )
            )
        }

    private val ready =
        TodayUiState(
            greeting = Greeting.Evening,
            userName = "Alex",
            modelName = "Claude Haiku 5.5",
            modelRef = "Haiku 5.5",
            models = models,
            efforts = levels,
            effort = ReasoningEffort.MAX,
            vision = true,
            personaName = "Companion",
            needsProvider = false
        )

    /** Something like a photo: sky over land. */
    private fun photo(name: String, sky: Long, light: Long, land: Long): String {
        val file = File(System.getProperty("java.io.tmpdir"), "cupcake-photo-$name.png")
        val bitmap = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, 0f, 200f, sky.toInt(), light.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 300f, 300f, paint)
        paint.shader = null
        paint.color = land.toInt()
        canvas.drawCircle(90f, 420f, 230f, paint)
        canvas.drawCircle(290f, 400f, 180f, paint)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return file.toURI().toString()
    }

    private val photos by lazy {
        listOf(
            photo("a", 0xFF7DA7C4, 0xFFF3D9B8, 0xFF50705A),
            photo("b", 0xFFE9A06B, 0xFFF6DFA9, 0xFF6B4A3A),
            photo("c", 0xFFFFFFFF, 0xFFFFFFFF, 0xFFE8E8E8),
            photo("d", 0xFF24324A, 0xFF6B7FA3, 0xFF1A2230),
            photo("e", 0xFFB9D3C0, 0xFFF0F0DC, 0xFF7E9A6A),
            photo("f", 0xFFC38D9E, 0xFFF2CFC0, 0xFF6C4A5E)
        ).mapIndexed { i, uri -> RecentPhoto(uri, 1_798_416_000_000L - i * 5_400_000L) }
    }

    private fun withPhotos(access: PhotoAccess = PhotoAccess.ALL, list: List<RecentPhoto>? = photos) =
        ready.copy(photos = RecentPhotosUi(access, list))

    @Test
    fun composer_open() {
        show(ready)
        write().performClick()
        capture("composer_open")
    }

    @Test
    @Config(qualifiers = PHONE_NIGHT)
    fun composer_open_dark() {
        show(ready, darkTheme = true)
        write().performClick()
        capture("composer_open_dark")
    }

    @Test
    fun composer_written() {
        show(ready.copy(terminal = true, incognito = true, defaultEffort = null, effort = null))
        write().performTextInput("Move my long run to Sunday, and keep Monday free. The week after that I am away.")
        capture("composer_written")
    }

    @Test
    fun plus_panel() {
        show(withPhotos())
        plus().performClick()
        capture("plus_panel")
    }

    @Test
    @Config(qualifiers = PHONE_NIGHT)
    fun plus_panel_dark() {
        val chosen = ImageUi("1", File(java.net.URI(photos[1].uri)).path)
        val state = withPhotos().copy(
            terminal = true,
            draftImages = DraftImages(listOf(chosen), sources = setOf(photos[1].uri))
        )
        show(state, darkTheme = true)
        plus().performClick()
        capture("plus_panel_dark")
    }

    @Test
    fun plus_panel_chosen() {
        val chosen = ImageUi("1", File(java.net.URI(photos[1].uri)).path)
        val state = withPhotos().copy(
            incognito = true,
            draftImages = DraftImages(listOf(chosen), sources = setOf(photos[1].uri))
        )
        show(state)
        plus().performClick()
        capture("plus_panel_chosen")
    }

    /** Before Android lets Cupcake see any pictures. */
    @Test
    fun plus_panel_ask() {
        show(ready)
        plus().performClick()
        capture("plus_panel_ask")
    }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun plus_panel_zh() {
        show(withPhotos(PhotoAccess.SOME, photos.take(2)).copy(userName = "小林"))
        composeRule.onNodeWithContentDescription("添加到消息").performClick()
        capture("plus_panel_zh")
    }

    @Test
    fun plus_panel_fontScale2() {
        show(ready, fontScale = 2f)
        plus().performClick()
        capture("plus_panel_font2x")
    }

    /** Android lets Cupcake see some of the pictures: the way to choose others has whole words. */
    @Test
    fun plus_panel_some_fontScale2() {
        show(withPhotos(PhotoAccess.SOME, photos.take(1)), fontScale = 2f)
        plus().performClick()
        capture("plus_panel_some_font2x")
    }

    /** Android's own bars, as high as on a phone on its side with a camera in the screen. */
    private fun bars() = composeRule.runOnUiThread {
        fun Dp.px() = (value * view.resources.displayMetrics.density).roundToInt()
        val insets =
            WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 52.dp.px(), 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, 24.dp.px()))
        ViewCompat.dispatchApplyWindowInsets(view, insets.build())
    }

    /** On its side a phone has room for the panel because the bar at the top goes, and the greeting with it. */
    @Test
    @Config(qualifiers = "w891dp-h411dp-land-xhdpi")
    fun plus_panel_landscape() {
        show(withPhotos())
        bars()
        plus().performClick()
        capture("plus_panel_landscape")
    }

    @Test
    fun model_sheet() {
        show(
            ready.copy(modes = listOf(ModeUi("1", "Deep work", current = true), ModeUi("2", "Quick answers"))),
            sheet = true
        )
        captureSheet("model_sheet")
    }

    @Test
    @Config(qualifiers = PHONE_NIGHT)
    fun model_sheet_dark() {
        show(ready.copy(effort = null, defaultEffort = ReasoningEffort.HIGH), darkTheme = true, sheet = true)
        captureSheet("model_sheet_dark")
    }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun model_sheet_no_levels_zh() {
        show(ready.copy(modelName = "qwen3-30b", modelRef = "q", efforts = emptyList(), effort = null), sheet = true)
        captureSheet("model_sheet_no_levels_zh")
    }

    @Test
    fun model_sheet_empty() {
        show(ready.copy(modelName = null, modelRef = null, models = SwitcherUiState(loading = false)), sheet = true)
        captureSheet("model_sheet_empty")
    }
}

private val Options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f))
