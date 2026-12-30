package io.github.mirageyep.personalagent.feature.providers

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.llm.ConnectionStatus
import io.github.mirageyep.personalagent.domain.llm.ConnectionTestResult
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.provider.DraftError
import io.github.mirageyep.personalagent.domain.provider.DraftField
import io.github.mirageyep.personalagent.domain.provider.ModelEntry
import io.github.mirageyep.personalagent.domain.provider.ProviderDraft
import io.github.mirageyep.personalagent.domain.provider.asCode
import io.github.mirageyep.personalagent.domain.provider.asRows
import io.github.mirageyep.personalagent.domain.provider.withNewModel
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

    private var state by mutableStateOf(ProviderEditorUiState())

    private fun show(
        start: ProviderEditorUiState,
        onFormat: (ApiFormat) -> Unit = {},
        onEdit: (DraftField?, (ProviderDraft) -> ProviderDraft) -> Unit = {
                _,
                _
            ->
        }
    ) {
        state = start
        rule.setContent {
            CupcakeTheme(reduceMotion = true) {
                ProviderEditorScreen(
                    state,
                    onEdit = onEdit,
                    onFormat = onFormat,
                    onSave = {},
                    onTest = {},
                    onPasteKey = {},
                    onOpenKeyHelp = {}
                )
            }
        }
    }

    private val saved = ModelEntry("saved-1", "Saved", listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH))

    /** The section on models with a view model's answers. */
    private fun models(start: ProviderDraft): () -> ProviderDraft {
        var draft by mutableStateOf(start)
        val known = { id: String -> ModelEntry(id) }
        rule.setContent {
            CupcakeTheme(reduceMotion = true) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ModelsSection(
                        draft,
                        showProblem = true,
                        onEdit = { _, change -> draft = change(draft) },
                        onAdd = { draft = draft.withNewModel(known) },
                        onShowCode = { on -> draft = if (on) draft.asCode(known) else draft.asRows() }
                    )
                }
            }
        }
        return { draft }
    }

    @Test
    fun `a model gets a level of one's own in the form, and the code says the same`() {
        val draft = models(ProviderDraft())
        rule.onNodeWithText("No models yet.", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Model ID").performTextInput("mine")
        rule.onNodeWithText("Add").performClick()
        assertThat(draft().models).containsExactly(ModelEntry("mine"))

        // The new model is open, ready for its levels.
        rule.onNodeWithText("Thinking: not set", substring = true).assertIsDisplayed()
        rule.onNodeWithText("high").performClick()
        rule.onNodeWithText("Other value").performTextInput("turbo")
        rule.onAllNodesWithText("Add")[0].performClick()
        rule.onAllNodesWithText("turbo")[1].performScrollTo().performClick() // the default
        rule.onNodeWithText("Thinking: high · turbo. Default: turbo", substring = true).assertExists()
        val turbo = ReasoningEffort.of("turbo")!!
        assertThat(draft().models).containsExactly(ModelEntry("mine", "", listOf(ReasoningEffort.HIGH, turbo), turbo))

        rule.onNodeWithText("Code").performScrollTo().performClick()
        rule.onNodeWithText("\"thinkingLevels\": [\"high\", \"turbo\"]", substring = true).assertIsDisplayed()
    }

    @Test
    fun `a saved model can be changed but not removed, a new one can`() {
        val draft = models(ProviderDraft(models = listOf(saved, ModelEntry("new-1")), savedModels = listOf(saved)))
        rule.onNodeWithText("Saved", substring = true).performClick()
        rule.onNodeWithText("Thinking levels").assertIsDisplayed()
        rule.onNodeWithText("Remove this model").assertDoesNotExist()
        rule.onNodeWithText("new-1", substring = true).performScrollTo().performClick()
        rule.onNodeWithText("Remove this model").performScrollTo().performClick()
        assertThat(draft().models).containsExactly(saved)
    }

    @Test
    fun `a long list is short at first, and a model that is added can be seen`() {
        val draft = models(ProviderDraft(models = List(9) { ModelEntry("model-$it") }))
        rule.onNodeWithText("model-6", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Show all 9 models").assertIsDisplayed()
        rule.onNodeWithText("Model ID").performTextInput("mine")
        rule.onNodeWithText("Model ID").performImeAction()
        assertThat(draft().models.last().id).isEqualTo("mine")
        rule.onNodeWithText("mine", substring = true).assertExists()
        rule.onNodeWithText("model-8", substring = true).assertExists()
    }

    @Test
    fun `code with a mistake says what is wrong and stays`() {
        val draft = models(ProviderDraft(models = listOf(saved), savedModels = listOf(saved)))
        rule.onNodeWithText("Code").performClick()
        rule.onNodeWithText("Saved models that are missing here stay as they are.", substring = true).assertExists()
        rule.onNodeWithText("Models as JSON").performTextReplacement("""[{"id": "a", "levels": ["low"]}]""")
        rule.onNodeWithText("There is no field “levels”.", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Form").performClick()
        assertThat(draft().modelsCode).isNotNull()

        rule.onNodeWithText("Models as JSON").performTextReplacement("""[{"id": "a", "thinkingLevels": ["own"]}]""")
        rule.onNodeWithText("Form").performClick()
        rule.onNodeWithText("Thinking: own", substring = true).assertIsDisplayed()
        // What the code left out is still there.
        rule.onNodeWithText("Saved", substring = true).assertIsDisplayed()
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
    @Config(qualifiers = "w411dp-h500dp")
    fun `when Save is refused, the first mistake comes into sight, wherever it is`() {
        fun refuse(vararg errors: Pair<DraftField, DraftError>) {
            state = state.copy(errors = errors.toMap(), refused = state.refused + 1)
            rule.waitForIdle()
        }

        fun assertInSight(text: String) {
            val message = rule.onNodeWithText(text, substring = true, useUnmergedTree = true)
            assertThat(message.getBoundsInRoot()).isEqualTo(message.getUnclippedBoundsInRoot())
            message.assertIsDisplayed()
        }
        show(ProviderEditorUiState(loading = false, draft = draft.copy(modelsCode = "[")))

        // Under Advanced, which was closed.
        refuse(DraftField.TIMEOUT to DraftError.OUT_OF_RANGE)
        assertInSight("Between 10 and 3600 seconds")
        refuse(DraftField.NAME to DraftError.REQUIRED, DraftField.TIMEOUT to DraftError.OUT_OF_RANGE)
        assertInSight("Required")
        refuse(DraftField.MODELS to DraftError.INVALID_JSON, DraftField.HEADERS to DraftError.DUPLICATE_HEADER)
        assertInSight("line 1")
        refuse(DraftField.HEADERS to DraftError.DUPLICATE_HEADER)
        assertInSight("Each header can appear once")
    }

    @Test
    fun `test result row states`() {
        fun result(status: ConnectionStatus) =
            ConnectionTestResult(status, 214, 366, null, null, "HTTP 500: upstream down", 1_000)
        rule.setContent {
            CupcakeTheme(reduceMotion = true) {
                Column {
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
