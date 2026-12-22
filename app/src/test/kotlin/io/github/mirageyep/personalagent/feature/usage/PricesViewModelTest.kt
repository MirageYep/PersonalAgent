package io.github.mirageyep.personalagent.feature.usage

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.pricing.PriceListResult
import io.github.mirageyep.personalagent.domain.pricing.PriceUpdater
import io.github.mirageyep.personalagent.testing.FakePriceLists
import io.github.mirageyep.personalagent.testing.MemCatalog
import io.github.mirageyep.personalagent.testing.MemModels
import io.github.mirageyep.personalagent.testing.MemProviders
import io.github.mirageyep.personalagent.testing.listed
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PricesViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val new = ModelPricing(0.15, 0.6, 0.003)
    private val empty = testModel("a", modelId = "a", pricing = null, contextWindow = null, maxOutputTokens = null)
    private val typed = testModel("b", modelId = "b", pricing = ModelPricing(0.2, 0.7))
    private val models = MemModels(empty, typed)
    private val lists = FakePriceLists().apply { put("anthropic", listed("a", new, 1_000, 100), listed("b", new)) }

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel(): PricesViewModel {
        val providers =
            MemProviders(testProvider(), testProvider("r", "Relay").copy(baseUrl = "https://relay.example"))
        return PricesViewModel(PriceUpdater(lists, providers, models, MemCatalog(), Clock { 77 }), providers)
    }

    @Test
    fun `nothing is asked before the tap, and nothing is saved before Save`() = runTest(dispatcher) {
        val vm = viewModel()
        assertThat(vm.state.value.targets!!.listed.map { it.name }).containsExactly("Anthropic")
        assertThat(vm.state.value.targets!!.others.map { it.name }).containsExactly("Relay")
        assertThat(lists.requests).isEmpty()
        vm.load()
        assertThat(lists.requests).containsExactly("anthropic")
        assertThat(vm.state.value.chosen.map { it.model.id }).containsExactly("a")
        assertThat(models.rows.value).containsExactly(empty, typed)

        vm.saved.test {
            vm.save()
            awaitItem()
            vm.save() // a second tap finds nothing chosen
            expectNoEvents()
        }
        assertThat(models.getModel("a")).isEqualTo(empty.copy(pricing = new, pricingUpdatedAt = 77, updatedAt = 77))
        assertThat(models.getModel("b")).isEqualTo(typed)
        assertThat(vm.state.value.rows.map { it.model.id }).containsExactly("b")
    }

    @Test
    fun `a typed price is replaced only when chosen`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.load()
        val rows = vm.state.value.rows.associateBy { it.model.id }
        vm.choose(rows.getValue("a"), false)
        vm.choose(rows.getValue("b"), true)
        vm.save()
        assertThat(models.getModel("a")).isEqualTo(empty)
        assertThat(models.getModel("b")!!.pricing).isEqualTo(new)
    }

    @Test
    fun `limits are filled in only when wanted, also after the price`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.load()
        vm.save()
        assertThat(models.getModel("a")!!.contextWindow).isNull()
        assertThat(vm.state.value.limitsMissing).isTrue()
        vm.setWithLimits(true)
        assertThat(vm.state.value.chosen.map { it.model.id }).containsExactly("a")
        vm.save()
        assertThat(
            models.getModel("a")!!.contextWindow to models.getModel("a")!!.maxOutputTokens
        ).isEqualTo(1_000 to 100)
        assertThat(vm.state.value.limitsMissing).isFalse()
    }

    @Test
    fun `offline and without a usable list nothing changes`() = runTest(dispatcher) {
        lists.answers["anthropic"] = PriceListResult.Offline
        val vm = viewModel()
        vm.load()
        assertThat(vm.state.value.step).isEqualTo(PricesStep.Offline)
        lists.answers["anthropic"] = PriceListResult.Unusable
        vm.load()
        assertThat((vm.state.value.step as PricesStep.Preview).unusable.map { it.name }).containsExactly("Anthropic")
        assertThat(vm.state.value.rows).isEmpty()
        assertThat(models.rows.value).containsExactly(empty, typed)
    }
}
