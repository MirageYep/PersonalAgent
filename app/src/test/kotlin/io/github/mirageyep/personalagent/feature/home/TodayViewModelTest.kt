package io.github.mirageyep.personalagent.feature.home

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.ChatMode
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.GenerationDefaults
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.testing.ChatWorld
import io.github.mirageyep.personalagent.testing.FakeTextFileReader
import io.github.mirageyep.personalagent.testing.testMode
import io.github.mirageyep.personalagent.testing.testModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

/** What Home shows is what the next chat gets: persona, model and thinking level. */
@OptIn(ExperimentalCoroutinesApi::class)
class TodayViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val personas = BuiltinPersonas.all(0)
    private lateinit var w: ChatWorld
    private lateinit var vm: TodayViewModel

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    /** Takes low, high and [top], and cannot think less than low. */
    private fun levelsUpTo(top: ReasoningEffort) = ModelCapabilities(
        reasoning = true,
        reasoningEfforts = listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH, top),
        canDisableReasoning = false
    )

    /** Two models: "claude" goes up to max, "gemini" stops at xhigh. */
    private suspend fun TestScope.home(settings: AppSettings, vararg modes: ChatMode) {
        w = ChatWorld(this, settings) { currentTime }
        w.models.saveModels(
            listOf(
                testModel("claude", capabilities = levelsUpTo(ReasoningEffort.MAX)),
                testModel("gemini", capabilities = levelsUpTo(ReasoningEffort.XHIGH))
            )
        )
        w.modes.saveModes(modes.toList())
        vm =
            TodayViewModel(
                w.providers,
                w.models,
                w.personas,
                w.modes,
                w.profile,
                w.settings,
                w.store,
                FakeTextFileReader(),
                w.coordinator,
                w.journal
            )
        backgroundScope.launch { vm.data.collect {} }
    }

    private fun TestScope.shown(): ReasoningEffort? {
        runCurrent()
        assertThat(vm.data.value.loading).isFalse()
        return vm.data.value.effort
    }

    /** Starts a chat from Home and returns the level in its request, which is always the one that the chip names. */
    private fun TestScope.sent(): ReasoningEffort? {
        runCurrent()
        val chip = vm.data.value.run { effort ?: defaultEffort }
        vm.start("Hi")
        advanceUntilIdle()
        val level = w.gateway.streamed.last().second.reasoningEffort
        assertThat(chip).isEqualTo(level)
        return level
    }

    /** Starts a chat from Home and returns how it was saved. */
    private fun TestScope.started(): Conversation {
        vm.start("Hi")
        advanceUntilIdle()
        return w.conversations.conversations.value.values.last()
    }

    private fun Conversation.target() = Triple(personaId, modelOverrideRef, effortOverride)

    private fun current() = vm.data.value.modes.filter { it.current }.map { it.id }

    @Test
    fun `a level chosen for one model is not shown for a model without it`() = runTest(dispatcher) {
        home(AppSettings(activeModelRef = "claude"))
        vm.setEffort(ReasoningEffort.MAX)
        assertThat(shown()).isEqualTo(ReasoningEffort.MAX)

        vm.setModel("gemini")
        assertThat(shown()).isNull()
        assertThat(sent()).isNull()

        vm.setModel("claude")
        assertThat(shown()).isEqualTo(ReasoningEffort.MAX)
        assertThat(sent()).isEqualTo(ReasoningEffort.MAX)
    }

    @Test
    fun `a persona's level that the model does not offer gives way to the one in Settings`() = runTest(dispatcher) {
        home(AppSettings(activeModelRef = "gemini", defaultEffort = ReasoningEffort.LOW))
        w.personas.savePersona(personas.first { it.isDefault }.copy(defaultEffort = ReasoningEffort.MAX))
        assertThat(shown()).isEqualTo(ReasoningEffort.LOW)
        assertThat(sent()).isEqualTo(ReasoningEffort.LOW)
    }

    @Test
    fun `a level chosen here is not shown once a persona brings a model without it`() = runTest(dispatcher) {
        home(AppSettings(activeModelRef = "claude"))
        val coach = personas.first { it.id == BuiltinPersonas.COACH_ID }.copy(preferredModelRef = "gemini")
        w.personas.savePersona(coach)
        vm.setEffort(ReasoningEffort.MAX)
        assertThat(shown()).isEqualTo(ReasoningEffort.MAX)

        vm.setPersona(coach.id)
        assertThat(shown()).isNull()
        assertThat(sent()).isNull()
    }

    @Test
    fun `Default stays Default, and means the persona's own level`() = runTest(dispatcher) {
        home(AppSettings(activeModelRef = "claude", defaultEffort = ReasoningEffort.MAX))
        w.personas.savePersona(personas.first { it.isDefault }.copy(defaultEffort = ReasoningEffort.HIGH))
        assertThat(shown()).isEqualTo(ReasoningEffort.HIGH)

        vm.setEffort(null)
        assertThat(shown()).isNull()
        assertThat(sent()).isEqualTo(ReasoningEffort.HIGH)
    }

    @Test
    fun `a level of the user's own is shown as it is written, also when it is only the model's default`() =
        runTest(dispatcher) {
            home(AppSettings(activeModelRef = "mine"))
            val turbo = ReasoningEffort.of("Turbo-2")!!
            val caps = ModelCapabilities(reasoning = true, reasoningEfforts = listOf(turbo, ReasoningEffort.LOW))
            w.models.saveModels(
                listOf(testModel("mine", capabilities = caps, defaults = GenerationDefaults(reasoningEffort = turbo)))
            )
            assertThat(shown()).isNull()
            assertThat(vm.data.value.defaultEffort).isEqualTo(turbo)
            assertThat(vm.data.value.efforts).containsExactly(turbo, ReasoningEffort.LOW).inOrder()
            assertThat(sent()).isEqualTo(turbo)

            // One level comes from Settings, and "Default" goes back to the model's.
            vm.setEffort(ReasoningEffort.LOW)
            assertThat(sent()).isEqualTo(ReasoningEffort.LOW)
            assertThat(shown()).isEqualTo(ReasoningEffort.LOW)
            assertThat(vm.data.value.defaultEffort).isEqualTo(turbo)
            vm.setEffort(null)
            assertThat(shown()).isNull()
            assertThat(sent()).isEqualTo(turbo)
        }

    @Test
    fun `a mode sets persona, model and level for the next chat only, and no setting`() = runTest(dispatcher) {
        val settings = AppSettings(activeModelRef = "claude", defaultEffort = ReasoningEffort.HIGH)
        val coach = BuiltinPersonas.COACH_ID
        home(settings, testMode("deep", coach, "gemini", ReasoningEffort.XHIGH), testMode("mine", sortOrder = 1))
        vm.setIncognito(true)
        assertThat(shown()).isEqualTo(ReasoningEffort.HIGH)
        assertThat(current()).containsExactly("mine")

        vm.setMode("deep")
        assertThat(shown()).isEqualTo(ReasoningEffort.XHIGH)
        val data = vm.data.value
        assertThat(
            listOf(data.persona?.id, data.modelRef, data.incognito)
        ).containsExactly(coach, "gemini", true).inOrder()
        assertThat(current()).containsExactly("deep")
        val first = started()
        assertThat(first.target()).isEqualTo(Triple(coach, "gemini", ReasoningEffort.XHIGH))
        assertThat(first.incognito).isTrue()
        assertThat(w.settings.settings.value).isEqualTo(settings)

        assertThat(shown()).isEqualTo(ReasoningEffort.HIGH)
        assertThat(current()).containsExactly("mine")
        assertThat(started().target()).isEqualTo(Triple(BuiltinPersonas.COMPANION_ID, null, null))
    }

    @Test
    fun `what a mode leaves empty follows the defaults, whatever was chosen before`() = runTest(dispatcher) {
        home(
            AppSettings(activeModelRef = "claude", defaultEffort = ReasoningEffort.HIGH),
            testMode("deep", BuiltinPersonas.COACH_ID, "gemini", ReasoningEffort.XHIGH),
            testMode("mine")
        )
        vm.setMode("deep")
        vm.setMode("mine")
        assertThat(shown()).isEqualTo(ReasoningEffort.HIGH)
        assertThat(vm.data.value.modelRef).isEqualTo("claude")
        assertThat(started().target()).isEqualTo(Triple(BuiltinPersonas.COMPANION_ID, null, null))
    }

    @Test
    fun `a message sent right after a mode was chosen uses it`() = runTest(dispatcher) {
        home(AppSettings(activeModelRef = "claude"), testMode("deep", modelRef = "gemini"))
        w.modes.lookupMs = 20
        vm.setMode("deep")
        assertThat(started().modelOverrideRef).isEqualTo("gemini")
    }

    @Test
    fun `a model picked here gives way when the default is changed elsewhere`() = runTest(dispatcher) {
        home(AppSettings(activeModelRef = "claude"), testMode("mine"))
        // It wins over the persona's own model, and also became the default.
        w.personas.savePersona(personas.first { it.isDefault }.copy(preferredModelRef = "claude"))
        vm.setModel("gemini")
        shown()
        assertThat(vm.data.value.modelRef to current()).isEqualTo("gemini" to emptyList<String>())
        assertThat(w.settings.settings.value.activeModelRef).isEqualTo("gemini")

        // From the tile or Settings.
        w.settings.update { it.withActiveModel("claude") }
        shown()
        assertThat(vm.data.value.modelRef to current()).isEqualTo("claude" to listOf("mine"))
        assertThat(started().modelOverrideRef).isNull()

        // The next pick counts again.
        vm.setModel("gemini")
        assertThat(started().modelOverrideRef).isEqualTo("gemini")
    }

    @Test
    fun `a mode's model stays when the default changes`() = runTest(dispatcher) {
        home(AppSettings(activeModelRef = "claude"), testMode("deep", modelRef = "gemini"))
        vm.setModel("claude")
        vm.setMode("deep")
        w.settings.update { it.copy(activeModelRef = null) }
        shown()
        assertThat(vm.data.value.modelRef).isEqualTo("gemini")
        assertThat(started().modelOverrideRef).isEqualTo("gemini")
    }

    @Test
    fun `Terminal mode follows a mode's persona unless it was switched here`() = runTest(dispatcher) {
        home(AppSettings(activeModelRef = "claude"), testMode("code", BuiltinPersonas.CODER_ID), testMode("mine"))
        vm.setMode("code")
        shown()
        assertThat(vm.data.value.terminal).isTrue()
        vm.setMode("mine")
        shown()
        assertThat(vm.data.value.terminal).isFalse()

        vm.setTerminal(false)
        vm.setMode("code")
        shown()
        assertThat(vm.data.value.terminal).isFalse()
        assertThat(started().toolsEnabled).isFalse()
    }

    @Test
    fun `a persona or model deleted after it was chosen here is not saved with the chat`() = runTest(dispatcher) {
        home(AppSettings(activeModelRef = "claude"), testMode("fox", "fox", "gemini"))
        w.personas.savePersona(personas.first { it.isDefault }.copy(id = "fox", isDefault = false))
        vm.setMode("fox")
        shown()
        assertThat(vm.data.value.persona?.id).isEqualTo("fox")

        w.personas.deletePersona("fox")
        w.models.deleteModel("gemini")
        assertThat(started().target()).isEqualTo(Triple(BuiltinPersonas.COMPANION_ID, null, null))
        assertThat(w.gateway.streamed.single().first.model.id).isEqualTo("claude")
    }
}
