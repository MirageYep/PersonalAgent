package io.github.mirageyep.personalagent.data.tile

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.TileService
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.mirageyep.personalagent.domain.chat.FavoriteModels
import io.github.mirageyep.personalagent.domain.chat.TargetSelection
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first

/** The default model and its provider, or nulls when there is none that can be used. */
data class TileLook(val model: String? = null, val provider: String? = null)

/** Asks Android to fetch the look of the tile again. */
fun interface TileRefresher {
    fun refresh()
}

/** Android ignores this while the tile is not added, and may refuse it. Then the next change or start asks again. */
class AndroidTileRefresher
@Inject
constructor(@param:ApplicationContext private val context: Context) : TileRefresher {
    override fun refresh() {
        runCatching {
            TileService.requestListeningState(context, ComponentName(context, ModelTileService::class.java))
        }
    }
}

/**
 * The Quick Settings tile (PLAN §9.4.23): it shows the default model, and a tap moves the default to the next favorite.
 *
 * It is an active tile: Android does not ask for its look each time the panel opens, only after [watch] said that there
 * is a new one. That is enough because every change of the default happens in this process.
 */
@Singleton
class ModelTile
@Inject
constructor(
    private val providers: ProviderRepository,
    private val models: ModelRepository,
    private val settings: SettingsRepository,
    private val refresher: TileRefresher
) {
    val look: Flow<TileLook> =
        combine(providers.observeProviders(), models.observeModels(), settings.settings) { ps, ms, s ->
            val model = TargetSelection.pickModel(null, null, s, ms, ps)
            TileLook(model?.displayName, ps.firstOrNull { it.id == model?.providerId }?.name)
        }.distinctUntilChanged()

    /** Runs as long as the app does. */
    suspend fun watch() = look.collect { refresher.refresh() }

    /** Makes the next favorite the default. False when there is no other one. */
    suspend fun next(): Boolean {
        val favorites = FavoriteModels.of(models.observeModels().first(), providers.observeProviders().first())
        var moved = false
        // Worked out inside the update, so that two quick taps move twice.
        settings.update { s ->
            val next = FavoriteModels.next(favorites, s.activeModelRef)
            moved = next != null
            if (next == null) s else s.withActiveModel(next.id)
        }
        return moved
    }
}
