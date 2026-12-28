package io.github.mirageyep.personalagent.feature.memory

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.memory.MeaningTest
import io.github.mirageyep.personalagent.domain.memory.MemoryVectors
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.PresetAuth
import io.github.mirageyep.personalagent.domain.model.PresetCatalog
import io.github.mirageyep.personalagent.domain.model.PresetModel
import io.github.mirageyep.personalagent.domain.model.ProviderPreset
import io.github.mirageyep.personalagent.testing.FakeLlmGateway
import io.github.mirageyep.personalagent.testing.MemCatalog
import io.github.mirageyep.personalagent.testing.MemMemories
import io.github.mirageyep.personalagent.testing.MemProviders
import io.github.mirageyep.personalagent.testing.MemSettings
import io.github.mirageyep.personalagent.testing.MemVectors
import io.github.mirageyep.personalagent.testing.testMemory
import io.github.mirageyep.personalagent.testing.testProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
class MeaningViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val small = PresetModel("small-embed", "Small", pricing = ModelPricing(0.02, 0.0))
    private val catalog =
        MemCatalog(
            PresetCatalog(
                1,
                "test",
                listOf(
                    preset("openai", "https://api.openai.com/v1"),
                    preset("home", "http://10.0.2.2/v1", local = true)
                )
            )
        )
    private val openAi =
        testProvider("p1", "OpenAI").copy(apiFormat = ApiFormat.OPENAI_CHAT, baseUrl = "https://api.openai.com/v1/")
    private val memories = MemMemories(testMemory("a", "User lives in Berlin"))
    private val settings = MemSettings()
    private val gateway = FakeLlmGateway()
    private var next = 0

    private fun preset(id: String, url: String, local: Boolean = false) = ProviderPreset(
        id = id,
        name = id,
        category = "test",
        apiFormat = ApiFormat.OPENAI_CHAT,
        baseUrl = url,
        auth = PresetAuth(AuthScheme.BEARER),
        isLocal = local,
        embeddingModels = listOf(small)
    )

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.viewModel(providers: MemProviders): MeaningViewModel {
        val vectors =
            MemoryVectors(
                MemVectors(memories),
                memories,
                settings,
                providers,
                catalog,
                gateway,
                { "n${next++}" },
                backgroundScope
            )
        return MeaningViewModel(vectors, providers, catalog).also { vm ->
            backgroundScope.launch { vm.state.collect {} }
        }
    }

    /** The test's questions and memories belong together in their order. */
    private fun fit() {
        gateway.embedding = { request, text -> FloatArray(64).also { it[request.texts.indexOf(text)] = 1f } }
    }

    @Test
    fun `models come from the address, and from the preset for a server at home`() = runTest(dispatcher) {
        val home = openAi.copy(id = "p2", presetId = "home", baseUrl = "http://192.168.1.5:11434/v1")
        val relay = openAi.copy(id = "p3", presetId = "openai", baseUrl = "https://relay.example.com/v1")
        val vm =
            viewModel(MemProviders(openAi, home, relay, testProvider("claude"), openAi.copy("off", enabled = false)))
        val shown = vm.state.value.providers.associate { p -> p.id to p.options.map { it.modelId } }
        assertThat(shown).isEqualTo(
            mapOf(
                "p1" to listOf("small-embed"),
                "p2" to listOf("small-embed"),
                "p3" to emptyList()
            )
        )
        // 1,000 chats with 100 tokens each at $0.02
        assertThat(vm.state.value.providers.first().options.single().cost).isWithin(1e-9).of(0.002)
        assertThat(vm.state.value.chosen).isNull()
    }

    @Test
    fun `a tap tests the model, and a second tap waits`() = runTest(dispatcher) {
        val vm = viewModel(MemProviders(openAi))
        val gate = CompletableDeferred<Unit>()
        gateway.embedding = { request, text ->
            gate.await()
            FloatArray(64).also { it[request.texts.indexOf(text)] = 1f }
        }
        vm.choose("p1", "small-embed")
        assertThat(vm.state.value.testing).isTrue()
        vm.choose("p1", "other")
        gate.complete(Unit)
        assertThat(vm.state.value.testing).isFalse()
        assertThat(vm.state.value.chosen).isEqualTo("p1" to "small-embed")
        assertThat(vm.state.value.ready).isEqualTo(0 to 1)
        assertThat(settings.settings.value.meaning!!.inputPerMTok).isEqualTo(0.02)
        vm.turnOff()
        assertThat(vm.state.value.chosen).isNull()
    }

    @Test
    fun `a typed model gets a row, and a failed test says so`() = runTest(dispatcher) {
        val vm = viewModel(MemProviders(openAi))
        fit()
        vm.choose("p1", " my-embed ")
        val typed = vm.state.value.providers.single().options.last()
        assertThat(typed).isEqualTo(MeaningOption("p1", "my-embed", "my-embed", null))
        gateway.embedding = { _, _ -> FloatArray(64) { 1f } }
        vm.choose("p1", "weak")
        assertThat(vm.state.value.tested to vm.state.value.problem).isEqualTo(("p1" to "weak") to MeaningTest.Weak)
        assertThat(vm.state.value.chosen).isEqualTo("p1" to "my-embed")
        vm.choose("p1", "  ")
        assertThat(vm.state.value.tested).isEqualTo("p1" to "weak")
    }
}
