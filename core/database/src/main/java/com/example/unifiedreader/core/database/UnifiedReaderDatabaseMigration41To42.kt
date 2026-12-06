package com.example.unifiedreader.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Notes: each highlight gains a `kind` (a highlight with a note of his own becomes an idea, the rest plain
 * highlights, as on Katana Desk), his `tags` and its Review place (`reviewAtEpochMillis`, `reviewOut`). Additive
 * only: every row keeps what it had.
 */
internal val MIGRATION_41_42 = object : Migration(41, 42) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL("ALTER TABLE `reader_highlights` ADD COLUMN `kind` TEXT NOT NULL DEFAULT 'hl'")
        database.execSQL("ALTER TABLE `reader_highlights` ADD COLUMN `tags` TEXT NOT NULL DEFAULT ''")
        database.execSQL("ALTER TABLE `reader_highlights` ADD COLUMN `reviewAtEpochMillis` INTEGER DEFAULT NULL")
        database.execSQL("ALTER TABLE `reader_highlights` ADD COLUMN `reviewOut` INTEGER NOT NULL DEFAULT 0")
        database.execSQL("UPDATE `reader_highlights` SET `kind` = 'idea' WHERE TRIM(COALESCE(`note`, '')) <> ''")
    }
}
