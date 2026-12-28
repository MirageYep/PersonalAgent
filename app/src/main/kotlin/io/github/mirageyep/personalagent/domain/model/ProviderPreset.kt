package io.github.mirageyep.personalagent.domain.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** Bundled provider presets (assets/presets/providers.json, PLAN §4.8). */
@Serializable
data class PresetCatalog(val schemaVersion: Int, val catalogVersion: String, val presets: List<ProviderPreset>)

@Serializable
data class PresetAuth(val scheme: AuthScheme, val headerName: String? = null)

@Serializable
data class ProviderPreset(
    val id: String,
    val name: String,
    val category: String,
    val apiFormat: ApiFormat,
    val baseUrl: String,
    val auth: PresetAuth,
    val options: ProviderOptions = ProviderOptions(),
    val headers: List<HeaderSpec> = emptyList(),
    val extraBody: JsonObject? = null,
    val keyHelpUrl: String? = null,
    val docsUrl: String? = null,
    val requiresBaseUrlEdit: Boolean = false,
    val isLocal: Boolean = false,
    val defaultModelId: String? = null,
    val utilityModelId: String? = null,
    val suggestedModels: List<PresetModel> = emptyList(),
    /** Models that find memories by meaning (PLAN §9.5.4). They answer no chats, so no list of models has them. */
    val embeddingModels: List<PresetModel> = emptyList(),
    /** Kept for the providers made from it, but not offered for new ones. */
    val hidden: Boolean = false
)

@Serializable
data class PresetModel(
    val modelId: String,
    val displayName: String,
    val contextWindow: Int? = null,
    val maxOutputTokens: Int? = null,
    val capabilities: ModelCapabilities = ModelCapabilities(),
    val pricing: ModelPricing? = null
)

/** Curated model snapshot (assets/catalog/models.json), keyed by preset id + model id (PLAN §4.4). */
@Serializable
data class ModelCatalog(val schemaVersion: Int, val catalogVersion: String, val models: List<CatalogModel>)

@Serializable
data class CatalogModel(
    val presetId: String,
    val modelId: String,
    val displayName: String,
    val contextWindow: Int? = null,
    val maxOutputTokens: Int? = null,
    val capabilities: ModelCapabilities = ModelCapabilities(),
    val pricing: ModelPricing? = null,
    val deprecated: Boolean = false
)
