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

/** Every migration, oldest first. */
val ALL_MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
