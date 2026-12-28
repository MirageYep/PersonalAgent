package io.github.mirageyep.personalagent.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Same tables, one corrected value: version 0.1.0 saved DeepSeek Flash as a text-only model, so images could not be
 * attached (DEC-012). Saved models are never changed by a fetch, so the rows that exist are corrected here, once.
 */
val MIGRATION_1_2 =
    object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                UPDATE models SET cap_vision = 1
                WHERE model_id = 'deepseek-flash' AND provider_id IN (
                    SELECT id FROM providers
                    WHERE preset_id = 'deepseek' OR base_url LIKE 'https://api.deepseek.com%'
                )
                """.trimIndent()
            )
        }
    }

/** Coding tools (Phase 10a): a tools switch on threads and personas, and what became of each tool call. */
val MIGRATION_2_3 =
    object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE conversations ADD COLUMN tools_enabled INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE conversations ADD COLUMN workspace_dir TEXT")
            db.execSQL("ALTER TABLE conversations ADD COLUMN tool_grants TEXT")
            db.execSQL("ALTER TABLE personas ADD COLUMN tools_enabled INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE message_parts ADD COLUMN tool_status TEXT")
        }
    }

/** Text files attached to a message (DEC-016): the file's name on a part of type FILE. */
val MIGRATION_3_4 =
    object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE message_parts ADD COLUMN file_name TEXT")
        }
    }

/**
 * Everyday tools (Phase 10b, PLAN §9.3.13): notes, reminders, web search counts and citations. The statements are
 * Room's own `createSql` from `schemas/…/5.json`, so the schema check passes.
 */
val MIGRATION_4_5 =
    object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            NOTES_AND_REMINDERS_SQL.forEach(db::execSQL)
            db.execSQL("ALTER TABLE `messages` ADD COLUMN `web_search_requests` INTEGER")
            db.execSQL("ALTER TABLE `usage_events` ADD COLUMN `web_search_requests` INTEGER")
            db.execSQL("ALTER TABLE `message_parts` ADD COLUMN `citations_json` TEXT")
        }
    }

private val NOTES_AND_REMINDERS_SQL =
    listOf(
        "CREATE TABLE IF NOT EXISTS `notes` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `body` TEXT NOT NULL, " +
            "`source_conversation_id` TEXT, `source_message_id` TEXT, `created_at` INTEGER NOT NULL, " +
            "`updated_at` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`source_conversation_id`) REFERENCES " +
            "`conversations`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL , FOREIGN KEY(`source_message_id`) " +
            "REFERENCES `messages`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
        "CREATE INDEX IF NOT EXISTS `index_notes_updated_at` ON `notes` (`updated_at`)",
        "CREATE INDEX IF NOT EXISTS `index_notes_source_conversation_id` ON `notes` (`source_conversation_id`)",
        "CREATE INDEX IF NOT EXISTS `index_notes_source_message_id` ON `notes` (`source_message_id`)",
        "CREATE TABLE IF NOT EXISTS `reminders` (`id` TEXT NOT NULL, `text` TEXT NOT NULL, " +
            "`due_at` INTEGER NOT NULL, `zone_id` TEXT NOT NULL, `status` TEXT NOT NULL, " +
            "`source_conversation_id` TEXT, `source_message_id` TEXT, `created_at` INTEGER NOT NULL, " +
            "`updated_at` INTEGER NOT NULL, `fired_at` INTEGER, PRIMARY KEY(`id`), " +
            "FOREIGN KEY(`source_conversation_id`) REFERENCES `conversations`(`id`) ON UPDATE NO ACTION " +
            "ON DELETE SET NULL , FOREIGN KEY(`source_message_id`) REFERENCES `messages`(`id`) ON UPDATE NO ACTION " +
            "ON DELETE SET NULL )",
        "CREATE INDEX IF NOT EXISTS `index_reminders_status_due_at` ON `reminders` (`status`, `due_at`)",
        "CREATE INDEX IF NOT EXISTS `index_reminders_source_conversation_id` ON `reminders` (`source_conversation_id`)",
        "CREATE INDEX IF NOT EXISTS `index_reminders_source_message_id` ON `reminders` (`source_message_id`)"
    )

/** Prompt caching (Phase 9a, PLAN §9.4.12): the part of cache writes kept for an hour. */
val MIGRATION_5_6 =
    object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `messages` ADD COLUMN `cache_write_1h_tokens` INTEGER")
            db.execSQL("ALTER TABLE `usage_events` ADD COLUMN `cache_write_1h_tokens` INTEGER")
        }
    }

/**
 * OpenAI Responses (Phase 9b, PLAN §9.4.20), data only: providers made from the OpenAI preset that still point at
 * api.openai.com move to OpenAI Responses, and their three preset GPT-6 models get the corrected values the user
 * cannot have chosen (cache prices where the preset input price is unchanged, limits where none is saved, and no
 * effort `none` for Sol and Astra unless the user offers it). Relays, custom and imported providers keep their format.
 */
val MIGRATION_6_7 =
    object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            val openAi =
                "SELECT id FROM providers WHERE preset_id = 'openai' AND base_url LIKE 'https://api.openai.com/%'"
            db.execSQL(
                "UPDATE providers SET api_format = 'OPENAI_RESPONSES' WHERE api_format = 'OPENAI_CHAT' AND id IN ($openAi)"
            )
            db.execSQL(
                """
                UPDATE models SET cap_disable_reasoning = 0
                WHERE model_id IN ('gpt-6.2-sol', 'gpt-6.3-astra') AND provider_id IN ($openAi)
                  AND ',' || lower(reasoning_efforts) || ',' NOT LIKE '%,none,%'
                """.trimIndent()
            )
            for ((model, prices) in CACHE_PRICES) {
                val (input, read, write) = prices
                db.execSQL(
                    """
                    UPDATE models SET price_cache_read = ?, price_cache_write = ?
                    WHERE model_id = ? AND provider_id IN ($openAi) AND price_in = ?
                      AND price_cache_read IS NULL AND price_cache_write IS NULL
                    """.trimIndent(),
                    arrayOf<Any>(read, write, model, input)
                )
            }
            val names = CACHE_PRICES.keys.joinToString { "'$it'" }
            db.execSQL(
                "UPDATE models SET context_window = 1050000 " +
                    "WHERE context_window IS NULL AND model_id IN ($names) AND provider_id IN ($openAi)"
            )
            db.execSQL(
                "UPDATE models SET max_output_tokens = 128000 " +
                    "WHERE max_output_tokens IS NULL AND model_id IN ($names) AND provider_id IN ($openAi)"
            )
        }

        /** Preset input price, then cache read and 30-minute write prices (USD per million tokens). */
        private val CACHE_PRICES =
            mapOf(
                "gpt-6.2-sol" to Triple(2.0, 0.1, 2.5),
                "gpt-6.3-astra" to Triple(8.0, 0.4, 10.0),
                "gpt-6-luna" to Triple(0.1, 0.01, 0.125)
            )
    }

/**
 * Gemini (Phase 9c, PLAN §9.4.21), data only: the six known models of every provider on Google's address, in either
 * format, get their limits and prices where none are saved, and lose effort `none`, which Gemini 3 and 4 do not have,
 * unless the user offers it. Providers keep their format: the editor offers the switch.
 */
val MIGRATION_7_8 =
    object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            val google = "SELECT id FROM providers WHERE base_url LIKE 'https://generativelanguage.googleapis.com/%'"
            val known = "model_id IN (${PRICES.keys.joinToString { "'$it'" }}) AND provider_id IN ($google)"
            db.execSQL("UPDATE models SET context_window = 1048576 WHERE context_window IS NULL AND $known")
            db.execSQL("UPDATE models SET max_output_tokens = 65536 WHERE max_output_tokens IS NULL AND $known")
            db.execSQL(
                "UPDATE models SET cap_disable_reasoning = 0 " +
                    "WHERE $known AND ',' || lower(reasoning_efforts) || ',' NOT LIKE '%,none,%'"
            )
            for ((model, prices) in PRICES) {
                db.execSQL(
                    """
                    UPDATE models SET price_in = ?, price_out = ?, price_cache_read = ?, price_cache_write = ?
                    WHERE model_id = ? AND provider_id IN ($google) AND price_in IS NULL AND price_out IS NULL
                      AND price_cache_read IS NULL AND price_cache_write IS NULL
                    """.trimIndent(),
                    arrayOf<Any>(*prices.toTypedArray(), model)
                )
            }
        }

        /** Input, output, cache read and cache write (USD per million tokens). */
        private val PRICES =
            mapOf(
                "gemini-helium" to listOf(1.5, 7.5, 0.075, 1.875),
                "gemini-4-neon" to listOf(3.0, 15.0, 0.15, 3.75),
                "gemini-4-carbon" to listOf(4.0, 20.0, 0.2, 5.0),
                "gemini-3.5-flash-lite" to listOf(0.3, 2.5, 0.03, 0.3),
                "gemini-4-hydrogen" to listOf(1.5, 7.5, 0.075, 1.875),
                "gemini-3.8-flash" to listOf(1.5, 7.5, 0.15, 1.5)
            )
    }

/**
 * Prices (Phase 9d, PLAN §9.4.22): long prompts, and when a price came from models.dev. The nine models of the catalog
 * that cost more above a limit get that price at their vendor's own address, unless their prices were changed.
 */
val MIGRATION_8_9 =
    object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `models` ADD COLUMN `price_long_above` INTEGER")
            db.execSQL("ALTER TABLE `models` ADD COLUMN `price_long_in` REAL")
            db.execSQL("ALTER TABLE `models` ADD COLUMN `price_long_out` REAL")
            db.execSQL("ALTER TABLE `models` ADD COLUMN `price_updated_at` INTEGER")
            fill(db, "https://api.anthropic.com", listOf<Any>(100_000, 5.0, 5.0), CLAUDE)
            fill(db, "https://api.openai.com", listOf<Any>(272_000, 2.0, 1.5), GPT)
        }

        private fun fill(
            db: SupportSQLiteDatabase,
            address: String,
            longPrompt: List<Any>,
            models: Map<String, Pair<Double, Double>>
        ) {
            for ((model, prices) in models) {
                db.execSQL(
                    """
                    UPDATE models SET price_long_above = ?, price_long_in = ?, price_long_out = ?
                    WHERE model_id = ? AND price_in = ? AND price_out = ?
                      AND provider_id IN (SELECT id FROM providers WHERE base_url = ? OR base_url LIKE ?)
                    """.trimIndent(),
                    arrayOf(*longPrompt.toTypedArray(), model, prices.first, prices.second, address, "$address/%")
                )
            }
        }

        /** Input and output price (USD per million tokens). */
        private val CLAUDE = mapOf("claude-haiku-5-5" to (0.1 to 0.5))
        private val GPT =
            mapOf(
                "gpt-6-luna" to (0.1 to 0.5),
                "gpt-6.1-terra" to (1.0 to 5.0),
                "gpt-6-sol" to (2.0 to 10.0),
                "gpt-6.1-sol" to (2.0 to 10.0),
                "gpt-6.2-sol" to (2.0 to 10.0),
                "gpt-6-astra" to (10.0 to 50.0),
                "gpt-6.2-astra" to (8.0 to 40.0),
                "gpt-6.3-astra" to (8.0 to 40.0)
            )
    }

/** Modes (Phase 9e, PLAN §9.4.23): one new table. The statements are Room's own from `schemas/…/10.json`. */
val MIGRATION_9_10 =
    object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `modes` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `persona_id` TEXT, " +
                    "`model_ref` TEXT, `effort` TEXT, `sort_order` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, " +
                    "`updated_at` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`persona_id`) REFERENCES " +
                    "`personas`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL , FOREIGN KEY(`model_ref`) REFERENCES " +
                    "`models`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_modes_persona_id` ON `modes` (`persona_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_modes_model_ref` ON `modes` (`model_ref`)")
        }
    }

/**
 * Scheduled tasks and repeating reminders (Phase 11a, PLAN §9.5.2): one new table, whose statements are Room's own from
 * `schemas/…/11.json`, and two columns.
 */
val MIGRATION_10_11 =
    object : Migration(10, 11) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `scheduled_tasks` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                    "`prompt` TEXT NOT NULL, `schedule` TEXT NOT NULL, `persona_id` TEXT, `model_ref` TEXT, " +
                    "`effort` TEXT, `with_week` INTEGER NOT NULL, `enabled` INTEGER NOT NULL, " +
                    "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `since` INTEGER NOT NULL, " +
                    "`attempt` INTEGER NOT NULL, `retry_at` INTEGER, `last_day` TEXT, `failures` INTEGER NOT NULL, " +
                    "`last_at` INTEGER, `last_result` TEXT, `last_chat_id` TEXT, `last_cost_usd` REAL, " +
                    "PRIMARY KEY(`id`), FOREIGN KEY(`persona_id`) REFERENCES `personas`(`id`) ON UPDATE NO ACTION " +
                    "ON DELETE SET NULL , FOREIGN KEY(`model_ref`) REFERENCES `models`(`id`) ON UPDATE NO ACTION " +
                    "ON DELETE SET NULL )"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_scheduled_tasks_persona_id` ON `scheduled_tasks` (`persona_id`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_scheduled_tasks_model_ref` ON `scheduled_tasks` (`model_ref`)"
            )
            db.execSQL("ALTER TABLE reminders ADD COLUMN repeat TEXT")
            db.execSQL("ALTER TABLE conversations ADD COLUMN task_id TEXT")
        }
    }

/** Marks what tasks sent, and adds what the journal and "My day" need (PLAN §9.5.3). */
val MIGRATION_11_12 =
    object : Migration(11, 12) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE messages ADD COLUMN task_id TEXT")
            // Until now only the first message of a task's chat came from the task.
            db.execSQL(
                "UPDATE messages SET task_id = " +
                    "(SELECT c.task_id FROM conversations c WHERE c.id = messages.conversation_id) " +
                    "WHERE seq = 0 AND role = 'USER'"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_messages_created_at` ON `messages` (`created_at`)")
            db.execSQL("ALTER TABLE scheduled_tasks ADD COLUMN in_journal INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE scheduled_tasks ADD COLUMN last_message_id TEXT")
            db.execSQL(
                "UPDATE scheduled_tasks SET last_message_id = (SELECT m.id FROM messages m " +
                    "WHERE m.conversation_id = scheduled_tasks.last_chat_id AND m.seq = 0) " +
                    // Only another attempt has to know it: the chats that tasks have now are their own.
                    "WHERE retry_at IS NOT NULL"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `briefs` (`day` TEXT NOT NULL, `text` TEXT NOT NULL, " +
                    "`made_from` TEXT NOT NULL, `model` TEXT, `created_at` INTEGER NOT NULL, PRIMARY KEY(`day`))"
            )
        }
    }

/** Runs of tidying up, vectors and the Life map (PLAN §9.5.4). */
val MIGRATION_12_13 =
    object : Migration(12, 13) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE memory_events ADD COLUMN run_id TEXT")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_memory_events_run_id` ON `memory_events` (`run_id`)")
            // Only an edit by the user left an UPDATED event without a chat.
            db.execSQL(
                "UPDATE memories SET source = 'USER' WHERE id IN " +
                    "(SELECT memory_id FROM memory_events WHERE action = 'UPDATED' AND conversation_id IS NULL)"
            )
            // "Use again" left links behind. An ACTIVE memory links only to a proposal that waits.
            db.execSQL(
                "UPDATE memories SET superseded_by_id = NULL WHERE status = 'ACTIVE' " +
                    "AND superseded_by_id NOT IN (SELECT id FROM memories WHERE status = 'PENDING')"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `memory_embeddings` (`memory_id` TEXT NOT NULL, `space` TEXT NOT NULL, " +
                    "`content_hash` INTEGER NOT NULL, `vector` BLOB NOT NULL, PRIMARY KEY(`memory_id`), " +
                    "FOREIGN KEY(`memory_id`) REFERENCES `memories`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `life_pages` (`topic` TEXT NOT NULL, `sentences` TEXT NOT NULL, " +
                    "`model` TEXT, `created_at` INTEGER NOT NULL, PRIMARY KEY(`topic`))"
            )
        }
    }

/** Every migration, oldest first. */
val ALL_MIGRATIONS =
    arrayOf(
        MIGRATION_1_2,
        MIGRATION_2_3,
        MIGRATION_3_4,
        MIGRATION_4_5,
        MIGRATION_5_6,
        MIGRATION_6_7,
        MIGRATION_7_8,
        MIGRATION_8_9,
        MIGRATION_9_10,
        MIGRATION_10_11,
        MIGRATION_11_12,
        MIGRATION_12_13
    )
