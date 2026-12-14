package io.github.mirageyep.personalagent.domain.provider

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.llm.RemoteModel
import io.github.mirageyep.personalagent.domain.model.CatalogModel
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.ModelSource
import io.github.mirageyep.personalagent.domain.model.PresetModel
import org.junit.Test

class ModelMergeTest {
    private fun remote(
        id: String,
        caps: ModelCapabilities? = null,
        pricing: ModelPricing? = null,
        name: String? = null
    ) = RemoteModel(id, name, 128_000, null, caps, pricing)

    private val savedSonnet =
        CapabilityResolver.newModel(
            CapabilityResolver.resolve("claude-sonnet-5-5").copy(displayName = "My Sonnet"),
            "m1",
            "p1",
            ModelSource.PRESET,
            0,
            1
        )

    @Test
    fun `capability precedence - preset, then catalog, then remote, heuristics only when unknown`() {
        val preset =
            PresetModel(
                "x",
                "Preset name",
                1000,
                capabilities = ModelCapabilities(tools = true),
                pricing = ModelPricing(1.0, 2.0)
            )
        val catalog = CatalogModel("p", "x", "Catalog name", 2000, capabilities = ModelCapabilities(vision = true))
        val r = remote("x", caps = ModelCapabilities(reasoning = true), name = "Remote name")
        val info = CapabilityResolver.resolve("x", preset, catalog, r)
        assertThat(info.displayName).isEqualTo("Remote name")
        assertThat(info.capabilities).isEqualTo(ModelCapabilities(reasoning = true))
        assertThat(info.contextWindow).isEqualTo(128_000)
        assertThat(info.pricing).isEqualTo(ModelPricing(1.0, 2.0)) // remote and catalog had none
        assertThat(CapabilityResolver.resolve("x", preset, catalog).capabilities.vision).isTrue()
        assertThat(CapabilityResolver.resolve("qwen2.5-vl-7b").capabilities.vision).isTrue()
        assertThat(CapabilityResolver.resolve("llava-omni").capabilities.vision).isTrue()
        assertThat(CapabilityResolver.resolve("llama4").capabilities.vision).isFalse()
    }

    @Test
    fun `a list that only tells the input types changes only what it tells`() {
        val catalog =
            CatalogModel("p", "x", "X", capabilities = ModelCapabilities(tools = true, reasoning = true))
        val sees = CapabilityResolver.resolve("x", catalog = catalog, remote = remote("x").copy(vision = true))
        assertThat(sees.capabilities).isEqualTo(catalog.capabilities.copy(vision = true))
        val blind = CapabilityResolver.resolve("qwen-vl", remote = remote("qwen-vl").copy(vision = false))
        assertThat(blind.capabilities.vision).isFalse() // the provider knows better than the name
    }

    @Test
    fun `fetched list - new ids unselected, saved rows keep user edits, missing ids flagged not deleted`() {
        val stale = savedSonnet.copy(id = "m2", modelId = "old-model", displayName = "Old")
        val items =
            ModelMerge.buildPicker(
                existing = listOf(savedSonnet, stale),
                remote = listOf(remote("claude-sonnet-5-5", name = "Claude Sonnet 5.5"), remote("claude-opus-5-5")),
                presetModels = emptyList(),
                catalog = emptyList()
            )
        val byId = items.associateBy { it.modelId }
        assertThat(byId.getValue("claude-sonnet-5-5").selected).isTrue()
        assertThat(byId.getValue("claude-sonnet-5-5").info.displayName).isEqualTo("My Sonnet")
        assertThat(byId.getValue("claude-opus-5-5").selected).isFalse()
        assertThat(byId.getValue("old-model").listedByProvider).isFalse()
        assertThat(byId.getValue("old-model").selected).isTrue()
        assertThat(items.first().selected).isTrue()
    }

    @Test
    fun `without a fetch, saved rows and preset suggestions are offered`() {
        val items = ModelMerge.buildPicker(
            listOf(savedSonnet),
            null,
            listOf(PresetModel("claude-haiku-5-5", "Claude Haiku 5.5")),
            emptyList()
        )
        assertThat(items.map { it.modelId }).containsExactly("claude-sonnet-5-5", "claude-haiku-5-5").inOrder()
        assertThat(items.all { it.listedByProvider }).isTrue()
    }

    @Test
    fun `apply enables, disables and creates rows without touching user edits`() {
        val items =
            ModelMerge.buildPicker(
                listOf(savedSonnet),
                listOf(remote("claude-sonnet-5-5"), remote("claude-opus-5-5", pricing = ModelPricing(4.0, 20.0))),
                emptyList(),
                emptyList()
            ) +
                PickerItem(
                    CapabilityResolver.resolve("my-finetune"),
                    null,
                    listedByProvider = false,
                    selected = true,
                    manual = true
                )
        var n = 0
        val saved = ModelMerge.apply(items, setOf("claude-opus-5-5", "my-finetune"), "p1", 9, newId = { "new${n++}" })
        val sonnet = saved.single { it.modelId == "claude-sonnet-5-5" }
        assertThat(sonnet.enabled).isFalse()
        assertThat(sonnet.displayName).isEqualTo("My Sonnet")
        val opus = saved.single { it.modelId == "claude-opus-5-5" }
        assertThat(opus.enabled).isTrue()
        assertThat(opus.source).isEqualTo(ModelSource.FETCHED)
        assertThat(opus.pricing).isEqualTo(ModelPricing(4.0, 20.0))
        assertThat(opus.sortOrder).isEqualTo(1)
        assertThat(saved.single { it.modelId == "my-finetune" }.source).isEqualTo(ModelSource.MANUAL)
        // Unchanged saved rows produce no write.
        assertThat(ModelMerge.apply(items, setOf("claude-sonnet-5-5"), "p1", 9) { "x" }).isEmpty()
    }
}
