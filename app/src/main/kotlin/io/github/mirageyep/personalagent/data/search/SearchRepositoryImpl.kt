package io.github.mirageyep.personalagent.data.search

import android.util.Log
import io.github.mirageyep.personalagent.BuildConfig
import io.github.mirageyep.personalagent.core.common.DefaultDispatcher
import io.github.mirageyep.personalagent.data.db.dao.SearchDao
import io.github.mirageyep.personalagent.data.db.dao.SearchTextRow
import io.github.mirageyep.personalagent.data.db.dao.likeContains
import io.github.mirageyep.personalagent.data.db.mapper.toDomain
import io.github.mirageyep.personalagent.domain.chat.text
import io.github.mirageyep.personalagent.domain.model.Conversation
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.repository.MessageHit
import io.github.mirageyep.personalagent.domain.repository.SearchRepository
import io.github.mirageyep.personalagent.domain.search.SearchQuery
import io.github.mirageyep.personalagent.domain.search.SearchText
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** The database proposes messages, and [SearchQuery.find] decides (PLAN §9.6.3). */
class SearchRepositoryImpl
@Inject
constructor(
    private val dao: SearchDao,
    @param:DefaultDispatcher private val dispatcher: CoroutineDispatcher
) : SearchRepository {
    override suspend fun chats(query: SearchQuery): List<Conversation> = withContext(dispatcher) {
        dao.titled().filter { query.find(it.title.orEmpty()) != null }.map { it.toDomain() }
    }

    override suspend fun messages(query: SearchQuery, limit: Int): List<MessageHit> = withContext(dispatcher) {
        val start = System.nanoTime()
        val ids = dao.messagesWith(likeContains(query.longest))
        val hits = firstOf(ids, query, limit)
        if (BuildConfig.DEBUG) {
            // Never what was looked for or found.
            Log.d("Search", "${ids.size} candidates, ${hits.size} hits, ${(System.nanoTime() - start) / 1_000_000} ms")
        }
        hits
    }

    private suspend fun firstOf(ids: List<String>, query: SearchQuery, limit: Int): List<MessageHit> {
        val found = ArrayList<MessageHit>()
        // Shown only if no word begins with what was typed.
        val inTheMiddle = ArrayList<MessageHit>()
        for (batch in ids.chunked(BATCH)) {
            val rows = dao.texts(batch).groupBy { it.messageId }
            for (hit in batch.mapNotNull { rows[it]?.toHit() }) {
                val plain = SearchText.plain(hit.text)
                if (query.find(plain, anywhere = false) != null) {
                    found += hit
                    if (found.size == limit) return found
                } else if (found.isEmpty() && inTheMiddle.size < limit && query.find(plain) != null) {
                    inTheMiddle += hit
                }
            }
        }
        return found.ifEmpty { inTheMiddle }
    }

    private fun List<SearchTextRow>.toHit(): MessageHit {
        val parts = sortedBy { it.idx }.map { MessagePart("", it.messageId, it.idx, it.type, text = it.text) }
        return first().run { MessageHit(conversationId, messageId, conversationTitle, archived, parts.text(), at) }
    }

    private companion object {
        /** Read and compared together. The next keystroke ends a search between two of them. */
        const val BATCH = 100
    }
}
