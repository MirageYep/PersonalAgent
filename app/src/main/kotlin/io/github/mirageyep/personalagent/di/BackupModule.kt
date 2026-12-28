package io.github.mirageyep.personalagent.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.mirageyep.personalagent.core.security.TinkBackupCipher
import io.github.mirageyep.personalagent.domain.backup.BackupCipher

@Module
@InstallIn(SingletonComponent::class)
object BackupModule {
    @Provides
    fun cipher(): BackupCipher = TinkBackupCipher()
}
