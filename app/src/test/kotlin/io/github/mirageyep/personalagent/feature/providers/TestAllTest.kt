package io.github.mirageyep.personalagent.feature.providers

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.domain.llm.ConnectionStatus
import io.github.mirageyep.personalagent.domain.llm.ConnectionTestResult
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.Provider
import io.github.mirageyep.personalagent.domain.repository.CatalogRepository
import io.github.mirageyep.personalagent.testing.FakeLlmGateway
import io.github.mirageyep.personalagent.testing.MemModels
import io.github.mirageyep.personalagent.testing.MemProviders
import io.github.mirageyep.personalagent.testing.MemSettings
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Before
import org.junit.Test

/** "Test all" on the providers page, and how it gets along with the cards' own Test. */
@OptIn(ExperimentalCoroutinesApi::class)
class TestAllTest {
    private val dispatcher = StandardTestDispatcher()
    private val providers = MemProviders()
    private val events = mutableListOf<ProvidersEvent>()

    /** A test goes on until [answer] ends it. Later tests of the same provider get that answer at once. */
    private val answers = mutableMapOf<String, CompletableDeferred<ConnectionStatus>>()
    private val gateway =
        FakeLlmGateway().apply {
            onTest = { answers.getOrPut(it.provider.id) { CompletableDeferred() }.await() }
        }
    private lateinit var vm: ProvidersViewModel

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private object NoCatalog : CatalogRepository {
        override suspend fun presets() = error("not needed")

        override suspend fun models() = error("not needed")
    }

    private fun provider(id: String, order: Int) = testProvider(id, id).copy(sortOrder = order)

    private fun TestScope.page(vararg list: Provider) {
        providers.rows.value = list.toList()
        val models = MemModels(testModel("m", providerId = "p2", modelId = "claude-haiku-5-5"))
        vm = ProvidersViewModel(providers, models, MemSettings(), NoCatalog, gateway, Clock { 5 }, { "new" })
        backgroundScope.launch { vm.state.collect {} }
        backgroundScope.launch { vm.eventFlow.collect { events += it } }
        runCurrent()
    }

    private fun TestScope.answer(id: String, status: ConnectionStatus = ConnectionStatus.OK) {
        answers.getOrPut(id) { CompletableDeferred() }.complete(status)
        runCurrent()
    }

    private fun testing() = vm.state.value.cards.filter { it.testing }.map { it.id }

    private fun tested() = gateway.tested.map { it.provider.id }

    private fun last(id: String) = vm.state.value.cards.single { it.id == id }.lastTest?.status

    @Test
    fun `reads the lists of all that can be tested, three at once and in the order of the cards`() =
        runTest(dispatcher) {
            page(
                provider("p6", 7),
                provider("local", 8).copy(authScheme = AuthScheme.NONE, hasApiKey = false),
                provider("off", 0).copy(enabled = false),
                provider("no key", 1).copy(hasApiKey = false),
                *(5 downTo 1).map { provider("p$it", 1 + it) }.toTypedArray()
            )
            assertThat(vm.state.value.canTestAll to vm.state.value.testingAll).isEqualTo(true to false)
            vm.testAll()
            vm.testAll() // a second tap starts nothing
            runCurrent()
            assertThat(vm.state.value.testingAll).isTrue()
            assertThat(testing()).containsExactly("p1", "p2", "p3").inOrder()
            answer("p2")
            assertThat(testing()).containsExactly("p1", "p3", "p4").inOrder()
            assertThat(last("p2")).isEqualTo(ConnectionStatus.OK)
            answer("p1", ConnectionStatus.UNREACHABLE)
            assertThat(testing()).containsExactly("p3", "p4", "p5").inOrder()
            listOf("p3", "p4", "p5", "local").forEach { answer(it) }
            assertThat(testing()).containsExactly("p6")
            assertThat(events).isEmpty()
            answer("p6", ConnectionStatus.NO_MODEL_LIST)

            assertThat(vm.state.value.testingAll).isFalse()
            assertThat(events).containsExactly(ProvidersEvent.Tested(connected = 5, tested = 7))
            assertThat(tested()).containsExactly("p1", "p2", "p3", "p4", "p5", "p6", "local").inOrder()
            assertThat(gateway.probes.toSet()).containsExactly(null)
            assertThat(last("p1") to last("p6"))
                .isEqualTo(ConnectionStatus.UNREACHABLE to ConnectionStatus.NO_MODEL_LIST)
            assertThat(last("off") to last("no key")).isEqualTo(null to null)
        }

