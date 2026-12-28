package io.github.mirageyep.personalagent.data.db

import android.app.Application
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.data.catalog.CatalogParser
import io.github.mirageyep.personalagent.data.db.entity.BriefEntity
import io.github.mirageyep.personalagent.data.db.entity.LifePageEntity
import io.github.mirageyep.personalagent.data.db.entity.MemoryEmbeddingEntity
import io.github.mirageyep.personalagent.data.db.mapper.toDomain
import io.github.mirageyep.personalagent.data.repository.ModeRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.ModelRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.NoteRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.ReminderRepositoryImpl
import io.github.mirageyep.personalagent.data.repository.TaskRepositoryImpl
import io.github.mirageyep.personalagent.domain.llm.TokenUsage
import io.github.mirageyep.personalagent.domain.model.ChatMode
import io.github.mirageyep.personalagent.domain.model.LongPromptPrice
import io.github.mirageyep.personalagent.domain.model.MemorySource
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.model.Note
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.Reminder
import io.github.mirageyep.personalagent.domain.model.ReminderStatus
import io.github.mirageyep.personalagent.domain.search.SearchQuery
import io.github.mirageyep.personalagent.testing.testTask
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
                is Double -> row.put(column, value)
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
    fun `1 to 13 runs every migration`() = runTest {
        create(version = 1) { addThread() }
        val db = open(*ALL_MIGRATIONS)
        assertThreadKept(db)
        db.close()
    }

    @Test
    fun `3 to 4 adds file names to parts and keeps every thread`() = runTest {
        create(version = 3) { addThread() }
        val db = open(*ALL_MIGRATIONS.drop(2).toTypedArray())
        assertThreadKept(db)
        assertThat(db.messageDao().get("m1")!!.toDomain().parts.single().fileName).isNull()
        db.close()
    }

    @Test
    fun `4 to 5 adds notes, reminders and web search columns and keeps every thread`() = runTest {
        create(version = 4) { addThread() }
        val db = open(*ALL_MIGRATIONS.drop(3).toTypedArray())
        assertThreadKept(db)
        val message = db.messageDao().get("m1")!!.toDomain()
        assertThat(message.usage).isNull()
        assertThat(message.parts.single().citationsJson).isNull()

        // The new tables work and point at the old thread.
        val notes = NoteRepositoryImpl(db.noteDao())
        notes.save(Note("n1", "Boiler", "Serviced in October", "c1", "m1", 1, 1))
        assertThat(notes.search(SearchQuery.of("october")!!, 10).map { it.id }).containsExactly("n1")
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
        val db = open(*ALL_MIGRATIONS.drop(4).toTypedArray())
        assertThreadKept(db)
        val usage = db.messageDao().get("m1")!!.toDomain().usage!!
        assertThat(usage.cacheWriteTokens to usage.cacheWrite1hTokens).isEqualTo(600 to null)
        val event = db.usageDao().page(0, 10, 0, "", 10).single().toDomain()
        assertThat(event.usage).isEqualTo(TokenUsage(inputTokens = 3_640, cacheWriteTokens = 600))
        assertThat(event.costUsd).isEqualTo(0.0)
        db.close()
    }

    private fun SQLiteDatabase.addGpt(
        providerId: String,
        modelId: String,
        efforts: String = "LOW,MEDIUM,HIGH",
        priceIn: Double = 2.0,
        cacheRead: Double? = null,
        contextWindow: Int? = null
    ) = add(
        "models",
        "id" to "$providerId/$modelId",
        "provider_id" to providerId,
        "model_id" to modelId,
        "display_name" to modelId,
        "context_window" to contextWindow,
        "cap_vision" to 1,
        "cap_pdf" to 0,
        "cap_tools" to 1,
        "cap_reasoning" to 1,
        "reasoning_efforts" to efforts,
        "cap_disable_reasoning" to 1,
        "cap_temperature" to 1,
        "cap_structured" to 0,
        "price_in" to priceIn,
        "price_out" to 10.0,
        "price_cache_read" to cacheRead,
        "def_show_thinking" to 1,
        "favorite" to 0,
        "enabled" to 1,
        "source" to "PRESET",
        "sort_order" to 0,
        "created_at" to 1,
        "updated_at" to 1
    )

    @Test
    fun `6 to 7 moves OpenAI preset providers on api_openai_com to Responses and changes nothing else`() = runTest {
        create(version = 6) {
            addThread()
            addProvider("official", "openai", "https://api.openai.com/v1")
            addProvider("relay", "openai", "https://relay.example.com/v1")
            addProvider("custom", null, "https://api.openai.com/v1")
            addProvider("official2", "openai", "https://api.openai.com/v1")
            addGpt("official", "gpt-6.2-sol")
            addGpt("official", "gpt-6.3-astra", efforts = "low,none,high", priceIn = 8.0, contextWindow = 400_000)
            addGpt("official", "gpt-6-luna", priceIn = 0.1)
            addGpt("official", "gpt-6.1-terra", priceIn = 1.0)
            add(
                "models",
                "id" to "official2/edited",
                "provider_id" to "official2",
                "model_id" to "gpt-6.2-sol",
                "display_name" to "Edited Sol",
                "cap_vision" to 1,
                "cap_pdf" to 0,
                "cap_tools" to 1,
                "cap_reasoning" to 1,
                "reasoning_efforts" to "LOW",
                "cap_disable_reasoning" to 1,
                "cap_temperature" to 0,
                "cap_structured" to 0,
                "price_in" to 3.0,
                "def_show_thinking" to 1,
                "favorite" to 0,
                "enabled" to 1,
                "source" to "MANUAL",
                "sort_order" to 1,
                "created_at" to 1,
                "updated_at" to 1
            )
            addGpt("relay", "gpt-6.2-sol")
            addGpt("custom", "gpt-6.2-sol")
        }
        val db = open(*ALL_MIGRATIONS)
        assertThreadKept(db)
        val providers = db.providerDao().observeAll().first().associate { it.id to it.apiFormat.toString() }
        assertThat(providers)
            .containsExactly(
                "official",
                "OPENAI_RESPONSES",
                "official2",
                "OPENAI_RESPONSES",
                "relay",
                "OPENAI_CHAT",
                "custom",
                "OPENAI_CHAT"
            )
        val models = ModelRepositoryImpl(db.modelDao(), Clock { 2 }).observeModels().first().associateBy { it.id }
        db.close()
        val sol = models.getValue("official/gpt-6.2-sol")
        assertThat(sol.pricing!!.cacheReadPerMTok to sol.pricing!!.cacheWritePerMTok).isEqualTo(0.1 to 2.5)
        assertThat(sol.contextWindow to sol.maxOutputTokens).isEqualTo(1_050_000 to 128_000)
        assertThat(sol.capabilities.canDisableReasoning).isFalse()
        // The user offered none on this Astra row, and set its window: both stay.
        val astra = models.getValue("official/gpt-6.3-astra")
        assertThat(astra.capabilities.canDisableReasoning).isTrue()
        assertThat(astra.contextWindow).isEqualTo(400_000)
        assertThat(astra.pricing!!.cacheReadPerMTok).isEqualTo(0.4)
        assertThat(models.getValue("official/gpt-6-luna").pricing!!.cacheWritePerMTok).isEqualTo(0.125)
        assertThat(models.getValue("official/gpt-6-luna").capabilities.canDisableReasoning).isTrue()
        // Not one of the preset's three, and a row with an edited price: untouched.
        assertThat(models.getValue("official/gpt-6.1-terra").pricing!!.cacheReadPerMTok).isNull()
        assertThat(models.getValue("official/gpt-6.1-terra").contextWindow).isNull()
        assertThat(models.getValue("official2/edited").pricing!!.cacheReadPerMTok).isNull()
        for (other in listOf("relay/gpt-6.2-sol", "custom/gpt-6.2-sol")) {
            val m = models.getValue(other)
            assertThat(m.pricing!!.cacheReadPerMTok).isNull()
            assertThat(m.contextWindow).isNull()
            assertThat(m.capabilities.canDisableReasoning).isTrue()
        }
    }

    private fun SQLiteDatabase.addGemini(providerId: String, modelId: String, vararg changes: Pair<String, Any?>) {
        addTextModel(providerId, modelId)
        if (changes.isEmpty()) return
        val row = ContentValues()
        changes.forEach { (column, value) ->
            if (value is Double) row.put(column, value) else row.put(column, value.toString())
        }
        update("models", row, "id = ?", arrayOf("$providerId/$modelId"))
    }

    @Test
    fun `7 to 8 fills in what is missing on Gemini models and leaves everything typed alone`() = runTest {
        val google = "https://generativelanguage.googleapis.com/v1beta"
        create(version = 7) {
            addThread()
            addProvider("preset", "gemini-openai", "$google/openai")
            addProvider("native", null, google)
            addProvider("relay", "gemini-openai", "https://relay.example.com/v1")
            addProvider("fake", null, "https://generativelanguage.googleapis.com.evil.example/v1beta")
            for (model in listOf("gemini-3.8-flash", "gemini-4-hydrogen", "gemini-3.5-flash-lite", "gemini-4-carbon")) {
                addGemini("preset", model)
            }
            addGemini("native", "gemini-helium")
            addGemini(
                "native",
                "gemini-4-neon",
                "context_window" to 200_000,
                "max_output_tokens" to 8_000,
                "price_in" to 1.0,
                "reasoning_efforts" to "none,LOW"
            )
            addGemini("native", "gemini-2.5-flash")
            addGemini("relay", "gemini-helium")
            addGemini("fake", "gemini-helium")
        }
        val db = open(*ALL_MIGRATIONS)
        assertThreadKept(db)
        val providers = db.providerDao().observeAll().first()
        assertThat(providers.map { it.apiFormat.toString() }.distinct()).containsExactly("OPENAI_CHAT")
        val models = ModelRepositoryImpl(db.modelDao(), Clock { 2 }).observeModels().first().associateBy { it.id }
        db.close()

        fun limits(id: String) = models.getValue(id).let { it.contextWindow to it.maxOutputTokens }
        fun prices(id: String) = models.getValue(id).pricing?.let {
            listOf(it.inputPerMTok, it.outputPerMTok, it.cacheReadPerMTok, it.cacheWritePerMTok)
        }
        for (id in listOf("gemini-3.8-flash", "gemini-4-hydrogen", "gemini-3.5-flash-lite", "gemini-4-carbon")) {
            assertThat(limits("preset/$id")).isEqualTo(1_048_576 to 65_536)
            assertThat(models.getValue("preset/$id").capabilities.canDisableReasoning).isFalse()
        }
        assertThat(prices("preset/gemini-3.8-flash")).containsExactly(1.5, 7.5, 0.15, 1.5).inOrder()
        assertThat(prices("preset/gemini-4-hydrogen")).containsExactly(1.5, 7.5, 0.075, 1.875).inOrder()
        assertThat(prices("preset/gemini-3.5-flash-lite")).containsExactly(0.3, 2.5, 0.03, 0.3).inOrder()
        assertThat(prices("preset/gemini-4-carbon")).containsExactly(4.0, 20.0, 0.2, 5.0).inOrder()
        assertThat(limits("native/gemini-helium")).isEqualTo(1_048_576 to 65_536)
        assertThat(prices("native/gemini-helium")).containsExactly(1.5, 7.5, 0.075, 1.875).inOrder()
        assertThat(models.getValue("native/gemini-helium").displayName).isEqualTo("My gemini-helium")

        // Typed by the user, or not on the list: only what was empty, and none stays where it is offered.
        assertThat(limits("native/gemini-4-neon")).isEqualTo(200_000 to 8_000)
        assertThat(prices("native/gemini-4-neon")).containsExactly(1.0, null, null, null).inOrder()
        assertThat(models.getValue("native/gemini-4-neon").capabilities.canDisableReasoning).isTrue()
        for (id in listOf("native/gemini-2.5-flash", "relay/gemini-helium", "fake/gemini-helium")) {
            assertThat(limits(id)).isEqualTo(null to null)
            assertThat(prices(id).orEmpty().filterNotNull()).isEmpty()
            assertThat(models.getValue(id).capabilities.canDisableReasoning).isTrue()
        }
    }

    @Test
    fun `7 to 8 fills in the same data as the catalog`() = runTest {
        val google = "https://generativelanguage.googleapis.com/v1beta"
        val known =
            CatalogParser.models(File("src/main/assets/${CatalogParser.MODELS_ASSET}").readText())
                .models.filter { it.presetId == "gemini" }
        create(version = 7) {
            addProvider("native", null, google)
            known.forEach { addGemini("native", it.modelId) }
        }
        val db = open(*ALL_MIGRATIONS)
        val models = ModelRepositoryImpl(db.modelDao(), Clock { 2 }).observeModels().first().associateBy { it.modelId }
        db.close()
        assertThat(known).hasSize(6)
        for (m in known) {
            val saved = models.getValue(m.modelId)
            assertThat(listOf(saved.contextWindow, saved.maxOutputTokens, saved.pricing))
                .isEqualTo(listOf(m.contextWindow, m.maxOutputTokens, m.pricing))
            assertThat(saved.capabilities.canDisableReasoning).isEqualTo(m.capabilities.canDisableReasoning)
        }
    }

    private fun SQLiteDatabase.addPriced(providerId: String, modelId: String, priceIn: Double?, priceOut: Double?) {
        addTextModel(providerId, modelId)
        val row = ContentValues()
        if (priceIn == null) row.putNull("price_in") else row.put("price_in", priceIn)
        if (priceOut == null) row.putNull("price_out") else row.put("price_out", priceOut)
        update("models", row, "id = ?", arrayOf("$providerId/$modelId"))
    }

    @Test
    fun `8 to 9 adds long-prompt prices at the vendor's address and leaves typed prices alone`() = runTest {
        create(version = 8) {
            addThread()
            addProvider("claude", "anthropic", "https://api.anthropic.com")
            addProvider("claude2", null, "https://api.anthropic.com/v1")
            addProvider("openai", null, "https://api.openai.com/v1")
            addProvider("relay", "openai", "https://relay.example.com/v1")
            addProvider("fake", "anthropic", "https://api.anthropic.com.evil.example")
            addPriced("claude", "claude-haiku-5-5", 0.1, 0.5)
            addPriced("claude", "claude-sonnet-5-5", 2.0, 10.0)
            addPriced("claude2", "claude-haiku-5-5", 0.1, 0.4)
            addPriced("openai", "gpt-6.2-sol", 2.0, 10.0)
            addPriced("openai", "gpt-6-luna", null, null)
            addPriced("relay", "gpt-6.2-sol", 2.0, 10.0)
            addPriced("fake", "claude-haiku-5-5", 0.1, 0.5)
        }
        val db = open(*ALL_MIGRATIONS)
        assertThreadKept(db)
        val models = ModelRepositoryImpl(db.modelDao(), Clock { 2 }).observeModels().first().associateBy { it.id }
        db.close()
        assertThat(models.mapValues { it.value.pricing?.longPrompt }.filterValues { it != null }).containsExactly(
            "claude/claude-haiku-5-5",
            LongPromptPrice(100_000, 5.0, 5.0),
            "openai/gpt-6.2-sol",
            LongPromptPrice(272_000, 2.0, 1.5)
        )
        assertThat(models.getValue("claude2/claude-haiku-5-5").pricing).isEqualTo(ModelPricing(0.1, 0.4))
        assertThat(models.values.mapNotNull { it.pricingUpdatedAt }).isEmpty()
    }

    @Test
    fun `8 to 9 fills in the same long-prompt prices as the catalog`() = runTest {
        val known =
            CatalogParser.models(File("src/main/assets/${CatalogParser.MODELS_ASSET}").readText())
                .models.filter { it.presetId in setOf("anthropic", "openai") }
        create(version = 8) {
            addProvider("anthropic", "anthropic", "https://api.anthropic.com")
            addProvider("openai", "openai", "https://api.openai.com/v1")
            known.forEach { addPriced(it.presetId, it.modelId, it.pricing?.inputPerMTok, it.pricing?.outputPerMTok) }
        }
        val db = open(*ALL_MIGRATIONS)
        val models = ModelRepositoryImpl(db.modelDao(), Clock { 2 }).observeModels().first().associateBy { it.modelId }
        db.close()
        assertThat(known.mapNotNull { it.pricing?.longPrompt }).hasSize(9)
        for (m in known) {
            assertWithMessage(m.modelId).that(models.getValue(m.modelId).pricing?.longPrompt)
                .isEqualTo(m.pricing?.longPrompt)
        }
    }

    @Test
    fun `9 to 10 adds modes, which outlive their persona and model, and keeps every thread`() = runTest {
        create(version = 9) {
            addThread()
            addProvider("p", null, "https://llm.example/v1")
            addTextModel("p", "big")
        }
        val db = open(*ALL_MIGRATIONS.drop(8).toTypedArray())
        assertThreadKept(db)
        val modes = ModeRepositoryImpl(db.modeDao())
        assertThat(modes.observeModes().first()).isEmpty()
        val mode =
            ChatMode("x", "Fox", "mine", "p/big", ReasoningEffort.HIGH, sortOrder = 0, createdAt = 1, updatedAt = 1)
        modes.saveModes(listOf(mode))
        assertThat(modes.getMode("x")).isEqualTo(mode)

        db.personaDao().delete("mine")
        db.modelDao().delete("p/big")
        assertThat(modes.getMode("x")).isEqualTo(mode.copy(personaId = null, modelRef = null))
        db.close()
    }

    @Test
    fun `10 to 11 adds tasks and repeats, and keeps every thread and reminder`() = runTest {
        create(version = 10) {
            addThread()
            addProvider("p", null, "https://llm.example/v1")
            addTextModel("p", "big")
            add(
                "reminders",
                "id" to "r1",
                "text" to "Call Mom",
                "due_at" to 5_000,
                "zone_id" to "Asia/Shanghai",
                "status" to "PENDING",
                "source_conversation_id" to "c1",
                "created_at" to 1,
                "updated_at" to 2
            )
        }
        val db = open(*ALL_MIGRATIONS.drop(9).toTypedArray())
        assertThreadKept(db)
        assertThat(db.conversationDao().get("c1")!!.toDomain().taskId).isNull()
        val reminders = ReminderRepositoryImpl(db.reminderDao())
        val old =
            Reminder(
                "r1",
                "Call Mom",
                5_000,
                "Asia/Shanghai",
                sourceConversationId = "c1",
                createdAt = 1,
                updatedAt = 2
            )
        assertThat(reminders.get("r1")).isEqualTo(old)
        reminders.save(old.copy(repeat = "yearly 02-29 08:00"))
        assertThat(reminders.get("r1")!!.repeat).isEqualTo("yearly 02-29 08:00")

        val tasks = TaskRepositoryImpl(db.taskDao())
        assertThat(tasks.observeTasks().first()).isEmpty()
        val task = testTask().copy(personaId = "mine", modelRef = "p/big")
        tasks.saveTask(task)
        assertThat(tasks.getTask(task.id)).isEqualTo(task)
        db.personaDao().delete("mine")
        db.modelDao().delete("p/big")
        assertThat(tasks.getTask(task.id)).isEqualTo(task.copy(personaId = null, modelRef = null))
        db.close()
    }

    @Test
    fun `11 to 12 marks what tasks sent and nothing else`() = runTest {
        create(version = 11) {
            addThread()
            fun message(id: String, chat: String, seq: Int, role: String) = add(
                "messages",
                "id" to id,
                "conversation_id" to chat,
                "seq" to seq,
                "role" to role,
                "status" to "COMPLETE",
                "created_at" to seq,
                "memory_ids_used" to ""
            )
            val rest = columns("conversations").drop(1).joinToString()
            execSQL("INSERT INTO conversations SELECT 'run', $rest FROM conversations")
            execSQL("UPDATE conversations SET task_id = 'news' WHERE id = 'run'")
            message("prompt", "run", 0, "USER")
            message("found", "run", 1, "ASSISTANT")
            message("thanks", "run", 2, "USER")
            val rows = listOf(Triple("news", "run", 5), Triple("done", "run", null), Triple("new", null, null))
            for ((id, chat, retryAt) in rows) {
                add(
                    "scheduled_tasks",
                    "id" to id,
                    "name" to id,
                    "prompt" to "Find good news.",
                    "schedule" to "weekly 1 07:30",
                    "with_week" to 0,
                    "enabled" to 1,
                    "created_at" to 1,
                    "updated_at" to 1,
                    "since" to 1,
                    "attempt" to if (retryAt == null) 0 else 2,
                    "retry_at" to retryAt,
                    "failures" to 0,
                    "last_chat_id" to chat
                )
            }
        }
        val db = open(MIGRATION_11_12, MIGRATION_12_13)
        assertThreadKept(db)
        val marks = listOf("m1", "prompt", "found", "thanks").map { db.messageDao().get(it)!!.toDomain().taskId }
        assertThat(marks).containsExactly(null, "news", null, null).inOrder()
        val tasks = TaskRepositoryImpl(db.taskDao())
        val news = tasks.getTask("news")!!
        assertThat(listOf(news.inJournal, news.run.lastChatId, news.run.lastMessageId))
            .containsExactly(false, "run", "prompt").inOrder()
        assertThat(tasks.getTask("new")!!.run.lastMessageId).isNull()
        // It is over, and its chat is its own.
        assertThat(tasks.getTask("done")!!.run.lastMessageId).isNull()

        for (day in listOf("2026-12-28", "2026-12-29")) db.briefDao().save(BriefEntity(day, "Calm.", "[]", "m", 1))
        assertThat(db.briefDao().observe().first()!!.day).isEqualTo("2026-12-29")
        db.close()
    }

    @Test
    fun `12 to 13 marks edited memories, clears links left behind and keeps the rest`() = runTest {
        create(version = 12) {
            addThread()
            fun memory(id: String, status: String, next: String? = null) = add(
                "memories",
                "id" to id,
                "content" to "Memory $id",
                "type" to "FACT",
                "importance" to 3,
                "status" to status,
                "pinned" to 0,
                "sensitive" to 0,
                "source" to "EXTRACTED",
                "superseded_by_id" to next,
                "created_at" to 1,
                "updated_at" to 1,
                "use_count" to 0
            )
            fun changed(id: String, chat: String?) = add(
                "memory_events",
                "id" to "e-$id",
                "memory_id" to id,
                "action" to "UPDATED",
                "conversation_id" to chat,
                "at" to 1
            )
            memory("newer", "ACTIVE")
            memory("proposal", "PENDING")
            memory("again", "ACTIVE", "newer")
            memory("waiting", "ACTIVE", "proposal")
            memory("archived", "ARCHIVED", "newer")
            changed("newer", null)
            changed("again", "c1")
        }
        val db = open(MIGRATION_12_13)
        assertThreadKept(db)
        val dao = db.memoryDao()
        val links = listOf("again", "waiting", "archived").map { dao.get(it)!!.supersededById }
        assertThat(links).containsExactly(null, "proposal", "newer").inOrder()
        val sources = listOf("newer", "again", "archived").map { dao.get(it)!!.source }
        assertThat(sources)
            .containsExactly(MemorySource.USER, MemorySource.EXTRACTED, MemorySource.EXTRACTED).inOrder()
        assertThat(dao.events("newer").single().runId).isNull()

        dao.saveEmbeddings(listOf("newer", "gone").map { MemoryEmbeddingEntity(it, "s", 1, byteArrayOf(1, 2)) })
        assertThat(dao.embeddings("s").map { it.memoryId }).containsExactly("newer")
        db.lifeMapDao().replace(listOf(LifePageEntity("WORK", "[]", null, 1)))
        db.lifeMapDao().replace(listOf(LifePageEntity("PLANS", "[]", "m", 2)))
        assertThat(db.lifeMapDao().observe().first().map { it.topic }).containsExactly("PLANS")
        db.close()
    }

    private fun SQLiteDatabase.columns(table: String) = rawQuery("PRAGMA table_info($table)", null).use { c ->
        generateSequence { if (c.moveToNext()) c.getString(c.getColumnIndexOrThrow("name")) else null }.toList()
    }
}
