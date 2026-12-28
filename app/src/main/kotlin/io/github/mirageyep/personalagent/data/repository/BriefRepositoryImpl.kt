package io.github.mirageyep.personalagent.data.repository

import io.github.mirageyep.personalagent.data.db.dao.BriefDao
import io.github.mirageyep.personalagent.data.db.entity.BriefEntity
import io.github.mirageyep.personalagent.domain.repository.BriefRepository
import io.github.mirageyep.personalagent.domain.today.Brief
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

class BriefRepositoryImpl
@Inject
constructor(private val dao: BriefDao) : BriefRepository {
    override fun observe(): Flow<Brief?> = dao.observe().map { row ->
        row?.let {
            val lines = Json.decodeFromString<List<String>>(it.madeFrom)
            Brief(LocalDate.parse(it.day), it.text, lines, it.model, it.createdAt)
        }
    }

    override suspend fun save(brief: Brief) = dao.save(
        BriefEntity(
            brief.day.toString(),
            brief.text,
            Json.encodeToString(brief.madeFrom),
            brief.model,
            brief.createdAt
        )
    )
}
