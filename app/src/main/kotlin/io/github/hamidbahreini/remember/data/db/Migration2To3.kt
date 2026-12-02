package io.github.hamidbahreini.remember.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Version 2 → 3 (2026-12-01): presets get the option "Mix new cards from sub-decks" (SPEC §5.2), on in every preset.
 *
 * Only a column is added. No row changes: cards, schedules, notes and the review history stay exactly as they are.
 * Before this runs on a device, `DatabaseGate` makes a safety copy of the version 2 file (CLAUDE.md rule 1).
 */
object Migration2To3 : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE deck_config ADD COLUMN mixSubDecks INTEGER NOT NULL DEFAULT 1")
    }
}
