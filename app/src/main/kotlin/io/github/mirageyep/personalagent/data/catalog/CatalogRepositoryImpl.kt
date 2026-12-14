package io.github.mirageyep.personalagent.data.catalog

import android.content.Context
import io.github.mirageyep.personalagent.domain.model.ModelCatalog
import io.github.mirageyep.personalagent.domain.model.PresetCatalog
import io.github.mirageyep.personalagent.domain.repository.CatalogRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** Parses the bundled catalogs. Pure so tests can feed the asset files directly. */
object CatalogParser {
    private val json =
        Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }

    fun presets(text: String): PresetCatalog = json.decodeFromString(PresetCatalog.serializer(), text)

    fun models(text: String): ModelCatalog = json.decodeFromString(ModelCatalog.serializer(), text)

    const val PRESETS_ASSET = "presets/providers.json"
    const val MODELS_ASSET = "catalog/models.json"
}

/** Loads the bundled preset and model catalogs once from assets. */
class CatalogRepositoryImpl(private val context: Context, private val io: CoroutineDispatcher) : CatalogRepository {
    private val mutex = Mutex()
    private var presets: PresetCatalog? = null
    private var models: ModelCatalog? = null

    override suspend fun presets(): PresetCatalog =
        mutex.withLock { presets ?: CatalogParser.presets(read(CatalogParser.PRESETS_ASSET)).also { presets = it } }

    override suspend fun models(): ModelCatalog =
        mutex.withLock { models ?: CatalogParser.models(read(CatalogParser.MODELS_ASSET)).also { models = it } }

    private suspend fun read(path: String): String =
        withContext(io) { context.assets.open(path).bufferedReader().use { it.readText() } }
}
