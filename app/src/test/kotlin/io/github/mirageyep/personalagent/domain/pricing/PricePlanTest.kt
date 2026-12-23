package io.github.mirageyep.personalagent.domain.pricing

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.domain.model.CatalogModel
import io.github.mirageyep.personalagent.domain.model.LongPromptPrice
import io.github.mirageyep.personalagent.domain.model.ModelCatalog
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.testing.FakePriceLists
import io.github.mirageyep.personalagent.testing.MemCatalog
import io.github.mirageyep.personalagent.testing.MemModels
import io.github.mirageyep.personalagent.testing.MemProviders
import io.github.mirageyep.personalagent.testing.listed
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import kotlinx.coroutines.test.runTest
import org.junit.Test

class PricePlanTest {
    private val provider = testProvider()
    private val shipped = ModelPricing(2.0, 10.0, 0.1, 2.5)
    private val catalog =
        ModelCatalog(1, "test", listOf(CatalogModel("anthropic", "known", "Known", pricing = shipped)))
    private val new = ModelPricing(3.0, 12.0, 0.3, 3.75)

    private fun plan(model: ModelConfig, vararg list: ListedModel) = PricePlan.build(
        listOf(model),
        listOf(provider),
        mapOf(
            PriceHost.ANTHROPIC to list.associateBy {
                it.id
            }
        ),
        catalog
    )

    private fun change(saved: ModelPricing?, listed: ModelPricing = new, id: String = "x", updatedAt: Long? = null) =
        plan(testModel(modelId = id, pricing = saved).copy(pricingUpdatedAt = updatedAt), listed(id, listed))
            .changes.singleOrNull()

    @Test
    fun `only a price that cannot be the user's own is chosen beforehand`() {
        assertThat(change(null)!!.preselected).isTrue()
        assertThat(change(ModelPricing(cacheReadPerMTok = 1.0))!!.preselected).isTrue()
        // Our catalog's price, also when the price of long prompts came later.
        assertThat(change(shipped, id = "known")!!.preselected).isTrue()
        assertThat(change(shipped.copy(longPrompt = LongPromptPrice(1, 2.0, 2.0)), id = "known")!!.preselected).isTrue()
        assertThat(change(ModelPricing(1.0, 9.0), updatedAt = 5)!!.preselected).isTrue()
        // Typed, or from an older version of the app.
        assertThat(change(shipped)!!.own).isTrue()
        assertThat(change(shipped.copy(cacheReadPerMTok = 0.2), id = "known")!!.own).isTrue()
        assertThat(change(ModelPricing(0.0, 0.0))!!.own).isTrue()
        assertThat(change(shipped)!!.preselected).isFalse()
    }

    @Test
    fun `a price more than ten times away needs a look`() {
        assertThat(change(ModelPricing(0.3, 1.2), updatedAt = 5)!!.far).isFalse()
        assertThat(change(ModelPricing(0.29, 12.0), updatedAt = 5)!!.far).isTrue()
        assertThat(change(ModelPricing(3.0, 121.0), updatedAt = 5)!!.preselected).isFalse()
        assertThat(change(ModelPricing(0.0, 12.0), updatedAt = 5)!!.far).isTrue()
        assertThat(change(null)!!.far).isFalse()
    }

    @Test
    fun `the same price is not listed, and long prompts are part of it`() {
        assertThat(change(new)).isNull()
        val long = new.copy(longPrompt = LongPromptPrice(100_000, 5.0, 5.0))
        assertThat(change(new, long)!!.pricing).isEqualTo(long)
        assertThat(change(long, new)!!.pricing).isEqualTo(new)
    }

    @Test
    fun `a cache price the list leaves out stays unless the input price changes`() {
        val list = ModelPricing(3.0, 12.0)
        assertThat(change(new, list)).isNull()
        assertThat(change(new.copy(outputPerMTok = 11.0), list)!!.pricing).isEqualTo(new)
        assertThat(change(new.copy(inputPerMTok = 2.0), list)!!.pricing).isEqualTo(list)
    }

