package io.github.mirageyep.personalagent.data.search

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.SkipQueryVerification
import androidx.room.Transaction

/**
 * The words of the messages, in a file of their own: Android deletes a damaged database, and that must never be the one
 * with the chats. Everything here is made from the chats, so there is no migration. Raise [VERSION] when
 * `SearchText` changes, and the index fills itself anew.
 */
@Database(
    version = SearchDatabase.VERSION,
    exportSchema = true,
    entities = [MessageTermsEntity::class, MessageSearchEntity::class]
)
abstract class SearchDatabase : RoomDatabase() {
    abstract fun termsDao(): TermsDao

    companion object {
        const val NAME = "search.db"
        const val VERSION = 1
    }
}

/** The long column is the last one, so that SQLite does not read it for the others. */
@Entity(tableName = "message_terms", indices = [Index("message_id", unique = true)])
data class MessageTermsEntity(
    /** The index points to this number, so VACUUM must not change it. */
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "message_id") val messageId: String,
    /** When the message was created, and its number in the chat: the order of the hits. */
    val at: Long,
    val seq: Int,
    /** Of the text: shows that it changed although nobody could say so, because Android ended Cupcake. */
    val size: Int,
    /** `SearchText.terms` with spaces between them. */
    val terms: String
)

/** Room's triggers keep it in step with [MessageTermsEntity]. */
@Fts4(contentEntity = MessageTermsEntity::class, matchInfo = FtsOptions.MatchInfo.FTS3)
@Entity(tableName = "message_search")
data class MessageSearchEntity(val terms: String)

/** Where a message stands among the hits. */
data class FoundRow(@ColumnInfo(name = "message_id") val id: String, val at: Long, val seq: Int)

data class IndexedRow(@ColumnInfo(name = "message_id") val id: String, val size: Int)

@Dao
interface TermsDao {
    @Query(
        """SELECT t.message_id, t.at, t.seq FROM message_search JOIN message_terms t ON t.id = message_search.rowid
           WHERE message_search MATCH :match ORDER BY t.at DESC, t.seq DESC"""
    )
    suspend fun find(match: String): List<FoundRow>

    @Query("SELECT message_id, size FROM message_terms")
    suspend fun indexed(): List<IndexedRow>

    @Query("DELETE FROM message_terms WHERE message_id IN (:ids)")
    suspend fun remove(ids: List<String>): Int

    @Insert
    suspend fun insert(rows: List<MessageTermsEntity>)

    @Transaction
    suspend fun replace(rows: List<MessageTermsEntity>) {
        remove(rows.map { it.messageId })
        insert(rows)
    }

    /** Takes the words of removed rows out of the index. */
    @SkipQueryVerification
    @Query("INSERT INTO message_search(message_search) VALUES('optimize')")
    suspend fun optimize()

    @Query("DELETE FROM message_terms")
    suspend fun removeAll()

    @SkipQueryVerification
    @Query("INSERT INTO message_search(message_search) VALUES('rebuild')")
    suspend fun rebuild()
}
