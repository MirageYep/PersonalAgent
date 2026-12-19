package io.github.mirageyep.personalagent.data.repository

import io.github.mirageyep.personalagent.data.db.dao.ReminderDao
import io.github.mirageyep.personalagent.data.db.mapper.toDomain
import io.github.mirageyep.personalagent.data.db.mapper.toEntity
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.repository.ReminderRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ReminderRepositoryImpl
@Inject
constructor(private val dao: ReminderDao) : ReminderRepository {
    override fun observeReminders(statuses: Set<ReminderStatus>): Flow<List<Reminder>> =
        dao.observeByStatus(statuses.toList()).map { rows -> rows.map { it.toDomain() } }

    override fun observeForConversation(conversationId: String): Flow<List<Reminder>> =
        dao.observeForConversation(conversationId).map { rows -> rows.map { it.toDomain() } }

    override suspend fun get(id: String) = dao.get(id)?.toDomain()

    override suspend fun save(reminder: Reminder) = dao.upsert(reminder.toEntity())

    override suspend fun withStatus(status: ReminderStatus) = dao.withStatus(status).map { it.toDomain() }

    override suspend fun count(status: ReminderStatus) = dao.count(status)
}
