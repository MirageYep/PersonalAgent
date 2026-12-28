package io.github.mirageyep.personalagent.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.mirageyep.personalagent.data.widget.AndroidWidgetBoard
import io.github.mirageyep.personalagent.data.widget.WidgetBoard
import io.github.mirageyep.personalagent.domain.widget.HomeWidgets

@Module
@InstallIn(SingletonComponent::class)
abstract class WidgetModule {
    @Binds
    abstract fun board(impl: AndroidWidgetBoard): WidgetBoard

    @Binds
    abstract fun home(impl: AndroidWidgetBoard): HomeWidgets
}
