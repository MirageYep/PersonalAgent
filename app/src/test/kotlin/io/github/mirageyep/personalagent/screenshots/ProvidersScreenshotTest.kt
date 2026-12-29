package io.github.mirageyep.personalagent.screenshots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.core.qr.QrCodes
import io.github.mirageyep.personalagent.data.catalog.CatalogParser
import io.github.mirageyep.personalagent.domain.llm.ConnectionStatus
import io.github.mirageyep.personalagent.domain.llm.ConnectionTestResult
import io.github.mirageyep.personalagent.domain.llm.RemoteModel
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.LongPromptPrice
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.ModelSource
import io.github.mirageyep.personalagent.domain.model.PresetAuth
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.model.ProviderOptions
import io.github.mirageyep.personalagent.domain.model.ProviderPreset
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.provider.CapabilityResolver
import io.github.mirageyep.personalagent.domain.provider.DraftError
import io.github.mirageyep.personalagent.domain.provider.DraftField
import io.github.mirageyep.personalagent.domain.provider.HeaderDraft
import io.github.mirageyep.personalagent.domain.provider.ImportError
import io.github.mirageyep.personalagent.domain.provider.ImportReader
import io.github.mirageyep.personalagent.domain.provider.ImportResult
import io.github.mirageyep.personalagent.domain.provider.ModelEntry
import io.github.mirageyep.personalagent.domain.provider.ModelMerge
import io.github.mirageyep.personalagent.domain.provider.ModelsCode
import io.github.mirageyep.personalagent.domain.provider.ProviderDraft
import io.github.mirageyep.personalagent.domain.provider.ProviderValidator
import io.github.mirageyep.personalagent.domain.provider.TransferCodec
import io.github.mirageyep.personalagent.domain.provider.withCode
import io.github.mirageyep.personalagent.domain.provider.withFormat
import io.github.mirageyep.personalagent.feature.attachments.PlusMenu
import io.github.mirageyep.personalagent.feature.modes.ModeUi
import io.github.mirageyep.personalagent.feature.providers.AddProviderContent
import io.github.mirageyep.personalagent.feature.providers.ExportQrContent
import io.github.mirageyep.personalagent.feature.providers.ImportScreen
import io.github.mirageyep.personalagent.feature.providers.ImportUiState
import io.github.mirageyep.personalagent.feature.providers.ModelDraft
import io.github.mirageyep.personalagent.feature.providers.ModelEditorScreen
import io.github.mirageyep.personalagent.feature.providers.ModelEditorUiState
import io.github.mirageyep.personalagent.feature.providers.ModelPickerContent
import io.github.mirageyep.personalagent.feature.providers.ModelRowUi
import io.github.mirageyep.personalagent.feature.providers.ModelsScreen
import io.github.mirageyep.personalagent.feature.providers.ModelsUiState
import io.github.mirageyep.personalagent.feature.providers.PickerUi
import io.github.mirageyep.personalagent.feature.providers.ProviderCardUi
import io.github.mirageyep.personalagent.feature.providers.ProviderEditorScreen
import io.github.mirageyep.personalagent.feature.providers.ProviderEditorUiState
import io.github.mirageyep.personalagent.feature.providers.ProvidersScreen
import io.github.mirageyep.personalagent.feature.providers.ProvidersUiState
import io.github.mirageyep.personalagent.feature.providers.ScanCamera
import io.github.mirageyep.personalagent.feature.providers.ScanHint
import io.github.mirageyep.personalagent.feature.providers.ScanScreen
import io.github.mirageyep.personalagent.feature.providers.ScanUiState
import io.github.mirageyep.personalagent.feature.switcher.EffortPicker
import io.github.mirageyep.personalagent.feature.switcher.ModelPicker
import io.github.mirageyep.personalagent.feature.switcher.SwitcherChoice
import io.github.mirageyep.personalagent.feature.switcher.SwitcherGroup
import io.github.mirageyep.personalagent.feature.switcher.SwitcherModel
import io.github.mirageyep.personalagent.feature.switcher.SwitcherUiState
import io.github.mirageyep.personalagent.testing.assertEverythingIsLabelled
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Goldens for the Phase 4 screens (models & providers, editor, switcher, import). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class ProvidersScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun snap(
        name: String,
        darkTheme: Boolean = false,
        fontScale: Float? = null,
        sheet: Boolean = false,
        before: () -> Unit = {},
        content: @Composable () -> Unit
    ) {
        composeRule.setContent {
            CupcakeTheme(darkTheme = darkTheme, reduceMotion = true) {
                val body: @Composable () -> Unit = {
                    if (sheet) {
                        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            content()
                        }
                    } else {
                        content()
                    }
                }
                if (fontScale == null) {
                    body()
                } else {
                    CompositionLocalProvider(
                        LocalDensity provides Density(LocalDensity.current.density, fontScale),
                        content = body
                    )
                }
            }
        }
        before()
        composeRule.assertEverythingIsLabelled(name)
        composeRule.onRoot().captureRoboImage("src/test/screenshots/$name.png", roborazziOptions = Options)
    }

    private val now = 1_765_620_000_000L
    private val cards =
        listOf(
            ProviderCardUi(
                "a", "Anthropic", ApiFormat.ANTHROPIC_MESSAGES, "api.anthropic.com", true, 4, false,
                ConnectionTestResult(ConnectionStatus.OK, 142, 9, null, null, "OK", now - 120_000), false
            ),
            ProviderCardUi(
                "b", "Home Ollama", ApiFormat.OPENAI_CHAT, "192.168.1.20:11434", false, 3, false,
                ConnectionTestResult(
                    ConnectionStatus.UNREACHABLE,
                    null,
                    null,
                    null,
                    null,
                    "Connection refused",
                    now - 3_600_000
                ),
                false
            ),
            ProviderCardUi("c", "OpenRouter", ApiFormat.OPENAI_CHAT, "openrouter.ai", false, 0, true, null, false)
        )
    private val providers =
        ProvidersUiState(
            loading = false,
            cards = cards,
            defaultModelName = "Claude Sonnet 5.5",
            now = now,
            canTestAll = true
        )

    @Composable
    private fun Providers(state: ProvidersUiState = providers) = ProvidersScreen(
        state, {}, {}, {}, {}, {}, {}, {}, {}, {}, { _, _ -> }, {}, { _, _ -> }, {}, {}, {}, {}
    )

    @Test
    fun providers_light() = snap("providers_light") { Providers() }

    @Test
    @Config(qualifiers = PHONE_NIGHT)
    fun providers_dark() = snap("providers_dark", darkTheme = true) { Providers() }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun providers_zh() = snap("providers_zh") { Providers() }

    @Test
    fun providers_font2x() = snap("providers_font2x", fontScale = 2f) { Providers() }

    @Test
    fun providers_testing_all() = snap("providers_testing_all") {
        val relay = ConnectionTestResult(ConnectionStatus.NO_MODEL_LIST, null, null, null, null, "404", now)
        Providers(
            providers.copy(
                cards =
                    listOf(
                        cards[0].copy(lastTest = cards[0].lastTest?.copy(at = now)),
                        cards[1].copy(testing = true),
                        cards[2].copy(name = "Relay", host = "relay.example", needsKey = false, lastTest = relay)
                    ),
                testingAll = true
            )
        )
    }

    @Test
    fun providers_empty() = snap("providers_empty") { Providers(ProvidersUiState(loading = false, now = now)) }

    @Test
    @Config(qualifiers = "w411dp-h1400dp-xhdpi")
    fun add_provider_light() = snap("add_provider_light", sheet = true) {
        val presets = CatalogParser.presets(File("src/main/assets/presets/providers.json").readText()).presets
        AddProviderContent(presets.filterNot { it.hidden }, {}, {}, {}, {}, {})
    }

    private val editor =
        ProviderEditorUiState(
            loading = false,
            isNew = false,
            presetName = "OpenRouter",
            keyHelpUrl = "https://openrouter.ai/keys",
            draft =
                ProviderDraft(
                    presetId = "openrouter",
                    name = "OpenRouter",
                    baseUrl = "https://openrouter.ai/api/v1",
                    hasStoredKey = true,
                    storedKeyLast4 = "3fa2",
                    headers = listOf(
                        HeaderDraft("X-Title", "Cupcake"),
                        HeaderDraft("X-Team-Token", "", secret = true, hasStoredSecret = true)
                    )
                ),
            testResult = ConnectionTestResult(ConnectionStatus.OK, 214, 366, null, null, "OK", now - 30_000),
            now = now
        )

    @Composable
    private fun Editor(state: ProviderEditorUiState = editor, advanced: Boolean = false) =
        ProviderEditorScreen(state, {}, { _, _ -> }, {}, {}, {}, {}, {}, initiallyAdvanced = advanced)

    @Test
    @Config(qualifiers = "w411dp-h1200dp-xhdpi")
    fun editor_light() = snap("editor_light") { Editor() }

    @Test
    @Config(qualifiers = "w411dp-h1900dp-night-xhdpi")
    fun editor_advanced_dark() = snap("editor_advanced_dark", darkTheme = true) { Editor(advanced = true) }

    @Test
    @Config(qualifiers = "zh-rCN-w411dp-h1200dp-xhdpi")
    fun editor_zh() = snap("editor_zh") { Editor() }

    @Test
    @Config(qualifiers = "w411dp-h1900dp-xhdpi")
    fun provider_editor_anthropic_advanced() = snap("provider_editor_anthropic_advanced") {
        Editor(
            editor.copy(
                presetName = "Anthropic",
                keyHelpUrl = "https://console.anthropic.com/settings/keys",
                draft =
                    ProviderDraft(
                        presetId = "anthropic",
                        name = "Anthropic",
                        apiFormat = io.github.mirageyep.personalagent.domain.model.ApiFormat.ANTHROPIC_MESSAGES,
                        baseUrl = "https://api.anthropic.com",
                        authScheme = io.github.mirageyep.personalagent.domain.model.AuthScheme.X_API_KEY,
                        hasStoredKey = true,
                        storedKeyLast4 = "9c41"
                    )
            ),
            advanced = true
        )
    }

    private val responsesEditor =
        editor.copy(
            presetName = "OpenAI",
            keyHelpUrl = "https://platform.openai.com/api-keys",
            draft =
                ProviderDraft(
                    presetId = "openai",
                    name = "OpenAI",
                    apiFormat = ApiFormat.OPENAI_RESPONSES,
                    baseUrl = "https://api.openai.com/v1",
                    hasStoredKey = true,
                    storedKeyLast4 = "7d1e"
                )
        )

    @Test
    @Config(qualifiers = "w411dp-h1700dp-xhdpi")
    fun provider_editor_responses_advanced() =
        snap("provider_editor_responses_advanced") { Editor(responsesEditor, advanced = true) }

    @Test
    @Config(qualifiers = "zh-rCN-w411dp-h1700dp-xhdpi")
    fun provider_editor_responses_advanced_zh() =
        snap("provider_editor_responses_advanced_zh") { Editor(responsesEditor, advanced = true) }

    @Test
    @Config(qualifiers = "w411dp-h1200dp-xhdpi")
    fun provider_editor_switch_hint() = snap("provider_editor_switch_hint") {
        Editor(responsesEditor.copy(draft = responsesEditor.draft.copy(apiFormat = ApiFormat.OPENAI_CHAT)))
    }

    private val geminiEditor =
        editor.copy(
            presetName = "Google Gemini",
            keyHelpUrl = "https://aistudio.google.com/apikey",
            draft =
                ProviderDraft(
                    presetId = "gemini",
                    name = "Google Gemini",
                    apiFormat = ApiFormat.GEMINI_INTERACTIONS,
                    baseUrl = "https://generativelanguage.googleapis.com/v1beta",
                    authScheme = AuthScheme.X_GOOG_API_KEY,
                    hasStoredKey = true,
                    storedKeyLast4 = "52b8"
                )
        )

    @Test
    @Config(qualifiers = "w411dp-h1500dp-xhdpi")
    fun provider_editor_gemini() = snap("provider_editor_gemini") { Editor(geminiEditor, advanced = true) }

    @Test
    @Config(qualifiers = "zh-rCN-w411dp-h1500dp-xhdpi")
    fun provider_editor_gemini_zh() = snap("provider_editor_gemini_zh") { Editor(geminiEditor, advanced = true) }

    @Test
    @Config(qualifiers = "w411dp-h1200dp-xhdpi")
    fun provider_editor_switch_gemini() = snap("provider_editor_switch_gemini") {
        Editor(geminiEditor.copy(draft = geminiEditor.draft.withFormat(ApiFormat.OPENAI_CHAT)))
    }

    @Test
    fun editor_errors() = snap("editor_errors") {
        Editor(
            ProviderEditorUiState(
                loading = false,
                draft = ProviderDraft.custom(ApiFormat.OPENAI_CHAT).copy(baseUrl = "http://api.example.com/v1"),
                errors = mapOf(
                    DraftField.NAME to DraftError.REQUIRED,
                    DraftField.BASE_URL to DraftError.INSECURE_HTTP,
                    DraftField.API_KEY to DraftError.REQUIRED
                ),
                now = now
            )
        )
    }

    private fun model(
        id: String,
        name: String,
        caps: ModelCapabilities,
        ctx: Int?,
        price: ModelPricing?,
        order: Int,
        fav: Boolean = false,
        enabled: Boolean = true
    ) = CapabilityResolver.newModel(
        CapabilityResolver.resolve(
            id
        ).copy(displayName = name, capabilities = caps, contextWindow = ctx, pricing = price),
        "m$order",
        "a",
        ModelSource.PRESET,
        order,
        0
    )
        .copy(favorite = fav, enabled = enabled)

    private val vrt =
        ModelCapabilities(
            vision = true,
            reasoning = true,
            tools = true,
            reasoningEfforts = listOf(
                ReasoningEffort.LOW,
                ReasoningEffort.MEDIUM,
                ReasoningEffort.HIGH,
                ReasoningEffort.MAX
            )
        )
    private val savedModels =
        listOf(
            model("claude-sonnet-5-5", "Claude Sonnet 5.5", vrt, 1_000_000, ModelPricing(2.0, 10.0), 0, fav = true),
            model("claude-opus-5-5", "Claude Opus 5.5", vrt, 1_000_000, ModelPricing(4.0, 20.0), 1, fav = true),
            model("claude-haiku-5-5", "Claude Haiku 5.5", vrt, 1_000_000, ModelPricing(0.1, 0.5), 2),
            model(
                "claude-legacy-4",
                "Claude Legacy 4",
                ModelCapabilities(tools = true),
                200_000,
                null,
                3,
                enabled = false
            )
        )

    @Test
    fun models_light() = snap("models_light") {
        ModelsScreen(
            ModelsUiState(
                loading = false,
                providerName = "Anthropic",
                rows = savedModels.map {
                    ModelRowUi(
                        it,
                        it.modelId == "claude-sonnet-5-5",
                        it.modelId == "claude-legacy-4"
                    )
                }
            ),
            {}, {}, {}, { _, _ -> }, {}, {}, { _, _ -> }, {}, {}, {}, { _, _ -> }, {}, {}
        )
    }

    @Test
    @Config(qualifiers = "w411dp-h1000dp-xhdpi")
    fun picker_light() = snap("picker_light", sheet = true) {
        val remote =
            listOf(
                RemoteModel("claude-sonnet-5-5", "Claude Sonnet 5.5", 1_000_000, 128_000, vrt, null),
                RemoteModel("claude-opus-5-5", "Claude Opus 5.5", 1_000_000, 128_000, vrt, null),
                RemoteModel("claude-fable-5-2", "Claude Fable 5.2", 1_000_000, 128_000, vrt, ModelPricing(8.0, 40.0))
            )
        val items = ModelMerge.buildPicker(savedModels.take(2) + savedModels.last(), remote, emptyList(), emptyList())
        ModelPickerContent(
            PickerUi(
                loading = false,
                items = items,
                selected = items.filter {
                    it.selected
                }.map { it.modelId }.toSet()
            ),
            {},
            { _, _ -> },
            {}
        )
    }

    private val switcher =
        run {
            fun sm(
                ref: String,
                name: String,
                provider: String,
                caps: ModelCapabilities,
                ctx: Int?,
                price: ModelPricing?
            ) = SwitcherModel(ref, name, ref, provider, caps, ctx, price)
            val sonnet = sm("s", "Claude Sonnet 5.5", "Anthropic", vrt, 1_000_000, ModelPricing(2.0, 10.0))
            val opus = sm("o", "Claude Opus 5.5", "Anthropic", vrt, 1_000_000, ModelPricing(4.0, 20.0))
            val haiku = sm("h", "Claude Haiku 5.5", "Anthropic", vrt, 1_000_000, ModelPricing(0.1, 0.5))
            val qwen = sm("q", "qwen3-30b", "Home Ollama", ModelCapabilities(tools = true), 32_768, null)
            SwitcherUiState(
                loading = false,
                favorites = listOf(sonnet, opus),
                recents = listOf(qwen),
                groups = listOf(
                    SwitcherGroup("a", "Anthropic", listOf(opus, sonnet, haiku)),
                    SwitcherGroup("b", "Home Ollama", listOf(qwen))
                ),
                default = SwitcherChoice("s", vrt.reasoningEfforts, ReasoningEffort.HIGH)
            )
        }

    /** A bubble opens in its own window, so the whole screen is captured. */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun snapBubble(name: String, darkTheme: Boolean = false, content: @Composable () -> Unit) {
        composeRule.setContent {
            CupcakeTheme(darkTheme = darkTheme, reduceMotion = true) {
                Surface(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.BottomStart) { content() }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.assertEverythingIsLabelled(name)
        captureScreenRoboImage("src/test/screenshots/$name.png", roborazziOptions = Options)
    }

    @Composable
    private fun Models(state: SwitcherUiState, selected: String? = "s", name: String? = "Claude Sonnet 5.5") =
        ModelPicker(state, selected, name, expanded = true, onExpandedChange = {}, onSelect = {}, onManage = {})

    @Test
    fun model_bubble_light() = snapBubble("model_bubble_light") { Models(switcher) }

    @Test
    fun model_bubble_dark() = snapBubble("model_bubble_dark", darkTheme = true) { Models(switcher) }

    @Test
    fun model_bubble_empty() =
        snapBubble("model_bubble_empty") { Models(SwitcherUiState(loading = false), selected = null, name = null) }

    @Test
    fun effort_bubble() = snapBubble("effort_bubble") {
        EffortPicker(vrt.reasoningEfforts, ReasoningEffort.HIGH, null, expanded = true, {}, onSelect = {})
    }

    private val turbo = ReasoningEffort.of("turbo")!!

    /** Nothing is chosen, so the chip names the model's own default, exactly as it is sent. */
    @Test
    fun effort_bubble_default() = snapBubble("effort_bubble_default") {
        EffortPicker(listOf(ReasoningEffort.LOW, turbo), null, turbo, expanded = true, {}, onSelect = {})
    }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE_NIGHT")
    fun effort_bubble_default_zh() = snapBubble("effort_bubble_default_zh", darkTheme = true) {
        EffortPicker(listOf(ReasoningEffort.LOW, turbo), null, turbo, expanded = true, {}, onSelect = {})
    }

    /** A new endpoint of one's own, with levels that only its API knows. */
    private val withModels =
        ProviderEditorUiState(
            loading = false,
            draft =
                ProviderDraft(
                    name = "Relay",
                    baseUrl = "https://relay.example/v1",
                    models =
                        listOf(
                            ModelEntry("my-model-1", "My model", listOf(ReasoningEffort.LOW, turbo), turbo),
                            ModelEntry("claude-opus-5-6", "Claude Opus 5.6", vrt.reasoningEfforts),
                            ModelEntry("small-1")
                        )
                )
        )

    private fun openModel() {
        composeRule.onNodeWithText("My model", substring = true).performClick()
    }

    private fun code(text: String) = withModels.copy(draft = withModels.draft.withCode(text)).let { s ->
        s.copy(errors = ProviderValidator.validate(s.draft).filterKeys { it == DraftField.MODELS })
    }

    @Test
    @Config(qualifiers = "w411dp-h1700dp-xhdpi")
    fun provider_models() = snap("provider_models", before = ::openModel) { Editor(withModels) }

    @Test
    @Config(qualifiers = "w411dp-h1700dp-night-xhdpi")
    fun provider_models_dark() = snap("provider_models_dark", darkTheme = true) { Editor(withModels) }

    @Test
    @Config(qualifiers = "zh-rCN-w411dp-h1700dp-xhdpi")
    fun provider_models_zh() = snap("provider_models_zh", before = ::openModel) { Editor(withModels) }

    @Test
    @Config(qualifiers = "w411dp-h2600dp-xhdpi")
    fun provider_models_font2x() =
        snap("provider_models_font2x", fontScale = 2f, before = ::openModel) { Editor(withModels) }

    @Test
    @Config(qualifiers = "w411dp-h1500dp-xhdpi")
    fun provider_models_code() = snap("provider_models_code") {
        Editor(code(ModelsCode.write(withModels.draft.models)))
    }

    @Test
    @Config(qualifiers = "w411dp-h1300dp-night-xhdpi")
    fun provider_models_code_wrong() = snap("provider_models_code_wrong", darkTheme = true) {
        val text = ModelsCode.write(withModels.draft.models.take(1)).replace("thinkingLevels", "levels")
        Editor(code(text).let { it.copy(draft = it.draft.copy(savedModels = it.draft.models)) })
    }

    @Test
    @Config(qualifiers = "zh-rCN-w411dp-h1300dp-xhdpi")
    fun provider_models_code_empty_zh() = snap("provider_models_code_empty_zh") { Editor(code("")) }

    private fun modelPage(reasoning: Boolean): ModelEditorUiState {
        val model = savedModels.first()
        val draft =
            ModelDraft.from(model).copy(
                reasoning = reasoning,
                levels = listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.MAX, ReasoningEffort.AUTO),
                defaultLevel = ReasoningEffort.HIGH
            )
        return ModelEditorUiState(loading = false, modelId = model.modelId, draft = draft, original = draft)
    }

    @Test
    @Config(qualifiers = "w411dp-h1100dp-xhdpi")
    fun model_page() = snap("model_page") { ModelEditorScreen(modelPage(reasoning = true), {}, {}, {}) }

    @Test
    @Config(qualifiers = "w411dp-h1100dp-xhdpi")
    fun model_page_long_prompt() = snap("model_page_long_prompt") {
        val model =
            savedModels[2].copy(
                pricing = ModelPricing(0.1, 0.5, 0.01, 0.125, LongPromptPrice(100_000, 5.0, 5.0)),
                pricingUpdatedAt = 1_797_940_800_000
            )
        val draft = ModelDraft.from(model).copy(reasoning = false)
        ModelEditorScreen(
            ModelEditorUiState(false, false, model.modelId, draft, draft, model.pricingUpdatedAt),
            {},
            {},
            {}
        )
    }

    @Test
    fun model_page_reasoning_off() = snap("model_page_reasoning_off") {
        ModelEditorScreen(modelPage(reasoning = false), {}, {}, {})
    }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun model_page_zh() = snap("model_page_zh") { ModelEditorScreen(modelPage(reasoning = false), {}, {}, {}) }

    @Test
    fun plus_bubble() {
        snapBubble("plus_bubble_closed") {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomEnd) {
                PlusMenu(
                    onImage = {},
                    onFile = {},
                    terminal = true,
                    onTerminal = {},
                    personaName = "Coder",
                    incognito = false
                )
            }
        }
        composeRule.onNodeWithContentDescription("Add to message").performClick()
        composeRule.waitForIdle()
        composeRule.assertEverythingIsLabelled("plus_bubble")
        @OptIn(ExperimentalRoborazziApi::class)
        captureScreenRoboImage("src/test/screenshots/plus_bubble.png", roborazziOptions = Options)
    }

    /** Scrolled to its end, where the modes are. */
    @Test
    fun plus_bubble_modes() {
        snapBubble("plus_bubble_closed") {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomEnd) {
                PlusMenu(
                    onImage = {},
                    onFile = {},
                    terminal = false,
                    onTerminal = {},
                    personaName = "Coder",
                    incognito = false,
                    modes =
                        listOf(
                            ModeUi(
                                "1",
                                "Deep work",
                                "Coder",
                                "Claude Opus 5.5",
                                effort = ReasoningEffort.HIGH,
                                current = true
                            ),
                            ModeUi("2", "Quick answers", model = "Claude Haiku 5.5", modelOff = true),
                            ModeUi("3", "Everyday")
                        )
                )
            }
        }
        composeRule.onNodeWithContentDescription("Add to message").performClick()
        composeRule.onNodeWithText("Manage modes").performScrollTo()
        composeRule.waitForIdle()
        composeRule.assertEverythingIsLabelled("plus_bubble_modes")
        @OptIn(ExperimentalRoborazziApi::class)
        captureScreenRoboImage("src/test/screenshots/plus_bubble_modes.png", roborazziOptions = Options)
    }

    private val openRouter =
        ProviderValidator.toProvider(
            ProviderDraft.fromPreset(
                ProviderPreset(
                    "openrouter",
                    "OpenRouter",
                    "aggregator",
                    ApiFormat.OPENAI_CHAT,
                    "https://openrouter.ai/api/v1",
                    PresetAuth(AuthScheme.BEARER)
                )
            ),
            "p",
            0,
            0,
            0
        )

    private fun export(vararg providers: Pair<Provider, List<ModelConfig>>) =
        TransferCodec.export(providers.toList(), "2026-12-13T10:00:00Z")

    @Test
    fun import_light() = snap("import_light") {
        val ollama =
            openRouter.copy(
                name = "Home Ollama",
                baseUrl = "http://192.168.1.20:11434/v1",
                authScheme = AuthScheme.NONE,
                options = ProviderOptions()
            )
        val json = export(openRouter to savedModels.take(2), ollama to emptyList())
        ImportScreen(ImportUiState(TransferCodec.parse(json)), {}, {}, {})
    }

    @Test
    fun import_failed() = snap("import_failed") {
        ImportScreen(ImportUiState(ImportResult.Failed(ImportError.UNSUPPORTED_VERSION)), {}, {}, {})
    }

    @Composable
    private fun ExportQr() =
        ExportQrContent(checkNotNull(QrCodes.encode(TransferCodec.toDeepLink(export(openRouter to savedModels)))))

    @Test
    fun export_qr_light() = snap("export_qr_light", sheet = true) { ExportQr() }

    @Test
    fun export_qr_dark() = snap("export_qr_dark", darkTheme = true, sheet = true) { ExportQr() }

    @Test
    fun export_qr_font2x() = snap("export_qr_font2x", fontScale = 2f, sheet = true) { ExportQr() }

    @Test
    fun import_gone() = snap("import_gone") {
        ImportScreen(ImportUiState(ImportResult.Failed(ImportError.GONE)), {}, {}, {})
    }

    private fun link(params: String) = ImportReader.read(
        "ccswitch://v1/import?resource=provider&apiKey=sk-test-relay-4321&$params",
        presets = emptyList(),
        catalog = emptyList()
    )

    @Composable
    private fun Scan(state: ScanUiState) = ScanScreen(state, {}, {}, {}, {}, {}, {}) { Box(it.background(Color.Gray)) }

    @Test
    fun scan_light() = snap("scan_light") { Scan(ScanUiState(ScanCamera.ON, light = false)) }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land-420dpi")
    fun scan_landscape() =
        snap("scan_landscape") { Scan(ScanUiState(ScanCamera.ON, light = true, hint = ScanHint.NOT_IMPORT)) }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun scan_denied_zh() = snap("scan_denied_zh") { Scan(ScanUiState(ScanCamera.DENIED)) }

    @Test
    fun scan_no_camera() = snap("scan_no_camera", fontScale = 2f) {
        Scan(ScanUiState(ScanCamera.NONE, hint = ScanHint.SEVERAL))
    }

    @Test
    fun import_key_light() = snap("import_key_light") {
        val link = link("app=claude&name=Example+AI&endpoint=https://api.example.com,https://eu.example.com&model=m")
        ImportScreen(ImportUiState(link), {}, {}, {})
    }

    /** Everything that can be said about a link at once, after the key could not be stored. */
    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun import_key_zh() = snap("import_key_zh") {
        val link = link("app=gemini&name=示例中转&endpoint=http://relay.example")
        ImportScreen(ImportUiState(link, keyFailed = true), {}, {}, {})
    }

    @Test
    fun import_key_off() = snap("import_key_off", fontScale = 2f) {
        ImportScreen(ImportUiState(link("app=codex&name=Relay&endpoint=https://relay.example"), saveKey = false), {
        }, {}, {})
    }
}

private val Options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f))
