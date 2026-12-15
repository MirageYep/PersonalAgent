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