    @Test
    fun `after Stop the unfinished ones keep their earlier result, and it can start again`() = runTest(dispatcher) {
        val before = ConnectionTestResult(ConnectionStatus.AUTH_FAILED, null, null, null, null, "", 1)
        page(*(1..5).map { provider("p$it", it).copy(lastTest = before) }.toTypedArray())
        vm.testAll()
        runCurrent()
        answer("p1")
        vm.stopTests()
        runCurrent()
        assertThat(testing()).isEmpty()
        assertThat(vm.state.value.testingAll).isFalse()
        assertThat(last("p1")).isEqualTo(ConnectionStatus.OK)
        assertThat((2..5).map { providers.getProvider("p$it")?.lastTest }.toSet()).containsExactly(before)
        assertThat(tested()).containsExactly("p1", "p2", "p3", "p4").inOrder()
        assertThat(events).isEmpty()

        vm.testAll()
        runCurrent()
        assertThat(testing()).containsExactly("p2", "p3", "p4").inOrder()
        assertThat(vm.state.value.testingAll).isTrue()
        (2..5).forEach { answer("p$it") }
        assertThat(vm.state.value.testingAll).isFalse()
        assertThat(events).containsExactly(ProvidersEvent.Tested(5, 5))
    }

    @Test
    fun `starting again right after Stop leaves out no provider whose request is still ending`() = runTest(dispatcher) {
        gateway.onTest = {
            try {
                delay(100)
                ConnectionStatus.OK
            } finally {
                withContext(NonCancellable) { delay(50) }
            }
        }
        page(provider("p1", 1), provider("p2", 2))
        vm.testAll()
        runCurrent()
        vm.stopTests()
        vm.testAll()
        advanceUntilIdle()
        assertThat(tested()).containsExactly("p1", "p2", "p1", "p2").inOrder()
        assertThat(events).containsExactly(ProvidersEvent.Tested(2, 2))
        assertThat(vm.state.value.testingAll).isFalse()
    }

    @Test
    fun `asks for the local network once, at the end, and tests only those providers again`() = runTest(dispatcher) {
        page(provider("p1", 1), provider("lan1", 2), provider("p2", 3), provider("lan2", 4))
        gateway.onTest = {
            if ("lan" in it.provider.id) ConnectionStatus.LAN_PERMISSION_NEEDED else ConnectionStatus.OK
        }
        vm.testAll()
        runCurrent()
        val lan = listOf("lan1", "lan2")
        assertThat(events)
            .containsExactly(ProvidersEvent.Tested(2, 4), ProvidersEvent.RequestLanPermission(lan, probe = false))
            .inOrder()

        vm.onLanPermissionResult(lan, probe = false, granted = false)
        runCurrent()
        assertThat(tested()).hasSize(4)
        assertThat(lan.map { last(it) }.toSet()).containsExactly(ConnectionStatus.LAN_PERMISSION_NEEDED)

        gateway.onTest = { ConnectionStatus.OK }
        vm.onLanPermissionResult(lan, probe = false, granted = true)
        runCurrent()
        assertThat(tested().drop(4)).containsExactly("lan1", "lan2").inOrder()
        assertThat(gateway.probes.toSet()).containsExactly(null)
        assertThat(events.last()).isEqualTo(ProvidersEvent.Tested(2, 2))
    }

    @Test
    fun `a card's own Test also asks a model, and Test all passes over that card meanwhile`() = runTest(dispatcher) {
        page(provider("p1", 1), provider("p2", 2))
        repeat(2) { vm.test("p2") }
        runCurrent()
        assertThat(vm.state.value.testingAll).isFalse()
        vm.testAll()
        runCurrent()
        assertThat(testing()).containsExactly("p1", "p2").inOrder()
        assertThat(tested() zip gateway.probes).containsExactly("p2" to "claude-haiku-5-5", "p1" to null).inOrder()
        answer("p1")
        assertThat(events).containsExactly(ProvidersEvent.Tested(1, 1))
        vm.stopTests() // ends no test of a card
        answer("p2", ConnectionStatus.LAN_PERMISSION_NEEDED)
        assertThat(last("p2")).isEqualTo(ConnectionStatus.LAN_PERMISSION_NEEDED)
        assertThat(events.last()).isEqualTo(ProvidersEvent.RequestLanPermission(listOf("p2"), probe = true))

        vm.onLanPermissionResult(listOf("p2"), probe = true, granted = true)
        runCurrent()
        assertThat(gateway.probes.last()).isEqualTo("claude-haiku-5-5")
        assertThat(gateway.probes).hasSize(3)
    }

    @Test
    fun `needs two providers that can be tested`() = runTest(dispatcher) {
        page(provider("p1", 1), provider("p2", 2).copy(hasApiKey = false))
        assertThat(vm.state.value.canTestAll).isFalse()
        providers.saveProvider(provider("local", 3).copy(authScheme = AuthScheme.NONE, hasApiKey = false))
        runCurrent()
        assertThat(vm.state.value.canTestAll).isTrue()
    }
}
