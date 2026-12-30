package io.github.mirageyep.personalagent.feature.providers

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import io.github.mirageyep.personalagent.HiltTestActivity
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.core.qr.QrCodes
import io.github.mirageyep.personalagent.domain.llm.RemoteModel
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.navigation.CupcakeApp
import io.github.mirageyep.personalagent.testing.FakeLlmGateway
import io.github.mirageyep.personalagent.testing.FakeSecretStore
import io.github.mirageyep.personalagent.testing.save
import io.github.mirageyep.personalagent.testing.shoot
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Acceptance (PLAN §9, Phase 4): add a provider, test it, fetch models, set the default and switch, with a fake gateway. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class, qualifiers = "w411dp-h891dp")
class ProvidersFlowTest {
    @get:Rule(order = 0)
    val hilt = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<HiltTestActivity>()

    @get:Rule(order = 2)
    val tmp = TemporaryFolder()

    @Inject lateinit var gateway: FakeLlmGateway

    @Inject lateinit var secrets: FakeSecretStore

    @Inject lateinit var providers: ProviderRepository

    @Before
    fun setUp() {
        hilt.inject()
        gateway.models =
            listOf("claude-sonnet-5-5", "claude-opus-5-5", "claude-haiku-5-5", "claude-preview-x").map {
                RemoteModel(it, null, null, null, null, null)
            }
        rule.setContent { CupcakeTheme(reduceMotion = true) { CupcakeApp() } }
    }

    private fun text(t: String, substring: Boolean = false) = rule.onNodeWithText(t, substring = substring)

    /** Room and DataStore flows emit off the main thread, so wait for the UI to catch up before asserting. */
    private fun await(matcher: SemanticsMatcher) =
        rule.waitUntil(10_000) { rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun awaitText(t: String, substring: Boolean = false) = await(hasText(t, substring = substring))

    private fun awaitGone(t: String) =
        rule.waitUntil(10_000) { rule.onAllNodes(hasText(t)).fetchSemanticsNodes().isEmpty() }

    private fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    /** The photo picker returns a picture of an import code. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `a code in a picture leads to the import page, and Back does not return to the scanner`() {
        awaitText("Add a provider")
        text("Add a provider").performScrollTo().performClick()
        awaitText("No providers yet")
        text("Add a provider").performClick()
        awaitText("Scan a QR code")
        text("Scan a QR code").performScrollTo().performClick()
        // Robolectric's phone has none.
        awaitText("This device has no camera.")
        awaitGone("Paste a link or JSON")
        text("Choose a picture").performClick()

        val link = "ccswitch://v1/import?resource=provider&app=codex&name=Relay&endpoint=https://relay.example/v1"
        val picture = shoot(checkNotNull(QrCodes.encode(link)), 5.0).save(tmp.newFile())
        val picker = shadowOf(rule.activity).nextStartedActivityForResult.intent
        rule.runOnUiThread {
            shadowOf(rule.activity).receiveResult(picker, Activity.RESULT_OK, Intent().setData(Uri.parse(picture)))
        }
        awaitText("Import 1 provider")
        awaitText("relay.example · ", substring = true)
        back()
        awaitText("No providers yet")
        awaitGone("Scan a QR code")
    }

    @Test
    fun `add, test, fetch, set default and switch`() {
        // Today → Providers (empty) → add sheet → Anthropic preset.
        awaitText("Add a provider")
        text("Add a provider").performScrollTo().performClick()
        awaitText("No providers yet")
        text("Add a provider").performClick()
        awaitText("Anthropic")
        text("Anthropic").performScrollTo().performClick()

        // Editor: the key is required; enter it and save.
        awaitText("Save and choose models")
        text("Save and choose models").performScrollTo().performClick()
        awaitText("Required")
        rule.onNode(hasSetTextAction() and hasText("API key")).performTextInput("sk-test-flow-1234")
        text("Save and choose models").performScrollTo().performClick()

        // Models screen with the preset's suggestions, which the form showed too; the key went to the SecretStore only.
        awaitText("Fetch")
        awaitText("Claude Opus 5.5")
        val provider = runBlocking { providers.observeProviders().first().single() }
        assertThat(secrets.snapshot).containsEntry("provider_key:${provider.id}", "sk-test-flow-1234")
        assertThat(provider.toString()).doesNotContain("sk-test-flow-1234")

        // Fetch: the new id appears unselected; select it and save.
        text("Fetch").performClick()
        awaitText("claude-preview-x")
        text("claude-preview-x").performClick()
        text("Save (5 selected)").performClick()
        awaitGone("Choose models")
        awaitText("claude-preview-x")
        assertThat(gateway.listed.single().apiKey).isEqualTo("sk-test-flow-1234")

        // Back to the list: active card, then test the connection.
        back()
        awaitText("Active")
        text("Test").performClick()
        awaitText("Connected", substring = true)
        assertThat(gateway.tested.single().provider.id).isEqualTo(provider.id)

        // Its export as a QR code.
        rule.onNodeWithContentDescription("More options for Anthropic").performClick()
        awaitText("Duplicate")
        rule.onNode(hasText("Export") and hasAnyAncestor(isPopup())).performClick()
        awaitText("Show QR code")
        text("Show QR code").performScrollTo().performClick()
        await(hasContentDescription("QR code with the import link"))
        awaitText("The code contains no API keys.", substring = true)
        text("Scan to import").performTouchInput { swipeDown(endY = bottom + 3_000f) }
        awaitGone("Scan to import")

        // Home's capsule names the preset's default; its sheet switches to Opus and stays open for the level.
        back()
        awaitGone("Active")
        rule.onNode(hasSetTextAction()).performClick()
        await(hasContentDescription("Model: Claude Sonnet 5.5", substring = true))
        rule.onNodeWithContentDescription("Model: Claude Sonnet 5.5", substring = true).performClick()
        await(hasContentDescription("Manage models"))
        awaitText("Claude Opus 5.5")
        text("Claude Opus 5.5").performScrollTo().performClick()
        await(hasText("Claude Opus 5.5") and isSelected())
        await(hasContentDescription("Model: Claude Opus 5.5", substring = true))
        rule.onNodeWithContentDescription("Manage models").assertIsDisplayed()
    }
}
