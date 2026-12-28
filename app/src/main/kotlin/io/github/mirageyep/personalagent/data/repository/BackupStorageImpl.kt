package io.github.mirageyep.personalagent.data.repository

import androidx.room.withTransaction
import io.github.mirageyep.personalagent.core.common.IoDispatcher
import io.github.mirageyep.personalagent.core.security.SecretStore
import io.github.mirageyep.personalagent.data.db.AppDatabase
import io.github.mirageyep.personalagent.data.db.mapper.toDomain
import io.github.mirageyep.personalagent.data.db.mapper.toEntity
import io.github.mirageyep.personalagent.data.search.MessageWatcher
import io.github.mirageyep.personalagent.domain.backup.Backup
import io.github.mirageyep.personalagent.domain.backup.BackupStorage
import io.github.mirageyep.personalagent.domain.backup.RestorePlan
import io.github.mirageyep.personalagent.domain.backup.StoredData
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class BackupStorageImpl
@Inject
constructor(
    private val db: AppDatabase,
    private val secrets: SecretStore,
    @param:IoDispatcher private val io: CoroutineDispatcher,
    private val watcher: MessageWatcher = MessageWatcher.None
) : BackupStorage {
    private val dao = db.backupDao()

    override suspend fun read(): StoredData = db.withTransaction {
        StoredData(
            providers = dao.providers().map { it.toDomain(hasApiKey = false) },
            models = dao.models().map { it.toDomain() },
            personas = dao.personas().map { it.toDomain() },
            threads = dao.conversations().map { it.toDomain() },
            messages = dao.messages().map { it.toDomain() },
            memories = dao.memories().map { it.toDomain() },
            notes = dao.notes().map { it.toDomain() },
            reminders = dao.reminders().map { it.toDomain() },
            usage = dao.usage(Backup.MAX_USAGE).map { it.toDomain() },
            modes = dao.modes().map { it.toDomain() },
            tasks = dao.tasks().map { it.toDomain() }
        )
    }

    override suspend fun restore(plan: (StoredData) -> RestorePlan): RestorePlan = db.withTransaction {
        val result = plan(read())
        val add = result.add
        dao.addProviders(add.providers.map { it.toEntity() })
        dao.addModels(add.models.map { it.toEntity() })
        dao.addPersonas(add.personas.map { it.toEntity() })
        dao.replacePersonas(result.replacePersonas.map { it.toEntity() })
        result.emptyJournalId?.let { db.conversationDao().delete(it) }
        dao.addConversations(add.threads.map { it.toEntity() })
        // Parents come before their replies.
        dao.addMessages(add.messages.map { it.toEntity() })
        dao.addParts(add.messages.flatMap { m -> m.parts.map { it.toEntity() } })
        // Memories can point at each other in any order, so the links are set once all of them exist.
        dao.addMemories(add.memories.map { it.copy(supersededById = null).toEntity() })
        dao.replaceMemories(add.memories.filter { it.supersededById != null }.map { it.toEntity() })
        dao.addNotes(add.notes.map { it.toEntity() })
        dao.addReminders(add.reminders.map { it.toEntity() })
        dao.addUsage(add.usage.map { it.toEntity() })
        dao.addModes(add.modes.map { it.toEntity() })
        dao.addTasks(add.tasks.map { it.toEntity() })
        result
    }.also { watcher.restored() }

    override suspend fun deleteEverything() = withContext(io) {
        db.conversationDao().unlinkAllMessages()
        db.clearAllTables()
        watcher.clear()
        secrets.observeNames().first().forEach { secrets.remove(it) }
    }
}
