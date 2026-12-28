package io.github.mirageyep.personalagent.data.search

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.mirageyep.personalagent.data.db.dao.SearchDao
import io.github.mirageyep.personalagent.data.db.dao.SearchEntryRow
import io.github.mirageyep.personalagent.domain.chat.StartupGate
import io.github.mirageyep.personalagent.domain.search.SearchText
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The index of the messages (PLAN §9.6.3). It may lag behind or fail: [missing] says what a search has to read from the
 * chats itself. One coroutine, [watch], does all the work, one thing after the other.
 */
@Singleton
class MessageIndex
@Inject
constructor(
    private val db: SearchDatabase,
    private val chats: SearchDao,
    private val gate: StartupGate,
    @param:ApplicationContext private val context: Context
) : MessageWatcher {
    private sealed interface Event {
        class Saving(val id: String) : Event

        class Saved(val id: String, val turn: Long) : Event

        data object Changed : Event

        data object Restored : Event
    }

    /**
     * [open] are the messages that are not in the index, or not as they are now, each with the turn of its last save. The
     * turn is 0 for a reply that nobody here is writing, such as one of the last process.
     */
    private data class State(
        val ready: Boolean = false,
        val off: Boolean = false,
        val open: Map<String, Long> = emptyMap(),
        val turn: Long = 0,
        /** Goes up when a comparison that is running has become worthless. */
        val epoch: Int = 0
    )

    private val terms = db.termsDao()
    private val state = MutableStateFlow(State())
    private val events = Channel<Event>(Channel.UNLIMITED)
    private val work = Mutex()

    /** Messages that a search has to read itself. Null: all of them. */
    val missing: Set<String>? get() = state.value.run { if (ready && !off) open.keys else null }

    /** Newest first. Null: the index cannot be used. */
    suspend fun find(match: String): List<FoundRow>? = if (missing == null) null else orOff { terms.find(match) }

    override fun saving(id: String) {
        val before =
            state.getAndUpdate {
                if (it.off) it else it.copy(open = it.open + (id to it.turn + 1), turn = it.turn + 1)
            }
        // A reply is saved many times. Its old row has to go only once.
        if (!before.off && id !in before.open) events.trySend(Event.Saving(id))
    }

    override fun saved(id: String, finished: Boolean) {
        val now = state.value
        if (finished && !now.off) now.open[id]?.let { events.trySend(Event.Saved(id, it)) }
    }

    override fun changed() = send(Event.Changed)

    override fun restored() {
        outdate()
        send(Event.Restored)
    }

    private fun outdate() = state.update { it.copy(ready = false, epoch = it.epoch + 1) }

    private fun send(event: Event) {
        if (!state.value.off) events.trySend(event)
    }

    /** Runs with the app's process. */
    suspend fun watch() {
        gate.await()
        orOff {
            compare()
            var changed = false
            while (true) {
                when (val event = next(waitForQuiet = changed)) {
                    null, Event.Restored -> {
                        changed = false
                        compare()
                    }

                    Event.Changed -> changed = true

                    is Event.Saving -> work.withLock { terms.remove(listOf(event.id)) }

                    is Event.Saved -> {
                        work.withLock { write(chats.finishedOf(listOf(event.id))) }
                        // Unless it has been saved again meanwhile.
                        state.update { if (it.open[event.id] == event.turn) it.copy(open = it.open - event.id) else it }
                    }
                }
            }
        }
    }

    /** Null after a quiet time. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun next(waitForQuiet: Boolean): Event? = select {
        events.onReceive { it }
        if (waitForQuiet) onTimeout(QUIET_MS) { null }
    }

    /**
     * Finds out what is missing or too much, whatever happened before. In short steps, so that [clear] never waits for
     * long. Once it is outdated it stops: the event that is waiting starts it again.
     */
    private suspend fun compare() {
        val epoch = state.value.epoch

        suspend fun step(block: suspend () -> Unit) = work.withLock {
            (state.value.epoch == epoch).also { if (it) block() }
        }
        val finished = chats.finished()
        val indexed = terms.indexed().associate { it.id to it.size }
        val gone = indexed.keys - finished.mapTo(HashSet()) { it.id }
        val new = finished.filter { indexed[it.id] != it.size }
        for (ids in gone.chunked(BATCH)) if (!step { terms.remove(ids) }) return
        for (entries in new.chunked(BATCH)) if (!step { write(entries) }) return
        if (gone.isNotEmpty() || new.size > MANY) {
            step {
                terms.optimize()
                // Otherwise the log keeps the size of the whole index until the app ends.
                db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
            }
        }
        val unfinished = chats.unfinished().associateWith { 0L }
        state.update { s ->
            if (s.epoch == epoch) s.copy(ready = true, open = unfinished + s.open.filterValues { it > 0 }) else s
        }
    }

    /** The size was read before the text: if the text has changed in between, the next comparison sees it. */
    private suspend fun write(entries: List<SearchEntryRow>) {
        val texts = chats.texts(entries.map { it.id }).groupBy { it.messageId }
        val rows =
            entries.mapNotNull { e ->
                val text = texts[e.id]?.messageText() ?: return@mapNotNull null
                // A text without words gets a row as well, so that nobody looks for it again.
                val words = SearchText.terms(SearchText.plain(text)).joinToString(" ")
                MessageTermsEntity(messageId = e.id, at = e.at, seq = e.seq, size = e.size, terms = words)
            }
        if (rows.isNotEmpty()) terms.replace(rows)
    }

    /** No word stays behind: if emptying fails, the file goes. */
    override suspend fun clear() {
        outdate()
        work.withLock {
            try {
                terms.removeAll()
                terms.rebuild()
                db.clearAllTables()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                turnOff(e)
                db.close()
                db.openHelper.databaseName?.let { context.deleteDatabase(it) }
            }
        }
        send(Event.Restored)
    }

    /** Whatever goes wrong: until the next start every search reads the chats. */
    private suspend fun <T : Any> orOff(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        turnOff(e)
        null
    }

    private fun turnOff(e: Exception) {
        // The message of the exception could contain a query.
        Log.w("Search", "The index is off until the next start: ${e.javaClass.simpleName}")
        state.value = State(off = true)
        while (events.tryReceive().isSuccess) Unit
    }

    internal companion object {
        const val QUIET_MS = 10_000L

        /** Written in one transaction. */
        const val BATCH = 50

        /** So many new rows are worth tidying up. */
        const val MANY = 500
    }
}
