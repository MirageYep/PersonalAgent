package io.github.mirageyep.personalagent.feature.modes

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.ChatMode
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.testing.MemModels
import io.github.mirageyep.personalagent.testing.MemModes
import io.github.mirageyep.personalagent.testing.MemPersonas
import io.github.mirageyep.personalagent.testing.MemProviders
import io.github.mirageyep.personalagent.testing.testMode
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ModeViewModelsTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val low = ReasoningEffort.LOW
    private val high = ReasoningEffort.HIGH
    private val max = ReasoningEffort.MAX
    private val personas = MemPersonas(BuiltinPersonas.all(0))
    private val providers = MemProviders(testProvider(), testProvider("p2", "Google", enabled = false))
    private val models =
        MemModels(
            testModel("plain", displayName = "Plain"),
            testModel("deep", displayName = "Deep", capabilities = levels(listOf(low, high))),
            testModel("deeper", displayName = "Deeper", capabilities = levels(listOf(high, max))),
            testModel("off", displayName = "Off", capabilities = levels(listOf(low, high)), enabled = false),
            testModel("dark", providerId = "p2", displayName = "Dark")
        )

    private fun levels(efforts: List<ReasoningEffort>) =
        ModelCapabilities(reasoning = true, reasoningEfforts = efforts, canDisableReasoning = false)

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.list(modes: MemModes) = ModesViewModel(modes, providers, models, personas, { 10 }).also {
        backgroundScope.launch { it.data.collect {} }
    }

    private fun editor(modes: MemModes, id: String? = null) =
        ModeEditorViewModel(id, modes, personas, models, providers, { 11 }, { "new" })

    private suspend fun MemModes.order() = observeModes().first().map { it.id to it.sortOrder }

    @Test
    fun `a new mode goes to the end, and what is not chosen stays with the defaults`() = runTest(dispatcher) {
        val modes = MemModes(testMode("a", sortOrder = 0), testMode("b", sortOrder = 4))
        val vm = editor(modes)
        assertThat(vm.state.value.isNew).isTrue()
        assertThat(vm.state.value.canSave).isFalse()
        vm.setName("   ")
        assertThat(vm.state.value.canSave).isFalse()
        var closed = false
        vm.save { closed = true }
        assertThat(closed).isFalse()
        vm.setName(" Deep work ")
        vm.setModel("deep")
        assertThat(vm.state.value.canSave).isTrue()
        vm.save { closed = true }
        assertThat(closed).isTrue()
        assertThat(modes.observeModes().first().last())
            .isEqualTo(ChatMode("new", "Deep work", null, "deep", null, sortOrder = 5, createdAt = 11, updatedAt = 11))

        val list = list(modes)
        assertThat(list.data.value)
            .isEqualTo(
                ModesData(false, listOf(ModeUi("a", "a"), ModeUi("b", "b"), ModeUi("new", "Deep work", model = "Deep")))
            )
    }

    @Test
    fun `the first mode needs no other`() = runTest(dispatcher) {
        val modes = MemModes()
        assertThat(list(modes).data.value).isEqualTo(ModesData(loading = false))
        editor(modes).run {
            setName("First")
            save {}
        }
        assertThat(modes.order()).containsExactly("new" to 0)
    }

    @Test
    fun `a second tap on Save does not close the page below as well`() = runTest(dispatcher) {
        var closed = 0
        editor(MemModes()).run {
            setName("First")
            repeat(2) { save { closed++ } }
        }
        assertThat(closed).isEqualTo(1)
    }

    @Test
    fun `editing keeps the id and the place, and knows whether something changed`() = runTest(dispatcher) {
        val coach = BuiltinPersonas.COACH_ID
        val before = testMode("a", coach, "deep", low, name = "Coach", sortOrder = 3)
        val modes = MemModes(before, testMode("b", sortOrder = 4))
        val vm = editor(modes, "a")
        val state = vm.state.value
        assertThat(state.isNew to state.changed).isEqualTo(false to false)
        assertThat(state.draft).isEqualTo(before)
        vm.setPersona(null)
        vm.setEffort(high)
        assertThat(vm.state.value.changed).isTrue()
        vm.setPersona(coach)
        vm.setEffort(low)
        assertThat(vm.state.value.changed).isFalse()
        vm.setPersona(null)
        vm.save {}
        assertThat(modes.getMode("a")).isEqualTo(before.copy(personaId = null, updatedAt = 11))
        assertThat(modes.order()).containsExactly("a" to 3, "b" to 4).inOrder()
    }

    @Test
    fun `a level stays while the model takes it, and goes back to the default when it does not`() =
        runTest(dispatcher) {
            val vm = editor(MemModes())

            fun level() = vm.state.value.draft?.effort
            assertThat(vm.state.value.target.efforts).isEqualTo(ReasoningEffort.COMMON)
            vm.setEffort(high)
            vm.setModel("deep")
            assertThat(vm.state.value.target.efforts).containsExactly(low, high).inOrder()
            assertThat(level()).isEqualTo(high)
            vm.setModel("deeper")
            assertThat(level()).isEqualTo(high)
            vm.setEffort(max)
            vm.setModel("deep")
            assertThat(level()).isNull()
            // Not back again: the choice was made for another model.
            vm.setModel("deeper")
            assertThat(level()).isNull()
            vm.setEffort(max)
            vm.setModel(null)
            assertThat(level()).isEqualTo(max)
            vm.setModel("plain")
            assertThat(level()).isNull()
            assertThat(vm.state.value.target.efforts).isEmpty()
        }

    @Test
    fun `the editor shows the level that is sent`() = runTest(dispatcher) {
        val own = ReasoningEffort.of("ultra")!!
        val modes =
            MemModes(
                testMode("model takes less now", modelRef = "deep", effort = max),
                testMode("model is gone", modelRef = "deleted", effort = own)
            )
        editor(modes, "model takes less now").run {
            assertThat(state.value.draft?.effort).isNull()
            assertThat(state.value.changed).isFalse()
            assertThat(state.value.target.efforts).containsExactly(low, high).inOrder()
        }
        // A provider's own value is in no list, and still set.
        editor(modes, "model is gone").run {
            assertThat(state.value.draft?.effort).isEqualTo(own)
            assertThat(state.value.target.efforts).isEqualTo(ReasoningEffort.COMMON + own)
        }
    }

    @Test
    fun `a model that is off is offered only to the mode that has it`() = runTest(dispatcher) {
        val modes = MemModes(testMode("a", modelRef = "off"), testMode("b", modelRef = "dark"))

        fun offered(id: String?) = editor(modes, id).state.value.models.map { it.ref to it.off }
        val on = listOf("plain" to false, "deep" to false, "deeper" to false)
        assertThat(offered(null)).isEqualTo(on)
        assertThat(offered("a")).isEqualTo(on + ("off" to true))
        assertThat(offered("b")).isEqualTo(on + ("dark" to true))
        // Still there after choosing another one, to go back to.
        val vm = editor(modes, "a")
        vm.setModel("plain")
        assertThat(vm.state.value.models.map { it.ref }).contains("off")
    }

    @Test
    fun `a long name is cut, and never in the middle of an emoji`() = runTest(dispatcher) {
        val vm = editor(MemModes())
        vm.setName("x".repeat(39) + "🦊")
        assertThat(vm.state.value.draft?.name).isEqualTo("x".repeat(39))
        vm.setName("x".repeat(38) + "🦊🦊")
        assertThat(vm.state.value.draft?.name).isEqualTo("x".repeat(38) + "🦊")
        vm.setName("x".repeat(50))
        assertThat(vm.state.value.draft?.name).isEqualTo("x".repeat(ChatMode.MAX_NAME_CHARS))
    }

    @Test
    fun `modes move one place at a time and can be deleted`() = runTest(dispatcher) {
        val modes = MemModes(testMode("a", sortOrder = 2), testMode("b", sortOrder = 5), testMode("c", sortOrder = 5))
        val vm = list(modes)
        vm.move("a", up = true)
        vm.move("c", up = false)
        vm.move("unknown", up = true)
        assertThat(modes.order()).containsExactly("a" to 2, "b" to 5, "c" to 5).inOrder()
        vm.move("c", up = true)
        assertThat(modes.order()).containsExactly("a" to 0, "c" to 1, "b" to 2).inOrder()
        vm.move("a", up = false)
        assertThat(vm.data.value.modes.map { it.id }).containsExactly("c", "a", "b").inOrder()
        // Only those that got another place were written.
        assertThat(modes.getMode("b")?.updatedAt).isEqualTo(10)
        vm.delete("a")
        assertThat(vm.data.value.modes.map { it.id }).containsExactly("c", "b").inOrder()
    }
}
