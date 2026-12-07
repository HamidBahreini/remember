package io.github.hamidbahreini.remember.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Version 3 → 4 (2026-12-07, Phase 3): the AI tables (SPEC §4, §6): usage records, Ask AI's threads and messages,
 * and my own versions of the prompt templates; a note version can name the AI model its text came from.
 *
 * Only new tables and one new column, empty for every existing row. No row changes: cards, schedules, notes and the
 * review history stay exactly as they are. Before this runs on a device, `DatabaseGate` makes a safety copy of the
 * version 3 file (CLAUDE.md rule 1). The SQL is Room's own, from `app/schemas/…/4.json`.
 */
object Migration3To4 : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE note_version ADD COLUMN aiModel TEXT")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `usage_record` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `provider` TEXT NOT NULL, " +
                "`model` TEXT NOT NULL, `feature` TEXT NOT NULL, `tokensIn` INTEGER NOT NULL, `tokensOut` INTEGER NOT NULL, " +
                "`tokensThinking` INTEGER NOT NULL, `tokensCached` INTEGER NOT NULL, `images` INTEGER NOT NULL, `audioSeconds` INTEGER NOT NULL, " +
                "`estCostMicroUsd` INTEGER NOT NULL, `paidTier` INTEGER NOT NULL, `outcome` TEXT NOT NULL, `at` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_usage_record_at` ON `usage_record` (`at`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `chat_thread` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, " +
                "`context` TEXT NOT NULL, `noteId` INTEGER, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `summary` TEXT, " +
                "`summaryThroughId` INTEGER, FOREIGN KEY(`noteId`) REFERENCES `note`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_chat_thread_noteId` ON `chat_thread` (`noteId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_chat_thread_updatedAt` ON `chat_thread` (`updatedAt`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `chat_message` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `threadId` INTEGER NOT NULL, " +
                "`role` TEXT NOT NULL, `text` TEXT NOT NULL, `feature` TEXT NOT NULL, `provider` TEXT, `model` TEXT, `providerData` TEXT, " +
                "`outcome` TEXT NOT NULL DEFAULT 'complete', `usageId` INTEGER, `createdAt` INTEGER NOT NULL, " +
                "FOREIGN KEY(`threadId`) REFERENCES `chat_thread`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`usageId`) REFERENCES `usage_record`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_chat_message_threadId` ON `chat_message` (`threadId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_chat_message_usageId` ON `chat_message` (`usageId`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `prompt_override` (`name` TEXT NOT NULL, `baseVersion` INTEGER NOT NULL, `content` TEXT NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL, PRIMARY KEY(`name`))",
        )
    }
}
