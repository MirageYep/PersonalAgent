package io.github.mirageyep.personalagent.data.repository

import io.github.mirageyep.personalagent.data.db.dao.ModeDao
import io.github.mirageyep.personalagent.data.db.mapper.toDomain
import io.github.mirageyep.personalagent.data.db.mapper.toEntity
import io.github.mirageyep.personalagent.domain.model.ChatMode
import io.github.mirageyep.personalagent.domain.repository.ModeRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ModeRepositoryImpl
@Inject
constructor(private val dao: ModeDao) : ModeRepository {
    override fun observeModes(): Flow<List<ChatMode>> = dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun getMode(id: String) = dao.get(id)?.toDomain()

    override suspend fun saveModes(modes: List<ChatMode>) = dao.upsertAll(modes.map { it.toEntity() })

    override suspend fun deleteMode(id: String) = dao.delete(id)
}
