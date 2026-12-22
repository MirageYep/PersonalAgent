package io.github.mirageyep.personalagent.feature.home

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.testing.ChatWorld
import io.github.mirageyep.personalagent.testing.FakeTextFileReader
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

/** The thinking level on Home: always the one the next chat gets. */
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
    private suspend fun TestScope.home(settings: AppSettings) {
        w = ChatWorld(this, settings) { currentTime }
        w.models.saveModels(
            listOf(
                testModel("claude", capabilities = levelsUpTo(ReasoningEffort.MAX)),
                testModel("gemini", capabilities = levelsUpTo(ReasoningEffort.XHIGH))
            )
        )
        vm =
            TodayViewModel(
                w.providers,
                w.models,
                w.personas,
                w.profile,
                w.settings,
                w.store,
                FakeTextFileReader(),
                w.coordinator
            )
        backgroundScope.launch { vm.data.collect {} }
    }

    private fun TestScope.shown(): ReasoningEffort? {
        runCurrent()
        assertThat(vm.data.value.loading).isFalse()
        return vm.data.value.effort
    }

    /** Starts a chat from Home and returns the level in its request. */
    private fun TestScope.sent(): ReasoningEffort? {
        vm.start("Hi")
        advanceUntilIdle()
        return w.gateway.streamed.last().second.reasoningEffort
    }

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
}
