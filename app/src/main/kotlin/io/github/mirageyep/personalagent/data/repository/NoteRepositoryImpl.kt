package io.github.mirageyep.personalagent.data.repository

import io.github.mirageyep.personalagent.data.db.dao.NoteDao
import io.github.mirageyep.personalagent.data.db.mapper.toDomain
import io.github.mirageyep.personalagent.data.db.mapper.toEntity
import io.github.mirageyep.personalagent.domain.model.Note
import io.github.mirageyep.personalagent.domain.repository.NoteRepository
import io.github.mirageyep.personalagent.domain.search.NoteSearch
import io.github.mirageyep.personalagent.domain.search.SearchQuery
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class NoteRepositoryImpl
@Inject
constructor(private val dao: NoteDao) : NoteRepository {
    override fun observeNotes(query: SearchQuery?): Flow<List<Note>> = dao.observeAll().map { rows ->
        rows.map { it.toDomain() }.filter { query == null || NoteSearch.matches(it, query) }
    }

    override suspend fun get(id: String) = dao.get(id)?.toDomain()

    override suspend fun save(note: Note) = dao.upsert(note.toEntity())

    override suspend fun delete(id: String) = dao.take(id)?.toDomain()

    override suspend fun search(query: SearchQuery, limit: Int): List<Note> =
        NoteSearch.find(dao.all().map { it.toDomain() }, query, limit)

    override suspend fun createdBetween(from: Long, until: Long) = dao.createdBetween(from, until).map { it.toDomain() }

    override suspend fun newest(limit: Int) = dao.newest(limit).map { it.toDomain() }
}
