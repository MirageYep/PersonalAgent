package io.github.mirageyep.personalagent.feature.providers

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.llm.ConnectionStatus
import io.github.mirageyep.personalagent.domain.llm.ConnectionTestResult
import io.github.mirageyep.personalagent.domain.provider.DraftError
import io.github.mirageyep.personalagent.domain.provider.DraftField
import io.github.mirageyep.personalagent.domain.provider.ProviderDraft
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h1600dp")
class ProviderEditorScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val draft =
        ProviderDraft(
            name = "OpenRouter",
            baseUrl = "https://openrouter.ai/api/v1",
            hasStoredKey = true,
            storedKeyLast4 = "3fa2"
        )

    private fun show(
        state: ProviderEditorUiState,
        onEdit: (DraftField?, (ProviderDraft) -> ProviderDraft) -> Unit = {
                _,
                _
            ->
        }
    ) = rule.setContent {
        CupcakeTheme(reduceMotion = true) {
            ProviderEditorScreen(state, onClose = {
            }, onEdit = onEdit, onFormat = {}, onSave = {}, onTest = {}, onPasteKey = {}, onOpenKeyHelp = {})
        }
    }

    @Test
    fun `saved key shows only its last four characters and can be removed`() {
        var edited: ProviderDraft? = null
        show(ProviderEditorUiState(loading = false, isNew = false, draft = draft)) { _, t -> edited = t(draft) }
        rule.onNodeWithText("Saved key ••••3fa2. Type to replace it.").assertIsDisplayed()
        rule.onNodeWithText("Remove saved key").performClick()
        assertThat(edited!!.clearStoredKey).isTrue()
        rule.onNodeWithContentDescription("Show key").assertExists()
        rule.onNodeWithContentDescription("Paste key").assertExists()
    }

    @Test
    fun `validation errors are shown under their fields`() {
        show(
            ProviderEditorUiState(
                loading = false,
                draft = draft.copy(hasStoredKey = false, baseUrl = "http://api.example.com"),
                errors = mapOf(
                    DraftField.BASE_URL to DraftError.INSECURE_HTTP,
                    DraftField.API_KEY to DraftError.REQUIRED
                )
            )
        )
        rule.onNodeWithText(
            "Public addresses need https://. Allow plain http under Advanced to override."
        ).assertIsDisplayed()
        rule.onNodeWithText("Required").assertIsDisplayed()
    }

    @Test
    fun `test result row states`() {
        fun result(status: ConnectionStatus) =
            ConnectionTestResult(status, 214, 366, null, null, "HTTP 500: upstream down", 1_000)
        rule.setContent {
            CupcakeTheme(reduceMotion = true) {
                androidx.compose.foundation.layout.Column {
                    TestResultRow(result(ConnectionStatus.OK), now = 61_000)
                    TestResultRow(result(ConnectionStatus.LAN_PERMISSION_NEEDED), now = 61_000)
                    TestResultRow(result(ConnectionStatus.ERROR), now = 61_000)
                }
            }
        }
        rule.onNodeWithText("Connected · 214 ms", substring = true).assertIsDisplayed()
        rule.onNodeWithText("366 models available.").assertIsDisplayed()
        rule.onNodeWithText("Needs local network access", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Allow \"local network\" access", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Error", substring = true).assertIsDisplayed()
        rule.onNodeWithText("HTTP 500: upstream down").assertIsDisplayed()
    }
}
