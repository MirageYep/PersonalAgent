package io.github.mirageyep.personalagent.domain.chat

import io.github.mirageyep.personalagent.domain.model.ModelConfig
import io.github.mirageyep.personalagent.domain.model.Provider

/** The favorites, for the model bubble that lists them and the Quick Settings tile that goes through them. */
object FavoriteModels {
    /** Those that can be used, by name. */
    fun of(models: List<ModelConfig>, providers: List<Provider>): List<ModelConfig> {
        val on = providers.filter { it.enabled }.map { it.id }.toSet()
        return models.filter { it.favorite && it.enabled && it.providerId in on }
            .sortedBy { it.displayName.lowercase() }
    }

    /** The one after [currentRef], going round, or the first when that is no favorite. Null without another one. */
    fun next(favorites: List<ModelConfig>, currentRef: String?): ModelConfig? {
        val current = favorites.indexOfFirst { it.id == currentRef }
        return (favorites.getOrNull(current + 1) ?: favorites.firstOrNull())?.takeIf { it.id != currentRef }
    }
}
