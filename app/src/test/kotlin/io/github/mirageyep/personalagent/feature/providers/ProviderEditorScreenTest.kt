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
import io.github.mirageyep.personalagent.domain.model.ApiFormat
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
        onFormat: (ApiFormat) -> Unit = {},
        onEdit: (DraftField?, (ProviderDraft) -> ProviderDraft) -> Unit = {
                _,
                _
            ->
        }
    ) = rule.setContent {
        CupcakeTheme(reduceMotion = true) {
            ProviderEditorScreen(state, onClose = {
            }, onEdit = onEdit, onFormat = onFormat, onSave = {}, onTest = {}, onPasteKey = {}, onOpenKeyHelp = {})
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
                    TestResultRow(result(ConnectionStatus.NO_MODEL_LIST), now = 61_000)
                    TestResultRow(result(ConnectionStatus.ERROR), now = 61_000)
                }
            }
        }
        rule.onNodeWithText("Connected · 214 ms", substring = true).assertIsDisplayed()
        rule.onNodeWithText("366 models available.").assertIsDisplayed()
        rule.onNodeWithText("Needs local network access", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Allow \"local network\" access", substring = true).assertIsDisplayed()
        rule.onNodeWithText("No model list", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Check the address, or add a model by hand", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Error", substring = true).assertIsDisplayed()
        rule.onNodeWithText("HTTP 500: upstream down").assertIsDisplayed()
    }

    @Test
    fun `OpenAI's own API on the compatible format offers a one-tap switch to Responses`() {
        var format: ApiFormat? = null
        val openAi = draft.copy(name = "OpenAI", baseUrl = "https://api.openai.com/v1")
        show(ProviderEditorUiState(loading = false, draft = openAi), onFormat = { format = it })
        rule.onNodeWithText("GPT-6 models can use tools only through OpenAI Responses.").assertIsDisplayed()
        rule.onNodeWithText("Switch to OpenAI Responses").performClick()
        assertThat(format).isEqualTo(ApiFormat.OPENAI_RESPONSES)
    }

    @Test
    fun `other hosts get no switch, and the format is a dropdown of four`() {
        show(ProviderEditorUiState(loading = false, draft = draft))
        rule.onNodeWithText("Switch to OpenAI Responses").assertDoesNotExist()
        rule.onNodeWithText("Switch to Gemini").assertDoesNotExist()
        rule.onNodeWithText("OpenAI-compatible").performClick()
        rule.onNodeWithText("OpenAI Responses").assertIsDisplayed()
        rule.onNodeWithText("Anthropic").assertIsDisplayed()
        rule.onNodeWithText("Gemini").assertIsDisplayed()
    }

    private val google = "https://generativelanguage.googleapis.com/v1beta"

    @Test
    fun `Google's API on the compatible format offers a one-tap switch to Gemini`() {
        var format: ApiFormat? = null
        val old = draft.copy(name = "Google Gemini", baseUrl = "$google/openai")
        show(ProviderEditorUiState(loading = false, draft = old), onFormat = { format = it })
        rule.onNodeWithText("Google's own API shows the model's thinking and keeps it from message to message.")
            .assertIsDisplayed()
        rule.onNodeWithText("Switch to OpenAI Responses").assertDoesNotExist()
        rule.onNodeWithText("Switch to Gemini").performClick()
        assertThat(format).isEqualTo(ApiFormat.GEMINI_INTERACTIONS)
    }

    @Test
    fun `Gemini says what it cannot do, and Advanced has neither paths nor web search`() {
        val gemini = draft.copy(apiFormat = ApiFormat.GEMINI_INTERACTIONS, baseUrl = google)
        show(ProviderEditorUiState(loading = false, draft = gemini))
        rule.onNodeWithText("Switch to Gemini").assertDoesNotExist()
        rule.onNodeWithText("no Google Search", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Google may use your chats", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Advanced").performClick()
        rule.onNodeWithText("Extra JSON body").assertExists()
        for (label in listOf("Models path", "Chat path", "System prompt role", "Web search", "Web search (OpenAI)")) {
            rule.onNodeWithText(label).assertDoesNotExist()
        }
    }

    @Test
    fun `Advanced for Responses shows the models path and web search, not the chat-only fields`() {
        val responses = draft.copy(apiFormat = ApiFormat.OPENAI_RESPONSES, baseUrl = "https://api.openai.com/v1")
        show(ProviderEditorUiState(loading = false, draft = responses))
        rule.onNodeWithText("Switch to OpenAI Responses").assertDoesNotExist()
        rule.onNodeWithText("Advanced").performClick()
        rule.onNodeWithText("Models path").assertExists()
        rule.onNodeWithText("Web search (OpenAI)").assertExists()
        rule.onNodeWithText("Chat path").assertDoesNotExist()
        rule.onNodeWithText("System prompt role").assertDoesNotExist()
    }
}
