package io.github.mirageyep.personalagent.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.mirageyep.personalagent.data.media.MediaStorePhotos
import io.github.mirageyep.personalagent.domain.media.RecentPhotos

@Module
@InstallIn(SingletonComponent::class)
abstract class MediaModule {
    @Binds
    abstract fun recentPhotos(impl: MediaStorePhotos): RecentPhotos
}
