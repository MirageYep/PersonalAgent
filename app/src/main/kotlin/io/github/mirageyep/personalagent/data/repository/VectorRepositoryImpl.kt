package io.github.mirageyep.personalagent.data.repository

import io.github.mirageyep.personalagent.data.db.dao.MemoryDao
import io.github.mirageyep.personalagent.data.db.entity.MemoryEmbeddingEntity
import io.github.mirageyep.personalagent.domain.repository.MemoryVector
import io.github.mirageyep.personalagent.domain.repository.VectorRepository
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Inject
import kotlinx.coroutines.flow.map

class VectorRepositoryImpl
@Inject
constructor(private val dao: MemoryDao) : VectorRepository {
    override fun observeHashes(space: String) =
        dao.observeHashes(space).map { rows -> rows.associate { it.memoryId to it.contentHash } }

    override suspend fun load(space: String) =
        dao.embeddings(space).map { MemoryVector(it.memoryId, it.contentHash, floats(it.vector)) }

    override suspend fun save(space: String, vectors: List<MemoryVector>) =
        dao.saveEmbeddings(vectors.map { MemoryEmbeddingEntity(it.memoryId, space, it.contentHash, bytes(it.vector)) })

    override suspend fun clear() = dao.clearEmbeddings()

    private fun bytes(vector: FloatArray): ByteArray =
        ByteBuffer.allocate(vector.size * Float.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            .apply { asFloatBuffer().put(vector) }.array()

    private fun floats(bytes: ByteArray): FloatArray = FloatArray(bytes.size / Float.SIZE_BYTES)
        .also { ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it) }
}
