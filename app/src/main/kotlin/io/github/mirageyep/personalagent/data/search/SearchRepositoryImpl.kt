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

/** The index proposes messages, the chats those that it does not have, and [SearchQuery.find] decides (PLAN §9.6.3). */
class SearchRepositoryImpl
@Inject
constructor(
    private val dao: SearchDao,
    private val index: MessageIndex,
    @param:DefaultDispatcher private val dispatcher: CoroutineDispatcher
) : SearchRepository {
    override suspend fun chats(query: SearchQuery): List<Conversation> = withContext(dispatcher) {
        dao.titled().filter { query.find(it.title.orEmpty()) != null }.map { it.toDomain() }
    }

    override suspend fun messages(query: SearchQuery, limit: Int): List<MessageHit> = withContext(dispatcher) {
        val start = System.nanoTime()
        val fromIndex = indexed(query)
        var hits = if (fromIndex == null) emptyList() else firstOf(fromIndex, query, limit)
        if (hits.isEmpty()) {
            // Without the index, or because it knows that only the middle of a word is left.
            val all = dao.messagesWith(likeContains(query.longest))
            hits = firstOf(all, query, limit, anywhere = fromIndex != null)
        }
        if (BuildConfig.DEBUG) {
            // Never what was looked for or found.
            Log.d(
                "Search",
                "${fromIndex?.size ?: "no"} candidates of the index, ${hits.size} hits, ${(System.nanoTime() - start) / 1_000_000} ms"
            )
        }
        hits
    }

    /** All that can have the words, newest first. Null when the index cannot say. */
    private suspend fun indexed(query: SearchQuery): List<String>? {
        val match = query.match ?: return null
        // Asked twice: a message can come into the index, or leave it, while it is searched.
        val before = index.missing ?: return null
        val found = index.find(match) ?: return null
        val open = before + (index.missing ?: return null)
        val written = open.chunked(BATCH).flatMap { dao.messagesWithin(it, likeContains(query.longest)) }
        return (found.filter { it.id !in open } + written)
            .sortedWith(compareByDescending(FoundRow::at).thenByDescending(FoundRow::seq)).map { it.id }
    }

    /** With [anywhere] the middle of a word is as good as its beginning, and the first [limit] hits are enough. */
    private suspend fun firstOf(
        ids: List<String>,
        query: SearchQuery,
        limit: Int,
        anywhere: Boolean = false
    ): List<MessageHit> {
        val found = ArrayList<MessageHit>()
        // Shown only if no word begins with what was typed.
        val inTheMiddle = ArrayList<MessageHit>()
        for (batch in ids.chunked(BATCH)) {
            val rows = dao.texts(batch).groupBy { it.messageId }
            for (hit in batch.mapNotNull { rows[it]?.toHit() }) {
                val plain = SearchText.plain(hit.text)
                if (query.find(plain, anywhere) != null) {
                    found += hit
                    if (found.size == limit) return found
                } else if (found.isEmpty() && inTheMiddle.size < limit && query.find(plain) != null) {
                    inTheMiddle += hit
                }
            }
        }
        return found.ifEmpty { inTheMiddle }
    }

    private fun List<SearchTextRow>.toHit(): MessageHit =
        first().run { MessageHit(conversationId, messageId, conversationTitle, archived, messageText(), at) }

    private companion object {
        /** Read and compared together. The next keystroke ends a search between two of them. */
        const val BATCH = 40
    }
}

/** The text of one message, as `Message.text()` makes it. */
internal fun List<SearchTextRow>.messageText(): String =
    sortedBy { it.idx }.map { MessagePart("", it.messageId, it.idx, it.type, text = it.text) }.text()
