package io.github.mirageyep.personalagent.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import io.github.mirageyep.personalagent.data.db.dao.BackupDao
import io.github.mirageyep.personalagent.data.db.dao.BriefDao
import io.github.mirageyep.personalagent.data.db.dao.ConversationDao
import io.github.mirageyep.personalagent.data.db.dao.LifeMapDao
import io.github.mirageyep.personalagent.data.db.dao.MemoryDao
import io.github.mirageyep.personalagent.data.db.dao.MessageDao
import io.github.mirageyep.personalagent.data.db.dao.ModeDao
import io.github.mirageyep.personalagent.data.db.dao.ModelDao
import io.github.mirageyep.personalagent.data.db.dao.NoteDao
import io.github.mirageyep.personalagent.data.db.dao.PersonaDao
import io.github.mirageyep.personalagent.data.db.dao.ProviderDao
import io.github.mirageyep.personalagent.data.db.dao.ReminderDao
import io.github.mirageyep.personalagent.data.db.dao.SearchDao
import io.github.mirageyep.personalagent.data.db.dao.TaskDao
import io.github.mirageyep.personalagent.data.db.dao.UsageDao
import io.github.mirageyep.personalagent.data.db.entity.BriefEntity
import io.github.mirageyep.personalagent.data.db.entity.ConversationEntity
import io.github.mirageyep.personalagent.data.db.entity.LifePageEntity
import io.github.mirageyep.personalagent.data.db.entity.MemoryEmbeddingEntity
import io.github.mirageyep.personalagent.data.db.entity.MemoryEntity
import io.github.mirageyep.personalagent.data.db.entity.MemoryEventEntity
import io.github.mirageyep.personalagent.data.db.entity.MessageEntity
import io.github.mirageyep.personalagent.data.db.entity.MessagePartEntity
import io.github.mirageyep.personalagent.data.db.entity.ModeEntity
import io.github.mirageyep.personalagent.data.db.entity.ModelEntity
import io.github.mirageyep.personalagent.data.db.entity.NoteEntity
import io.github.mirageyep.personalagent.data.db.entity.PersonaEntity
import io.github.mirageyep.personalagent.data.db.entity.ProviderEntity
import io.github.mirageyep.personalagent.data.db.entity.ReminderEntity
import io.github.mirageyep.personalagent.data.db.entity.ScheduledTaskEntity
import io.github.mirageyep.personalagent.data.db.entity.UsageEventEntity

@Database(
    version = 13,
    exportSchema = true,
    entities = [
        ProviderEntity::class,
        ModelEntity::class,
        PersonaEntity::class,
        ConversationEntity::class,
        MessageEntity::class,
        MessagePartEntity::class,
        MemoryEntity::class,
        MemoryEventEntity::class,
        UsageEventEntity::class,
        NoteEntity::class,
        ReminderEntity::class,
        ModeEntity::class,
        ScheduledTaskEntity::class,
        BriefEntity::class,
        MemoryEmbeddingEntity::class,
        LifePageEntity::class
    ]
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun providerDao(): ProviderDao

    abstract fun modelDao(): ModelDao

    abstract fun personaDao(): PersonaDao

    abstract fun conversationDao(): ConversationDao

    abstract fun messageDao(): MessageDao

    abstract fun memoryDao(): MemoryDao

    abstract fun usageDao(): UsageDao

    abstract fun backupDao(): BackupDao

    abstract fun noteDao(): NoteDao

    abstract fun reminderDao(): ReminderDao

    abstract fun modeDao(): ModeDao

    abstract fun taskDao(): TaskDao

    abstract fun briefDao(): BriefDao

    abstract fun lifeMapDao(): LifeMapDao

    abstract fun searchDao(): SearchDao

    companion object {
        const val NAME = "cupcake.db"
    }
}
