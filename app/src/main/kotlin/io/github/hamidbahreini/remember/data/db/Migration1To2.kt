package io.github.hamidbahreini.remember.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Version 1 → 2 (2026-12-01): the French Word type keeps one picture field.
 *
 * The tables don't change; the content of French Word notes does. Each note loses its "MyPhoto" entry:
 * - a note with a MyPhoto gets it as its "Picture" (my own photo was the one the cards showed). If the note
 *   also had a Picture, that one stays in the note's history, so its file is never "unused" and "Use this
 *   version" in the editor can bring it back. The note gets a new history entry for the change;
 * - a note without a MyPhoto only loses the empty entry.
 *
 * Cards, schedules, review history and all other notes are not touched. The note type itself is updated to
 * its version 2 when the app next asks for the note types (`NoteRepository.ensureBuiltInNoteTypes`).
 * Before this runs on a device, `DatabaseGate` makes a safety copy of the version 1 file (CLAUDE.md rule 1).
 */
object Migration1To2 : Migration(1, 2) {
    /** The time for the new history entries, in milliseconds. Tests set it. */
    internal var now: () -> Long = System::currentTimeMillis

    private const val FrenchWord = "french-word"
    private const val MyPhoto = "MyPhoto"
    private const val Picture = "Picture"

    override fun migrate(db: SupportSQLiteDatabase) {
        val changes = ArrayList<Triple<Long, String, Boolean>>() // note id, new fields, picture moved
        db.query(
            "SELECT note.id, note.fieldsJson FROM note JOIN note_type ON note_type.id = note.noteTypeId WHERE note_type.builtInKey = ?",
            arrayOf(FrenchWord),
        ).use { notes ->
            while (notes.moveToNext()) {
                val fields = Converters.json.decodeFromString<Map<String, String>>(notes.getString(1))
                if (MyPhoto !in fields) continue
                val mine = fields.getValue(MyPhoto).trim()
                val next = LinkedHashMap(fields)
                next.remove(MyPhoto)
                if (mine.isNotEmpty()) next[Picture] = mine
                changes += Triple(notes.getLong(0), Converters.json.encodeToString<Map<String, String>>(next), mine.isNotEmpty())
            }
        }
        val at = now()
        for ((noteId, fieldsJson, pictureMoved) in changes) {
            if (pictureMoved) {
                db.execSQL("UPDATE note SET fieldsJson = ?, updatedAt = ? WHERE id = ?", arrayOf<Any>(fieldsJson, at, noteId))
                // 'import' = "by the app or an import" in the history.
                db.execSQL("INSERT INTO note_version (noteId, fieldsJson, changedBy, at) VALUES (?, ?, 'import', ?)", arrayOf<Any>(noteId, fieldsJson, at))
            } else {
                db.execSQL("UPDATE note SET fieldsJson = ? WHERE id = ?", arrayOf<Any>(fieldsJson, noteId))
            }
        }
    }
}
