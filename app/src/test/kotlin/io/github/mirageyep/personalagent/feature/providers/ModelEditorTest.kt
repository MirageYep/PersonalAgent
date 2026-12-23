package io.github.mirageyep.personalagent.feature.providers

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.model.GenerationDefaults
import io.github.mirageyep.personalagent.domain.model.LongPromptPrice
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.testing.MemModels
import io.github.mirageyep.personalagent.testing.testModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ModelEditorTest {
    @get:Rule
    val rule = createComposeRule()

    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val thinker =
        testModel(
            capabilities =
                ModelCapabilities(
                    reasoning = true,
                    reasoningEfforts = listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH),
                    canDisableReasoning = false
                ),
            pricing = ModelPricing(2.0, 10.0, cacheReadPerMTok = 0.2),
            defaults = GenerationDefaults(reasoningEffort = ReasoningEffort.HIGH)
        )

    @Test
    fun `a draft round-trips, drops a default it no longer lists, and offering none marks the API as taking it`() {
        val draft = ModelDraft.from(thinker)
        assertThat(draft.applyTo(thinker)).isEqualTo(thinker)
        val changed = draft.copy(levels = listOf(ReasoningEffort.NONE, ReasoningEffort.of("turbo")!!), priceIn = "")
        val saved = changed.copy(priceOut = "").applyTo(thinker)
        assertThat(saved.capabilities.reasoningEfforts.map { it.value }).containsExactly("none", "turbo").inOrder()
        assertThat(saved.capabilities.canDisableReasoning).isTrue()
        assertThat(saved.defaults.reasoningEffort).isNull()
        // Prices left alone stay.
        assertThat(saved.pricing).isEqualTo(ModelPricing(cacheReadPerMTok = 0.2))
        assertThat(draft.copy(name = " ").valid).isFalse()
        assertThat(draft.copy(context = "0").valid).isFalse()
    }

    @Test
    fun `cache prices are edited, validated and emptied`() {
        val draft = ModelDraft.from(thinker)
        assertThat(draft.priceCacheRead to draft.priceCacheWrite).isEqualTo("0.2" to "")
        val set = draft.copy(priceCacheRead = "0.1", priceCacheWrite = "2.5").applyTo(thinker)
        assertThat(set.pricing).isEqualTo(ModelPricing(2.0, 10.0, cacheReadPerMTok = 0.1, cacheWritePerMTok = 2.5))
        assertThat(draft.copy(priceCacheWrite = "-1").valid).isFalse()
        assertThat(draft.copy(priceCacheRead = "x").valid).isFalse()
        val empty = draft.copy(priceIn = "", priceOut = "", priceCacheRead = "", priceCacheWrite = "")
        assertThat(empty.applyTo(thinker).pricing).isNull()
    }

    @Test
    fun `a price for long prompts survives an edit and goes with the prices it multiplies`() {
        val long = LongPromptPrice(272_000, 2.0, 1.5)
        val listed = thinker.copy(pricing = thinker.pricing!!.copy(longPrompt = long), pricingUpdatedAt = 7)
        val draft = ModelDraft.from(listed)
        assertThat(draft.applyTo(listed)).isEqualTo(listed)
        // Renaming keeps the note where the price came from; another price does not.
        assertThat(draft.copy(name = "Mine").applyTo(listed).pricingUpdatedAt).isEqualTo(7)
        val own = draft.copy(priceIn = "3").applyTo(listed)
        assertThat(own.pricing?.longPrompt to own.pricingUpdatedAt).isEqualTo(long to null)
        val removed = draft.copy(longPrompt = null).applyTo(listed)
        assertThat(removed.pricing to removed.pricingUpdatedAt).isEqualTo(thinker.pricing to null)
        assertThat(draft.copy(priceOut = "").applyTo(listed).pricing)
            .isEqualTo(ModelPricing(inputPerMTok = 2.0, cacheReadPerMTok = 0.2))
    }

    @Test
    fun `small prices are shown without an exponent`() {
        val cheap = thinker.copy(pricing = ModelPricing(0.0005, 0.12))
        val draft = ModelDraft.from(cheap)
        assertThat(draft.priceIn.toDouble()).isEqualTo(0.0005)
        assertThat(draft.priceIn).doesNotContain("E")
        assertThat(draft.applyTo(cheap)).isEqualTo(cheap)
    }

    @Test
    fun `the page shows the price for long prompts and where the price came from until it changes`() {
        val listed =
            thinker.copy(
                pricing = ModelPricing(2.0, 10.0, longPrompt = LongPromptPrice(272_000, 2.0, 1.5)),
                pricingUpdatedAt = 1_800_000_000_000
            )
        val draft = ModelDraft.from(listed)
        var state by mutableStateOf(
            ModelEditorUiState(false, false, listed.modelId, draft, draft, listed.pricingUpdatedAt)
        )
        rule.setContent {
            CupcakeTheme {
                ModelEditorScreen(state, { change -> state = state.copy(draft = state.draft?.let(change)) }, {}, {})
            }
        }
        rule.onNodeWithText("Above 272K input tokens: input and cache 2×, output 1.5×").assertExists()
        rule.onNodeWithText("Prices from models.dev, Jan 15, 2027").assertExists()
        rule.onNodeWithText("Remove").performScrollTo().performClick()
        rule.onNodeWithText("Above 272K", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Prices from models.dev", substring = true).assertDoesNotExist()
        assertThat(state.canSave).isTrue()
    }

    @Test
    fun `the page loads the model and saves what changed`() = runTest(dispatcher) {
        val models = MemModels(thinker)
        val vm = ModelEditorViewModel(thinker.id, models, Clock { 42 })
        assertThat(vm.state.value.draft?.levels).containsExactly(ReasoningEffort.LOW, ReasoningEffort.HIGH).inOrder()
        assertThat(vm.state.value.canSave).isFalse()
        vm.edit { it.copy(levels = it.levels + ReasoningEffort.AUTO) }
        assertThat(vm.state.value.canSave).isTrue()
        var closed = false
        vm.save { closed = true }
        assertThat(closed).isTrue()
        val stored = models.getModel(thinker.id)!!
        assertThat(stored.capabilities.reasoningEfforts).contains(ReasoningEffort.AUTO)
        assertThat(stored.updatedAt).isEqualTo(42)
        assertThat(vm.state.value.dirty).isFalse()
    }

    @Test
    fun `with Reasoning off the page says so, and its switch brings the levels`() {
        var state by mutableStateOf(
            ModelDraft.from(thinker).copy(reasoning = false).let {
                ModelEditorUiState(loading = false, modelId = thinker.modelId, draft = it, original = it)
            }
        )
        rule.setContent {
            CupcakeTheme {
                ModelEditorScreen(
                    state,
                    onEdit = { change -> state = state.copy(draft = state.draft?.let(change)) },
                    onSave = {},
                    onClose = {}
                )
            }
        }
        rule.onNodeWithText("Reasoning is off", substring = true).assertExists()
        rule.onNodeWithContentDescription("low, Low").assertDoesNotExist()
        rule.onNodeWithText("Save").assertIsNotEnabled()
        rule.onNodeWithText("Reasoning").performClick()
        rule.onNodeWithText("Reasoning is off", substring = true).assertDoesNotExist()
        rule.onNodeWithContentDescription("low, Low").assertExists()
        rule.onNodeWithText("Save").assertIsEnabled()
        assertThat(state.draft?.reasoning).isTrue()
    }
}