    @Test
    fun `only the exact id at the vendor's own address counts`() {
        val list = arrayOf(listed("gemini-x", new))
        assertThat(plan(testModel(modelId = "models/gemini-x"), *list).changes).hasSize(1)
        for (near in listOf("gemini-x-2026-01-01", "Gemini-X", "gemini", "x/gemini-x")) {
            val plan = plan(testModel(modelId = near), *list)
            assertThat(plan.changes).isEmpty()
            assertThat(plan.unlisted.map { it.modelId }).containsExactly(near)
        }
        fun host(url: String, preset: String? = null) =
            PriceHosts.of(testProvider(presetId = preset).copy(baseUrl = url))
        assertThat(host("https://API.OpenAI.com/v1")).isEqualTo(PriceHost.OPENAI)
        assertThat(host("https://generativelanguage.googleapis.com/v1beta/openai")).isEqualTo(PriceHost.GOOGLE)
        // A relay made from the preset, look-alikes, and what is not an address.
        assertThat(host("https://relay.example/v1", preset = "openai")).isNull()
        assertThat(host("https://api.openai.com.evil.example")).isNull()
        assertThat(host("https://api.openai.com@evil.example")).isNull()
        assertThat(host("https://eu.api.openai.com/v1")).isNull()
        assertThat(host("not a url")).isNull()
    }

    @Test
    fun `only missing limits are offered`() {
        val list = listed("x", new, contextWindow = 1_000, maxOutputTokens = 100)
        val model = testModel(modelId = "x", pricing = new, contextWindow = null, maxOutputTokens = 50)
        val change = plan(model, list).changes.single()
        assertThat(change.changesPrice).isFalse()
        assertThat(change.contextWindow to change.maxOutputTokens).isEqualTo(1_000 to null)
        assertThat(change.preselected).isTrue()
        assertThat(plan(model.copy(contextWindow = 5), list).changes).isEmpty()
    }

    private val lists = FakePriceLists()
    private val a = testModel("a", modelId = "a", pricing = null, contextWindow = null, maxOutputTokens = null)
    private val b = testModel("b", modelId = "b", pricing = shipped)
    private val rows = MemModels(a, b, testModel("c", "p2", "c", pricing = null))

    private fun updater() = PriceUpdater(
        lists,
        MemProviders(
            provider,
            testProvider("p2", "OpenAI").copy(baseUrl = "https://api.openai.com/v1"),
            testProvider("p3", "Again"),
            testProvider("p4", "Relay").copy(baseUrl = "https://relay.example")
        ),
        rows,
        MemCatalog(),
        Clock { 77 }
    )

    @Test
    fun `each vendor is asked once, and an unusable list skips only its provider`() = runTest {
        lists.put("anthropic", listed("a", new), listed("b", new))
        val check = updater().check() as PriceCheck.Done
        assertThat(lists.requests).containsExactly("anthropic", "openai").inOrder()
        assertThat(check.plan.changes.map { it.model.id }).containsExactly("a", "b").inOrder()
        assertThat(check.unusable.map { it.name }).containsExactly("OpenAI")
        // Nothing is saved by looking.
        assertThat(rows.rows.value.first()).isEqualTo(a)
        lists.requests.clear()
        lists.answers["anthropic"] = PriceListResult.Offline
        assertThat(updater().check()).isEqualTo(PriceCheck.Offline)
        assertThat(lists.requests).containsExactly("anthropic")
    }

    @Test
    fun `saving writes the chosen prices, and leaves a model alone that changed meanwhile`() = runTest {
        lists.put("anthropic", listed("a", new, 1_000, 100), listed("b", new))
        val changes = (updater().check() as PriceCheck.Done).plan.changes
        rows.saveModels(listOf(b.copy(pricing = ModelPricing(1.0, 1.0))))
        assertThat(updater().save(changes, withLimits = false)).isEqualTo(1)
        assertThat(rows.getModel("a")).isEqualTo(a.copy(pricing = new, pricingUpdatedAt = 77, updatedAt = 77))
        assertThat(rows.getModel("b")!!.pricing).isEqualTo(ModelPricing(1.0, 1.0))

        // The limits later, on their own: the price was not saved again.
        val limits = (updater().check() as PriceCheck.Done).plan.changes.filter { it.model.id == "a" }
        rows.saveModels(listOf(rows.getModel("a")!!.copy(maxOutputTokens = 7, pricingUpdatedAt = 5)))
        assertThat(updater().save(limits, withLimits = true)).isEqualTo(1)
        val saved = rows.getModel("a")!!
        assertThat(listOf(saved.contextWindow, saved.maxOutputTokens)).containsExactly(1_000, 7).inOrder()
        assertThat(saved.pricingUpdatedAt).isEqualTo(5)
    }
}
