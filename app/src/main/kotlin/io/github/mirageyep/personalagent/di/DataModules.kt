package io.github.mirageyep.personalagent.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.mirageyep.personalagent.core.common.IoDispatcher
import io.github.mirageyep.personalagent.core.security.AndroidKeystoreKeysetProvider
import io.github.mirageyep.personalagent.core.security.SecretStore
import io.github.mirageyep.personalagent.core.security.TinkSecretStore
import io.github.mirageyep.personalagent.data.catalog.CatalogRepositoryImpl
import io.github.mirageyep.personalagent.data.datastore.ProfileRepositoryImpl
import io.github.mirageyep.personalagent.data.datastore.SettingsRepositoryImpl
import io.github.mirageyep.personalagent.data.db.ALL_MIGRATIONS
import io.github.mirageyep.personalagent.data.db.AppDatabase
import io.github.mirageyep.personalagent.data.media.ContentTextFileReader
import io.github.mirageyep.personalagent.data.media.FileAttachmentStore
import io.github.mirageyep.personalagent.data.repository.BackupStorageImpl
import io.github.mirageyep.personalagent.data.repository.BriefRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.ConversationRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.LifeMapRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.MemoryRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.ModeRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.ModelRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.NoteRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.PersonaRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.ProviderRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.ReminderRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.TaskRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.UsageRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.VectorRepositoryImpl
import io.github.mirageyep.personalagent.data.search.MessageIndex
import io.github.mirageyep.personalagent.data.search.MessageWatcher
import io.github.mirageyep.personalagent.data.search.SearchDatabase
import io.github.mirageyep.personalagent.data.search.SearchRepositoryImpl
import io.github.mirageyep.personalagent.data.work.WorkMemoryScheduler
import io.github.mirageyep.personalagent.domain.backup.BackupStorage
import io.github.mirageyep.personalagent.domain.media.AttachmentStore
import io.github.mirageyep.personalagent.domain.media.TextFileReader
import io.github.mirageyep.personalagent.domain.memory.MemoryScheduler
import io.github.mirageyep.personalagent.domain.repository.BriefRepository
import io.github.mirageyep.personalagent.domain.repository.CatalogRepository
import io.github.mirageyep.personalagent.domain.repository.ConversationRepository
import io.github.mirageyep.personalagent.domain.repository.LifeMapRepository
import io.github.mirageyep.personalagent.domain.repository.MemoryRepository
import io.github.mirageyep.personalagent.domain.repository.ModeRepository
import io.github.mirageyep.personalagent.domain.repository.ModelRepository
import io.github.mirageyep.personalagent.domain.repository.NoteRepository
import io.github.mirageyep.personalagent.domain.repository.PersonaRepository
import io.github.mirageyep.personalagent.domain.repository.ProfileRepository
import io.github.mirageyep.personalagent.domain.repository.ProviderRepository
import io.github.mirageyep.personalagent.domain.repository.ReminderRepository
import io.github.mirageyep.personalagent.domain.repository.SearchRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.domain.repository.TaskRepository
import io.github.mirageyep.personalagent.domain.repository.UsageRepository
import io.github.mirageyep.personalagent.domain.repository.VectorRepository
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.serialization.json.Json

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class SettingsStore

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ProfileStore

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class SecretsStore

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.NAME)
            .addMigrations(*ALL_MIGRATIONS)
            .build()

    @Provides
    @Singleton
    fun searchDatabase(@ApplicationContext context: Context): SearchDatabase =
        Room.databaseBuilder(context, SearchDatabase::class.java, SearchDatabase.NAME)
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()

    @Provides fun providerDao(db: AppDatabase) = db.providerDao()

    @Provides fun modelDao(db: AppDatabase) = db.modelDao()

    @Provides fun personaDao(db: AppDatabase) = db.personaDao()

    @Provides fun conversationDao(db: AppDatabase) = db.conversationDao()

    @Provides fun messageDao(db: AppDatabase) = db.messageDao()

    @Provides fun memoryDao(db: AppDatabase) = db.memoryDao()

    @Provides fun usageDao(db: AppDatabase) = db.usageDao()

    @Provides fun noteDao(db: AppDatabase) = db.noteDao()

    @Provides fun searchDao(db: AppDatabase) = db.searchDao()

    @Provides fun reminderDao(db: AppDatabase) = db.reminderDao()

    @Provides fun modeDao(db: AppDatabase) = db.modeDao()

    @Provides fun taskDao(db: AppDatabase) = db.taskDao()

    @Provides fun briefDao(db: AppDatabase) = db.briefDao()

    @Provides fun lifeMapDao(db: AppDatabase) = db.lifeMapDao()
}

