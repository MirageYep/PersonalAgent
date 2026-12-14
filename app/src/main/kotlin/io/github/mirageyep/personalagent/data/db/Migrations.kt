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
