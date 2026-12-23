package io.github.mirageyep.personalagent.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.mirageyep.personalagent.data.tile.AndroidTileRefresher
import io.github.mirageyep.personalagent.data.tile.TileRefresher

@Module
@InstallIn(SingletonComponent::class)
abstract class TileModule {
    @Binds
    abstract fun refresher(impl: AndroidTileRefresher): TileRefresher
}
