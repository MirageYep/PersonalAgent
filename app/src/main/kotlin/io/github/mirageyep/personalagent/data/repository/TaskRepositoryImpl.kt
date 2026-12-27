package io.github.mirageyep.personalagent.data.repository

import io.github.mirageyep.personalagent.data.db.dao.TaskDao
import io.github.mirageyep.personalagent.data.db.mapper.toDomain
import io.github.mirageyep.personalagent.data.db.mapper.toEntity
import io.github.mirageyep.personalagent.domain.model.ScheduledTask
import io.github.mirageyep.personalagent.domain.repository.TaskRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class TaskRepositoryImpl
@Inject
constructor(private val dao: TaskDao) : TaskRepository {
    override fun observeTasks(): Flow<List<ScheduledTask>> = dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun getTask(id: String) = dao.get(id)?.toDomain()

    override suspend fun saveTask(task: ScheduledTask) = dao.upsert(task.toEntity())

    override suspend fun deleteTask(id: String) = dao.delete(id)
}
