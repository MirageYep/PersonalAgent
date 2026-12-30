package io.github.mirageyep.personalagent.testing

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import io.github.mirageyep.personalagent.core.common.IoDispatcher
import io.github.mirageyep.personalagent.core.security.SecretStore
import io.github.mirageyep.personalagent.core.ui.LockCheck
import io.github.mirageyep.personalagent.data.catalog.CatalogRepositoryImpl
import io.github.mirageyep.personalagent.data.datastore.ProfileRepositoryImpl
import io.github.mirageyep.personalagent.data.datastore.SettingsRepositoryImpl
import io.github.mirageyep.personalagent.data.db.AppDatabase
import io.github.mirageyep.personalagent.data.search.SearchDatabase
import io.github.mirageyep.personalagent.di.DataStoreModule
import io.github.mirageyep.personalagent.di.DatabaseModule
import io.github.mirageyep.personalagent.di.LlmModule
import io.github.mirageyep.personalagent.di.LockModule
import io.github.mirageyep.personalagent.di.MediaModule
import io.github.mirageyep.personalagent.di.NotifyModule
import io.github.mirageyep.personalagent.di.PricesModule
import io.github.mirageyep.personalagent.di.SpeechModule
import io.github.mirageyep.personalagent.di.ToolsModule
import io.github.mirageyep.personalagent.di.WorkModule
import io.github.mirageyep.personalagent.domain.llm.LlmGateway
import io.github.mirageyep.personalagent.domain.media.RecentPhotos
import io.github.mirageyep.personalagent.domain.memory.MemoryScheduler
import io.github.mirageyep.personalagent.domain.notify.Notifier
import io.github.mirageyep.personalagent.domain.pricing.PriceListSource
import io.github.mirageyep.personalagent.domain.reminders.AlarmScheduler
import io.github.mirageyep.personalagent.domain.repository.CatalogRepository
import io.github.mirageyep.personalagent.domain.repository.ProfileRepository
import io.github.mirageyep.personalagent.domain.repository.SettingsRepository
import io.github.mirageyep.personalagent.domain.speech.Speaker
import io.github.mirageyep.personalagent.domain.tools.shell.ShellRunner
import io.github.mirageyep.personalagent.domain.tools.web.WebPageFetcher
import java.io.File
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.serialization.json.Json

@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [DatabaseModule::class])
object TestDatabaseModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): AppDatabase =
        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()

    @Provides
    @Singleton
    fun searchDatabase(@ApplicationContext context: Context): SearchDatabase =
        Room.inMemoryDatabaseBuilder(context, SearchDatabase::class.java).allowMainThreadQueries().build()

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
@TestInstallIn(components = [SingletonComponent::class], replaces = [DataStoreModule::class])
object TestDataStoreModule {
    /** A fresh file per component, so DataStore's one-instance-per-file check never trips between tests. */
    private fun store(): DataStore<Preferences> {
        val dir = File(System.getProperty("java.io.tmpdir"), "cupcake-test-${System.nanoTime()}").apply { mkdirs() }
        return PreferenceDataStoreFactory.create { File(dir, "test.preferences_pb") }
    }

    @Provides
    @Singleton
    fun secrets(): FakeSecretStore = FakeSecretStore()

    @Provides
    @Singleton
    fun secretStore(fake: FakeSecretStore): SecretStore = fake

    @Provides
    @Singleton
    fun settingsRepository(): SettingsRepository = SettingsRepositoryImpl(store())

    @Provides
    @Singleton
    fun profileRepository(json: Json): ProfileRepository = ProfileRepositoryImpl(store(), json)

    @Provides
    @Singleton
    fun catalogRepository(
        @ApplicationContext context: Context,
        @IoDispatcher io: CoroutineDispatcher
    ): CatalogRepository = CatalogRepositoryImpl(context, io)
}

@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [LlmModule::class])
object TestLlmModule {
    @Provides
    @Singleton
    fun fake(): FakeLlmGateway = FakeLlmGateway()

    @Provides
    @Singleton
    fun gateway(fake: FakeLlmGateway): LlmGateway = fake
}

@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [WorkModule::class])
object TestWorkModule {
    @Provides
    @Singleton
    fun fakeScheduler(): FakeMemoryScheduler = FakeMemoryScheduler()

    @Provides
    @Singleton
    fun scheduler(fake: FakeMemoryScheduler): MemoryScheduler = fake
}

@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [ToolsModule::class])
object TestToolsModule {
    @Provides
    @Singleton
    fun fakeShell(): FakeShellRunner = FakeShellRunner()

    @Provides
    @Singleton
    fun shellRunner(fake: FakeShellRunner): ShellRunner = fake

    @Provides
    @Singleton
    fun fakeWeb(): FakeWebPageFetcher = FakeWebPageFetcher()

    @Provides
    @Singleton
    fun webPageFetcher(fake: FakeWebPageFetcher): WebPageFetcher = fake
}

@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [NotifyModule::class])
object TestNotifyModule {
    @Provides
    @Singleton
    fun fakeNotifier(): FakeNotifier = FakeNotifier()

    @Provides
    @Singleton
    fun notifier(fake: FakeNotifier): Notifier = fake

    @Provides
    @Singleton
    fun fakeAlarms(): FakeAlarmScheduler = FakeAlarmScheduler()

    @Provides
    @Singleton
    fun alarms(fake: FakeAlarmScheduler): AlarmScheduler = fake
}

@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [PricesModule::class])
object TestPricesModule {
    @Provides
    @Singleton
    fun fakeLists(): FakePriceLists = FakePriceLists()

    @Provides
    @Singleton
    fun lists(fake: FakePriceLists): PriceListSource = fake
}

@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [LockModule::class])
object TestLockModule {
    @Provides
    @Singleton
    fun fakeCheck(): FakeLockCheck = FakeLockCheck()

    @Provides
    @Singleton
    fun check(fake: FakeLockCheck): LockCheck = fake
}

@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [MediaModule::class])
object TestMediaModule {
    @Provides
    @Singleton
    fun fakePhotos(): FakeRecentPhotos = FakeRecentPhotos()

    @Provides
    fun photos(fake: FakeRecentPhotos): RecentPhotos = fake
}

@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [SpeechModule::class])
object TestSpeechModule {
    @Provides
    @Singleton
    fun fakeSpeaker(): FakeSpeaker = FakeSpeaker()

    @Provides
    fun speaker(fake: FakeSpeaker): Speaker = fake
}
