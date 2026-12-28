package io.github.mirageyep.personalagent.data.repository

import io.github.mirageyep.personalagent.data.db.dao.LifeMapDao
import io.github.mirageyep.personalagent.data.db.entity.LifePageEntity
import io.github.mirageyep.personalagent.data.db.entity.LifeSentences
import io.github.mirageyep.personalagent.domain.memory.LifePage
import io.github.mirageyep.personalagent.domain.memory.LifeTopic
import io.github.mirageyep.personalagent.domain.repository.LifeMapRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.map

class LifeMapRepositoryImpl
@Inject
constructor(private val dao: LifeMapDao) : LifeMapRepository {
    override fun observe() = dao.observe().map { rows ->
        rows.mapNotNull { row ->
            val topic = LifeTopic.entries.firstOrNull { it.name == row.topic } ?: return@mapNotNull null
            LifePage(topic, LifeSentences.decode(row.sentences), row.model, row.createdAt)
        }
    }

    override suspend fun replace(pages: List<LifePage>) = dao.replace(
        pages.map {
            LifePageEntity(it.topic.name, LifeSentences.encode(it.sentences), it.model, it.createdAt)
        }
    )
}
