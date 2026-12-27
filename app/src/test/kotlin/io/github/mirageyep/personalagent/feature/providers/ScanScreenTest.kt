package io.github.mirageyep.personalagent.feature.providers

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.core.qr.QrCodes
import io.github.mirageyep.personalagent.core.qr.QrPictures
import io.github.mirageyep.personalagent.testing.assertEverythingIsLabelled
import io.github.mirageyep.personalagent.testing.save
import io.github.mirageyep.personalagent.testing.shoot
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi")
class ScanScreenTest {
    @get:Rule(order = 0)
    val tmp = TemporaryFolder()

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val why = "Cupcake needs the camera to scan."
    private val taps = mutableListOf<String>()

    private fun text(t: String) = rule.onNodeWithText(t, substring = true)

    @Test
    fun `every state says what is going on and offers a picture`() {
        var state by mutableStateOf(ScanUiState(ScanCamera.ASKING))
        rule.setContent {
            CupcakeTheme(reduceMotion = true) {
                ScanScreen(
                    state = state,
                    onClose = { taps += "close" },
                    onAllow = { taps += "allow" },
                    onOpenSettings = { taps += "settings" },
                    onRetry = { taps += "retry" },
                    onLight = { taps += "light" },
                    onPicture = { taps += "picture" }
                ) { Box(it.background(Color.Gray).testTag("camera")) }
            }
        }
        val says =
            mapOf(
                ScanCamera.NONE to "This device has no camera.",
                ScanCamera.ASKING to null,
                ScanCamera.DENIED to why,
                ScanCamera.BLOCKED to why,
                ScanCamera.ON to "Point the camera at an import code",
                ScanCamera.FAILED to "The camera can't be used right now."
            )
        for (camera in ScanCamera.entries) {
            state = ScanUiState(camera, light = false)
            says.getValue(camera)?.let { text(it).assertIsDisplayed() }
            text("Choose a picture").assertIsEnabled().performClick()
            // A failed camera can come back by itself and then needs the place of its picture.
            rule.onAllNodesWithTag("camera")
                .assertCountEquals(if (camera == ScanCamera.ON || camera == ScanCamera.FAILED) 1 else 0)
            rule.onAllNodesWithContentDescription("Camera picture")
                .assertCountEquals(if (camera == ScanCamera.ON) 1 else 0)
            val light = rule.onNodeWithContentDescription("Turn on the light")
            if (camera == ScanCamera.ON) light.performClick() else light.assertDoesNotExist()
            rule.assertEverythingIsLabelled("scan $camera")
        }
        assertThat(taps).containsExactly(*Array(6) { "picture" }, "light")
        taps.clear()

        state = ScanUiState(ScanCamera.DENIED)
        text("Allow camera").performClick()
        state = ScanUiState(ScanCamera.BLOCKED)
        text("Open app settings").performClick()
        state = ScanUiState(ScanCamera.FAILED)
        text("Retry").performClick()
        state = ScanUiState(ScanCamera.ON, light = true)
        rule.onNodeWithContentDescription("Turn off the light").performClick()
        state = ScanUiState(ScanCamera.ON)
        rule.onNodeWithContentDescription("Turn on the light").assertDoesNotExist()
        rule.onNodeWithContentDescription("Back").performClick()
        assertThat(taps).containsExactly("allow", "settings", "retry", "light", "close").inOrder()

        state = ScanUiState(ScanCamera.ON, hint = ScanHint.NOT_IMPORT, reading = true)
        text("Point the camera").assertDoesNotExist()
        text("This QR code is not a provider import.")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        text("Choose a picture").assertIsNotEnabled()
    }

    /** Stands in for Android's question about the camera and for the photo picker. */
    private class Answers(private val answer: (Any?) -> Any?) :
        ActivityResultRegistry(),
        ActivityResultRegistryOwner {
        val asked = mutableListOf<Any?>()
        override val activityResultRegistry get() = this

        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?
        ) {
            asked += input
            @Suppress("UNCHECKED_CAST")
            dispatchResult(requestCode, answer(input) as O)
        }
    }

    private val found = mutableListOf<String>()

    private fun open(answers: Answers): StateRestorationTester {
        val model = ScanViewModel(QrPictures(rule.activity, Dispatchers.Default))
        return StateRestorationTester(rule).also {
            it.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides answers) {
                    CupcakeTheme(reduceMotion = true) {
                        ScanRoute(onClose = {}, onFound = { found += it }, viewModel = model)
                    }
                }
            }
        }
    }

    private fun setCamera(exists: Boolean) =
        shadowOf(rule.activity.packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, exists)

    private fun wouldAskAgain(yes: Boolean) = shadowOf(rule.activity.packageManager)
        .setShouldShowRequestPermissionRationale(Manifest.permission.CAMERA, yes)

    @Test
    fun `the camera is asked for once by itself, then on request, then in the settings`() {
        setCamera(exists = true)
        wouldAskAgain(true)
        val answers = Answers { false }
        val restoration = open(answers)
        text(why).assertIsDisplayed()
        assertThat(answers.asked).containsExactly(Manifest.permission.CAMERA)
        restoration.emulateSavedInstanceStateRestore()
        text(why).assertIsDisplayed()
        assertThat(answers.asked).hasSize(1)

        wouldAskAgain(false)
        text("Allow camera").performClick()
        assertThat(answers.asked).hasSize(2)
        text("Allow camera").assertDoesNotExist()
        text("Open app settings").performClick()
        val settings = shadowOf(rule.activity).nextStartedActivity
        assertThat(settings.action).isEqualTo(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)

        // The user may have chosen "Ask every time" there. Android asks again then, but does not say so.
        repeat(2) {
            rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
            rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            text("Allow camera").assertIsDisplayed()
        }
        assertThat(answers.asked).hasSize(2)
        text("Allow camera").performClick()
        assertThat(answers.asked).hasSize(3)
        text("Open app settings").assertIsDisplayed()
    }

    @Test
    fun `when Android would ask again, the page notices on return`() {
        setCamera(exists = true)
        wouldAskAgain(false)
        open(Answers { false })
        text("Open app settings").assertIsDisplayed()
        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        wouldAskAgain(true)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        text("Allow camera").assertIsDisplayed()
    }

    @Test
    fun `without a camera nothing is asked, and a picture is enough`() {
        setCamera(exists = false)
        val link = "personalagent://import?v=1&data=abc"
        val picture = Uri.parse(shoot(checkNotNull(QrCodes.encode(link)), 5.0).save(tmp.newFile()))
        val answers = Answers { picture }
        open(answers)
        text("This device has no camera.").assertIsDisplayed()
        assertThat(answers.asked).isEmpty()
        text("Choose a picture").performClick()
        rule.waitUntil(10_000) {
            rule.waitForIdle()
            found.isNotEmpty()
        }
        assertThat(found).containsExactly(link)
    }

    @Test
    fun `a camera that does not start leaves the page usable`() {
        setCamera(exists = true)
        shadowOf(rule.activity.application).grantPermissions(Manifest.permission.CAMERA)
        val answers = Answers { null }
        open(answers)
        // Robolectric has no camera.
        rule.waitUntil(20_000) {
            rule.onAllNodes(hasText("The camera can't be used right now.", substring = true))
                .fetchSemanticsNodes().isNotEmpty()
        }
        assertThat(answers.asked).isEmpty()
        text("Choose a picture").assertIsEnabled()
    }
}
