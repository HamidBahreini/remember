package io.github.hamidbahreini.remember.data.backup

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import io.github.hamidbahreini.remember.data.dao.HoldsMyStudySql
import io.github.hamidbahreini.remember.data.db.PreMigrationBackup
import java.io.File

/** What a database file holds, read without changing it. */
data class DatabaseInspection(
    /** The schema version (SQLite's user_version). */
    val version: Int,
    /** SQLite's own check of the file found nothing wrong. */
    val intact: Boolean,
    /** The row counts; media files are counted elsewhere, so [BackupCounts.mediaFiles] is 0. */
    val counts: BackupCounts,
    /** Whether it holds study of mine ([HoldsMyStudySql]); null if its schema can't tell. */
    val holdsMyStudy: Boolean? = null,
)

object BackupDatabase {
    /** The tables a backup counts, with the field of [BackupCounts] each one fills. */
    private val Tables = listOf("deck", "deck_config", "note_type", "note", "note_version", "card", "review_log", "media")

    /**
     * Opens [file] read-only and reads its version, its integrity and its row counts. Null if it can't be opened as
     * a database at all.
     */
    fun inspect(file: File): DatabaseInspection? = try {
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS, PreMigrationBackup.KeepTheFile).use { db ->
            val intact = db.rawQuery("PRAGMA integrity_check", null).use { it.moveToFirst() && it.getString(0) == "ok" && !it.moveToNext() }
            val mine = try {
                db.rawQuery(HoldsMyStudySql, null).use { it.moveToFirst() && it.getInt(0) != 0 }
            } catch (e: SQLiteException) {
                null // an older schema without these columns
            }
            DatabaseInspection(db.version, intact, counts { sql -> db.rawQuery(sql, null).use { if (it.moveToFirst()) it.getInt(0) else 0 } }, mine)
        }
    } catch (e: SQLiteException) {
        null
    }

    /**
     * The row counts, read with [query], which runs one SQL statement that returns a single number. A table that
     * does not exist (in an older schema) counts 0.
     */
    fun counts(query: (String) -> Int): BackupCounts {
        val existing = Tables.filter { table -> query("SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = '$table'") > 0 }
        fun count(table: String) = if (table in existing) query("SELECT COUNT(*) FROM $table") else 0
        return BackupCounts(
            decks = count("deck"),
            presets = count("deck_config"),
            noteTypes = count("note_type"),
            notes = count("note"),
            noteVersions = count("note_version"),
            cards = count("card"),
            reviewLogs = count("review_log"),
            mediaRows = count("media"),
        )
    }
}
