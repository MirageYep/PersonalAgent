package io.github.mirageyep.personalagent.data.repository

import io.github.mirageyep.personalagent.data.db.dao.NoteDao
import io.github.mirageyep.personalagent.data.db.dao.likeContains
import io.github.mirageyep.personalagent.data.db.mapper.toDomain
import io.github.mirageyep.personalagent.data.db.mapper.toEntity
import io.github.mirageyep.personalagent.domain.model.Note
import io.github.mirageyep.personalagent.domain.repository.NoteRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class NoteRepositoryImpl
@Inject
constructor(private val dao: NoteDao) : NoteRepository {
    override fun observeNotes(query: String): Flow<List<Note>> {
        val q = query.trim()
        val rows = if (q.isEmpty()) dao.observeAll() else dao.observeMatching(likeContains(q))
        return rows.map { list -> list.map { it.toDomain() } }
    }

    override suspend fun get(id: String) = dao.get(id)?.toDomain()

    override suspend fun save(note: Note) = dao.upsert(note.toEntity())

    override suspend fun delete(id: String) = dao.take(id)?.toDomain()

    override suspend fun search(term: String, limit: Int): List<Note> {
        val t = term.trim()
        if (t.isEmpty()) return newest(limit)
        return dao.search(likeContains(t), limit).map { it.toDomain() }
    }

    override suspend fun createdBetween(from: Long, until: Long) = dao.createdBetween(from, until).map { it.toDomain() }

    override suspend fun newest(limit: Int) = dao.newest(limit).map { it.toDomain() }
}
