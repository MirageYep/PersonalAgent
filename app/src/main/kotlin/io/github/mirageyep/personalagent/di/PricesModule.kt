package io.github.mirageyep.personalagent.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.mirageyep.personalagent.BuildConfig
import io.github.mirageyep.personalagent.data.catalog.ModelsDevClient
import io.github.mirageyep.personalagent.domain.pricing.PriceListSource
import javax.inject.Singleton

/** Replaced in tests by lists without a network (`testing/TestModules.kt`). */
@Module
@InstallIn(SingletonComponent::class)
object PricesModule {
    @Provides
    @Singleton
    fun priceLists(): PriceListSource = ModelsDevClient.create("Cupcake/${BuildConfig.VERSION_NAME}", BuildConfig.DEBUG)
}