@Module
@InstallIn(SingletonComponent::class)
object DataStoreModule {
    private fun store(context: Context, name: String): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile(name) }

    @Provides
    @Singleton
    @SettingsStore
    fun settings(@ApplicationContext context: Context) = store(context, "settings")

    @Provides
    @Singleton
    @ProfileStore
    fun profile(@ApplicationContext context: Context) = store(context, "profile")

    @Provides
    @Singleton
    @SecretsStore
    fun secrets(@ApplicationContext context: Context) = store(context, "secrets")

    @Provides
    @Singleton
    fun secretStore(
        @ApplicationContext context: Context,
        @SecretsStore dataStore: DataStore<Preferences>
    ): SecretStore = TinkSecretStore(AndroidKeystoreKeysetProvider(context), dataStore)

    @Provides
    @Singleton
    fun settingsRepository(@SettingsStore dataStore: DataStore<Preferences>): SettingsRepository =
        SettingsRepositoryImpl(dataStore)

    @Provides
    @Singleton
    fun profileRepository(@ProfileStore dataStore: DataStore<Preferences>, json: Json): ProfileRepository =
        ProfileRepositoryImpl(dataStore, json)

    @Provides
    @Singleton
    fun catalogRepository(
        @ApplicationContext context: Context,
        @IoDispatcher io: CoroutineDispatcher
    ): CatalogRepository = CatalogRepositoryImpl(context, io)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {
    @Binds @Singleton
    abstract fun providers(impl: ProviderRepositoryImpl): ProviderRepository

    @Binds @Singleton
    abstract fun models(impl: ModelRepositoryImpl): ModelRepository

    @Binds @Singleton
    abstract fun conversations(impl: ConversationRepositoryImpl): ConversationRepository

    @Binds
    abstract fun search(impl: SearchRepositoryImpl): SearchRepository

    @Binds
    abstract fun messageWatcher(impl: MessageIndex): MessageWatcher

    @Binds @Singleton
    abstract fun vectors(impl: VectorRepositoryImpl): VectorRepository

    @Binds @Singleton
    abstract fun memories(impl: MemoryRepositoryImpl): MemoryRepository

    @Binds @Singleton
    abstract fun personas(impl: PersonaRepositoryImpl): PersonaRepository

    @Binds @Singleton
    abstract fun attachments(impl: FileAttachmentStore): AttachmentStore

    @Binds
    abstract fun textFiles(impl: ContentTextFileReader): TextFileReader

    @Binds @Singleton
    abstract fun usage(impl: UsageRepositoryImpl): UsageRepository

    @Binds @Singleton
    abstract fun backup(impl: BackupStorageImpl): BackupStorage

    @Binds @Singleton
    abstract fun notes(impl: NoteRepositoryImpl): NoteRepository

    @Binds @Singleton
    abstract fun reminders(impl: ReminderRepositoryImpl): ReminderRepository

    @Binds @Singleton
    abstract fun modes(impl: ModeRepositoryImpl): ModeRepository

    @Binds @Singleton
    abstract fun tasks(impl: TaskRepositoryImpl): TaskRepository

    @Binds
    abstract fun lifeMap(impl: LifeMapRepositoryImpl): LifeMapRepository

    @Binds
    abstract fun briefs(impl: BriefRepositoryImpl): BriefRepository
}

@Module
@InstallIn(SingletonComponent::class)
abstract class WorkModule {
    @Binds @Singleton
    abstract fun memoryScheduler(impl: WorkMemoryScheduler): MemoryScheduler
}
