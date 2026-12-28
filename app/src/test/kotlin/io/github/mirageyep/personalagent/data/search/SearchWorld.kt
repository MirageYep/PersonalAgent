package io.github.mirageyep.personalagent.data.search

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import io.github.mirageyep.personalagent.data.db.AppDatabase
import io.github.mirageyep.personalagent.data.repository.ConversationRepositoryImpl
import io.github.mirageyep.personalagent.domain.chat.StartupGate
import io.github.mirageyep.personalagent.domain.model.Message
import io.github.mirageyep.personalagent.domain.model.MessagePart
import io.github.mirageyep.personalagent.domain.model.MessageRole
import io.github.mirageyep.personalagent.domain.model.MessageStatus
import io.github.mirageyep.personalagent.domain.model.PartType
import io.github.mirageyep.personalagent.domain.search.SearchQuery
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** The chats and their index, on real threads as in the app. */
class SearchWorld(file: Boolean = false) {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun <T : RoomDatabase> database(type: Class<T>, name: String?) =
        (if (name == null) Room.inMemoryDatabaseBuilder(context, type) else Room.databaseBuilder(context, type, name))
            .allowMainThreadQueries().build()

    val db = database(AppDatabase::class.java, "chats.db".takeIf { file })
    var searchDb = database(SearchDatabase::class.java, SearchDatabase.NAME.takeIf { file })
        private set
    private val scope = CoroutineScope(Dispatchers.Default)
    private var watching: Job? = null
    private var seq = 0

    lateinit var index: MessageIndex
        private set
    lateinit var chats: ConversationRepositoryImpl
        private set
    lateinit var search: SearchRepositoryImpl
        private set

    init {
        process()
    }

    private fun process() {
        index = MessageIndex(searchDb, db.searchDao(), StartupGate().apply { open() }, context)
        chats = ConversationRepositoryImpl(db.conversationDao(), db.messageDao(), index)
        search = SearchRepositoryImpl(db.searchDao(), index, Dispatchers.Unconfined)
    }

    fun watch() {
        watching = scope.launch { index.watch() }
    }

    /** Writes past the index, as a restore does. */
    val beside = ConversationRepositoryImpl(db.conversationDao(), db.messageDao())

    /** A search beside an index that never starts. */
    fun withoutIndex() = SearchRepositoryImpl(
        db.searchDao(),
        MessageIndex(searchDb, db.searchDao(), StartupGate(), context),
        Dispatchers.Unconfined
    )

    /** Ends the process at whatever point it is, and starts the next one. */
    suspend fun restart() {
        watching?.cancelAndJoin()
        process()
        chats.markInterrupted(Long.MAX_VALUE)
        watch()
    }

    /** After somebody has touched the file. */
    fun reopenIndex() {
        searchDb = database(SearchDatabase::class.java, SearchDatabase.NAME)
        process()
    }

    suspend fun stop() = watching?.cancelAndJoin()

    suspend fun close() {
        stop()
        db.close()
        searchDb.close()
    }

    suspend fun until(what: suspend () -> Boolean) = withContext(Dispatchers.IO) {
        withTimeout(20_000) { while (!what()) delay(2) }
    }

    suspend fun settle() = until { index.missing?.isEmpty() == true }

    suspend fun say(
        id: String,
        vararg parts: Any,
        chat: String = "c1",
        task: String? = null,
        status: MessageStatus = MessageStatus.COMPLETE,
        at: Int = seq++,
        into: ConversationRepositoryImpl = chats
    ) = into.saveMessage(
        Message(
            id = id,
            conversationId = chat,
            parentId = null,
            seq = at,
            role = MessageRole.USER,
            status = status,
            createdAt = 10L + at,
            taskId = task,
            parts =
                parts.mapIndexed { i, p ->
                    if (p is MessagePart) {
                        p.copy(id = "$id-$i", messageId = id, idx = i)
                    } else {
                        MessagePart("$id-$i", id, i, PartType.TEXT, text = p as String)
                    }
                }
        )
    )

    suspend fun found(typed: String, limit: Int = 100) =
        search.messages(SearchQuery.of(typed)!!, limit).map { it.messageId }

    suspend fun indexed() = searchDb.termsDao().indexed().map { it.id }

    fun count(sql: String): Int = searchDb.openHelper.readableDatabase.query(sql).use {
        it.moveToFirst()
        it.getInt(0)
    }
}
