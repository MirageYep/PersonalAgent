package io.github.mirageyep.personalagent.domain.provider

import io.github.mirageyep.personalagent.domain.llm.RemoteModel
import io.github.mirageyep.personalagent.domain.model.CatalogModel
import io.github.mirageyep.personalagent.domain.model.GenerationDefaults
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.ModelSource
import io.github.mirageyep.personalagent.domain.model.PresetModel
import io.github.mirageyep.personalagent.domain.model.ProviderPreset

/** What is known about a model id after combining every source. */
data class ModelInfo(
    val modelId: String,
    val displayName: String,
    val capabilities: ModelCapabilities,
    val contextWindow: Int?,
    val maxOutputTokens: Int?,
    val pricing: ModelPricing?,
    val deprecated: Boolean = false
)

/**
 * Capability resolution (PLAN §4.4): preset suggestion, then bundled catalog, then provider metadata (later wins,
 * field by field); heuristics only when nothing is known. User edits live in saved rows and are never overwritten.
 */
object CapabilityResolver {
    private val VISION_HINT = Regex("(^|[-_/.:])(vl|vision|omni)([-_/.:]|$)|-v-", RegexOption.IGNORE_CASE)

    fun resolve(
        modelId: String,
        preset: PresetModel? = null,
        catalog: CatalogModel? = null,
        remote: RemoteModel? = null
    ): ModelInfo {
        val known = remote?.capabilities ?: catalog?.capabilities ?: preset?.capabilities ?: heuristic(modelId)
        val caps = remote?.vision?.let { known.copy(vision = it) } ?: known
        return ModelInfo(
            modelId = modelId,
            displayName =
                remote?.displayName?.takeIf { it.isNotBlank() }
                    ?: catalog?.displayName
                    ?: preset?.displayName
                    ?: modelId,
            capabilities = caps,
            contextWindow = remote?.contextWindow ?: catalog?.contextWindow ?: preset?.contextWindow,
            maxOutputTokens = remote?.maxOutput ?: catalog?.maxOutputTokens ?: preset?.maxOutputTokens,
            pricing = remote?.pricing ?: catalog?.pricing ?: preset?.pricing,
            deprecated = remote?.deprecated ?: catalog?.deprecated ?: false
        )
    }

    /** What is known about [modelId] before anyone asked its provider, which was made from [preset] if that is given. */
    fun known(modelId: String, preset: ProviderPreset?, catalog: List<CatalogModel>): ModelInfo {
        val entries = catalog.filter { it.modelId == modelId }
        return resolve(
            modelId,
            preset?.suggestedModels?.firstOrNull { it.modelId == modelId },
            // Several vendors can list the same id; the provider's own one counts.
            entries.lastOrNull { it.presetId == preset?.id } ?: entries.lastOrNull()
        )
    }

    fun heuristic(modelId: String) = ModelCapabilities(vision = VISION_HINT.containsMatchIn(modelId))

    fun newModel(
        info: ModelInfo,
        id: String,
        providerId: String,
        source: ModelSource,
        sortOrder: Int,
        now: Long,
        enabled: Boolean = true
    ) = ModelConfig(
        id = id,
        providerId = providerId,
        modelId = info.modelId,
        displayName = info.displayName,
        capabilities = info.capabilities,
        contextWindow = info.contextWindow,
        maxOutputTokens = info.maxOutputTokens,
        pricing = info.pricing,
        defaults = GenerationDefaults(),
        favorite = false,
        enabled = enabled,
        source = source,
        sortOrder = sortOrder,
        createdAt = now,
        updatedAt = now
    )
}

/** One row of the "Fetch models" picker. */
data class PickerItem(
    val info: ModelInfo,
    /** The saved row for this id, if any (its user edits are kept). */
    val existing: ModelConfig?,
    /** False when a fetch succeeded and the provider did not list this id. */
    val listedByProvider: Boolean,
    val selected: Boolean,
    val manual: Boolean = false
) {
    val modelId: String get() = info.modelId
}

/** Fetch-merge rules (PLAN §4.9): new ids start unselected, missing ids are flagged and never auto-deleted. */
object ModelMerge {
    fun buildPicker(
        existing: List<ModelConfig>,
        remote: List<RemoteModel>?,
        presetModels: List<PresetModel>,
        catalog: List<CatalogModel>
    ): List<PickerItem> {
        val byId = existing.associateBy { it.modelId }
        val presetById = presetModels.associateBy { it.modelId }
        val catalogById = catalog.associateBy { it.modelId }
        val items = LinkedHashMap<String, PickerItem>()
        remote?.forEach { r ->
            val saved = byId[r.id]
            val info = CapabilityResolver.resolve(r.id, presetById[r.id], catalogById[r.id], r)
            items[r.id] =
                PickerItem(
                    saved?.let(::infoOf) ?: info,
                    saved,
                    listedByProvider = true,
                    selected =
                        saved?.enabled == true
                )
        }
        for (m in existing) {
            if (m.modelId !in items) {
                items[m.modelId] = PickerItem(infoOf(m), m, listedByProvider = remote == null, selected = m.enabled)
            }
        }
        if (remote == null) {
            for (p in presetModels) {
                if (p.modelId !in items) {
                    items[p.modelId] =
                        PickerItem(
                            CapabilityResolver.resolve(p.modelId, p, catalogById[p.modelId]),
                            null,
                            listedByProvider = true,
                            selected = false
                        )
                }
            }
        }
        return items.values.sortedWith(
            compareByDescending<PickerItem> {
                it.selected
            }.thenBy { it.info.displayName.lowercase() }
        )
    }

    /**
     * Rows to save for the chosen [selectedIds]: saved rows are enabled/disabled in place (other fields untouched);
     * new selections become rows with resolved capabilities.
     */
    fun apply(
        items: List<PickerItem>,
        selectedIds: Set<String>,
        providerId: String,
        now: Long,
        newId: () -> String
    ): List<ModelConfig> {
        var nextOrder = (items.mapNotNull { it.existing?.sortOrder }.maxOrNull() ?: -1) + 1
        val out = ArrayList<ModelConfig>()
        for (item in items) {
            val want = item.modelId in selectedIds
            val saved = item.existing
            if (saved != null) {
                if (saved.enabled != want) out += saved.copy(enabled = want, updatedAt = now)
            } else if (want) {
                val source = if (item.manual) ModelSource.MANUAL else ModelSource.FETCHED
                out += CapabilityResolver.newModel(item.info, newId(), providerId, source, nextOrder++, now)
            }
        }
        return out
    }

    private fun infoOf(m: ModelConfig) =
        ModelInfo(m.modelId, m.displayName, m.capabilities, m.contextWindow, m.maxOutputTokens, m.pricing)
}
