package io.github.mirageyep.personalagent.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.mirageyep.personalagent.core.ui.AndroidLockCheck
import io.github.mirageyep.personalagent.core.ui.LockCheck

@Module
@InstallIn(SingletonComponent::class)
interface LockModule {
    @Binds
    fun lockCheck(impl: AndroidLockCheck): LockCheck
}
