package io.github.mirageyep.personalagent.data.db

import android.app.Application
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.data.db.mapper.toDomain
import io.github.mirageyep.personalagent.data.repository.ModelRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.NoteRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.ReminderRepositoryImpl
import io.github.mirageyep.personalagent.domain.model.Note
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Opens databases as older versions left them. They are built from the exported schemas in `app/schemas`. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class MigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val file = context.getDatabasePath("old.db")

    private fun create(version: Int, fill: SQLiteDatabase.() -> Unit) {
        val schema = File("schemas/${AppDatabase::class.java.canonicalName}/$version.json").readText()
        val database = Json.parseToJsonElement(schema).jsonObject.getValue("database").jsonObject
        file.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            database.getValue("entities").jsonArray.map { it.jsonObject }.forEach { entity ->
                val table = entity.getValue("tableName").jsonPrimitive.content

                fun run(sql: String) = db.execSQL(sql.replace("\${TABLE_NAME}", table))
                run(entity.getValue("createSql").jsonPrimitive.content)
                entity["indices"]?.jsonArray.orEmpty().forEach {
                    run(it.jsonObject.getValue("createSql").jsonPrimitive.content)
                }
            }
            database.getValue("setupQueries").jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
            db.fill()
            db.version = version
        }
    }

    private fun SQLiteDatabase.add(table: String, vararg values: Pair<String, Any?>) {
        val row = ContentValues()
        values.forEach { (column, value) ->
            when (value) {
                null -> row.putNull(column)
                is Number -> row.put(column, value.toLong())
                else -> row.put(column, value.toString())
            }
        }
        insertOrThrow(table, null, row)
    }

    private fun SQLiteDatabase.addProvider(id: String, presetId: String?, baseUrl: String) = add(
        "providers",
        "id" to id,
        "name" to id,
        "preset_id" to presetId,
        "api_format" to "OPENAI_CHAT",
        "base_url" to baseUrl,
        "auth_scheme" to "BEARER",
        "headers_json" to "[]",
        "options_json" to "{}",
        "enabled" to 1,
        "sort_order" to 0,
        "created_at" to 1,
        "updated_at" to 1
    )

    private fun SQLiteDatabase.addTextModel(providerId: String, modelId: String) = add(
        "models",
        "id" to "$providerId/$modelId",
        "provider_id" to providerId,
        "model_id" to modelId,
        "display_name" to "My $modelId",
        "cap_vision" to 0,
        "cap_pdf" to 0,
        "cap_tools" to 1,
        "cap_reasoning" to 1,
        "reasoning_efforts" to "LOW,HIGH",
        "cap_disable_reasoning" to 1,
        "cap_temperature" to 1,
        "cap_structured" to 0,
        "def_show_thinking" to 1,
        "favorite" to 1,
        "enabled" to 1,
        "source" to "PRESET",
        "sort_order" to 0,
        "created_at" to 1,
        "updated_at" to 1
    )

    @Test
    fun `1 to 2 lets saved DeepSeek Flash models read images and changes nothing else`() = runTest {
        create(version = 1) {
            addProvider("preset", "deepseek", "https://proxy.example/deepseek")
            addProvider("custom", null, "https://api.deepseek.com/anthropic")
            addProvider("other", null, "https://llm.example/v1")
            addTextModel("preset", "deepseek-flash")
            addTextModel("preset", "deepseek-v4-pro")
            addTextModel("custom", "deepseek-flash")
            addTextModel("other", "deepseek-flash")
        }
        val db =
            Room.databaseBuilder(context, AppDatabase::class.java, file.path)
                .addMigrations(*ALL_MIGRATIONS)
                .allowMainThreadQueries()
                .build()
        val models = ModelRepositoryImpl(db.modelDao(), Clock { 2 }).observeModels().first().associateBy { it.id }
        db.close()
        assertThat(models.filterValues { it.capabilities.vision }.keys)
            .containsExactly("preset/deepseek-flash", "custom/deepseek-flash")
        val flash = models.getValue("preset/deepseek-flash")
        assertThat(flash.displayName).isEqualTo("My deepseek-flash")
        assertThat(flash.favorite && flash.capabilities.tools && flash.capabilities.reasoning).isTrue()
    }

    private fun SQLiteDatabase.addThread() {
        add(
            "personas",
            "id" to "mine",
            "name" to "Fox",
            "glyph" to "F",
            "system_prompt" to "Be a fox.",
            "uses_memory" to 1,
            "is_builtin" to 0,
            "is_default" to 0,
            "sort_order" to 9,
            "created_at" to 1,
            "updated_at" to 1
        )
        add(
            "conversations",
            "id" to "c1",
            "title" to "Old thread",
            "title_source" to "USER",
            "persona_id" to "mine",
            "pinned" to 0,
            "archived" to 0,
            "incognito" to 0,
            "created_at" to 1,
            "updated_at" to 1,
            "total_in_tokens" to 10,
            "total_out_tokens" to 5,
            "total_cost_usd" to 0
        )
        add(
            "messages",
            "id" to "m1",
            "conversation_id" to "c1",
            "seq" to 0,
            "role" to "USER",
            "status" to "COMPLETE",
            "created_at" to 1,
            "memory_ids_used" to ""
        )
        add(
            "message_parts",
            "id" to "m1-0",
            "message_id" to "m1",
            "idx" to 0,
            "type" to "TEXT",
            "text" to "Hello",
            "is_error" to 0
        )
    }

    private fun open(vararg migrations: androidx.room.migration.Migration) =
        Room.databaseBuilder(context, AppDatabase::class.java, file.path)
            .addMigrations(*migrations)
            .allowMainThreadQueries()
            .build()

    private suspend fun assertThreadKept(db: AppDatabase) {
        val thread = db.conversationDao().get("c1")!!.toDomain()
        assertThat(thread.title).isEqualTo("Old thread")
        assertThat(thread.totalInTokens).isEqualTo(10)
        assertThat(listOf(thread.toolsEnabled, thread.workspaceDir, thread.toolGrants))
            .containsExactly(false, null, emptyList<String>()).inOrder()
        assertThat(db.personaDao().get("mine")!!.toDomain().toolsEnabled).isFalse()
        val part = db.messageDao().get("m1")!!.toDomain().parts.single()
        assertThat(part.text to part.toolStatus).isEqualTo("Hello" to null)
    }

    @Test
    fun `2 to 3 adds the tool columns and keeps every thread`() = runTest {
        create(version = 2) { addThread() }
        val db = open(*ALL_MIGRATIONS)
        assertThreadKept(db)
        db.close()
    }

    @Test
    fun `1 to 6 runs every migration`() = runTest {
        create(version = 1) { addThread() }
        val db = open(*ALL_MIGRATIONS)
        assertThreadKept(db)
        db.close()
    }

    @Test
    fun `3 to 4 adds file names to parts and keeps every thread`() = runTest {
        create(version = 3) { addThread() }
        val db = open(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
        assertThreadKept(db)
        assertThat(db.messageDao().get("m1")!!.toDomain().parts.single().fileName).isNull()
        db.close()
    }

    @Test
    fun `4 to 5 adds notes, reminders and web search columns and keeps every thread`() = runTest {
        create(version = 4) { addThread() }
        val db = open(MIGRATION_4_5, MIGRATION_5_6)
        assertThreadKept(db)
        val message = db.messageDao().get("m1")!!.toDomain()
        assertThat(message.usage).isNull()
        assertThat(message.parts.single().citationsJson).isNull()

        // The new tables work and point at the old thread.
        val notes = NoteRepositoryImpl(db.noteDao())
        notes.save(Note("n1", "Boiler", "Serviced in October", "c1", "m1", 1, 1))
        assertThat(notes.search("october", 10).map { it.id }).containsExactly("n1")
        val reminders = ReminderRepositoryImpl(db.reminderDao())
        reminders.save(
            Reminder(
                "r1",
                "Call Mom",
                5_000,
                "Asia/Shanghai",
                sourceConversationId = "c1",
                createdAt = 1,
                updatedAt = 1
            )
        )
        assertThat(reminders.withStatus(ReminderStatus.PENDING).map { it.id }).containsExactly("r1")

        // Deleting the thread keeps both and clears their links.
        db.conversationDao().delete("c1")
        assertThat(notes.get("n1")!!.sourceConversationId to notes.get("n1")!!.sourceMessageId).isEqualTo(null to null)
        assertThat(reminders.get("r1")!!.sourceConversationId).isNull()
        db.close()
    }

    @Test
    fun `5 to 6 adds one-hour cache writes and keeps every thread and its usage`() = runTest {
        create(version = 5) {
            addThread()
            update(
                "messages",
                ContentValues().apply {
                    put("in_tokens", 3_640)
                    put("cache_write_tokens", 600)
                },
                "id = 'm1'",
                null
            )
            add(
                "usage_events",
                "id" to "u1",
                "at" to 1,
                "purpose" to "CHAT",
                "in_tokens" to 3_640,
                "cache_write_tokens" to 600,
                "cost_usd" to 0
            )
        }
        val db = open(MIGRATION_5_6)
        assertThreadKept(db)
        val usage = db.messageDao().get("m1")!!.toDomain().usage!!
        assertThat(usage.cacheWriteTokens to usage.cacheWrite1hTokens).isEqualTo(600 to null)
        assertThat(db.usageDao().observeCostSince(0).first()).isEqualTo(0.0)
        db.close()
    }
}
