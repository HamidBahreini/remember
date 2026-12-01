package io.github.hamidbahreini.remember.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hamidbahreini.remember.data.db.Converters
import io.github.hamidbahreini.remember.data.db.Migration1To2
import io.github.hamidbahreini.remember.data.db.Migrations
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.ChangedBy
import io.github.hamidbahreini.remember.data.entities.FieldDef
import io.github.hamidbahreini.remember.data.entities.FieldKind
import io.github.hamidbahreini.remember.data.repositories.NoteRepository
import io.github.hamidbahreini.remember.media.MediaFiles
import io.github.hamidbahreini.remember.media.MediaLibrary
import io.github.hamidbahreini.remember.settings.AppSettings
import java.io.File
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * Database version 1 → 2: French Word notes lose "MyPhoto"; a picture in it moves to "Picture".
 * Nothing else may change: other notes, cards with their schedules, the review history.
 */
@RunWith(RobolectricTestRunner::class)
class Migration1To2Test {
    private val context get() = RuntimeEnvironment.getApplication()
    private val name = "migration-1-2.db"
    private val created = 1_790_000_000_000L
    private val migratedAt = 1_800_000_000_000L

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), RememberDatabase::class.java)

    @After fun reset() {
        Migration1To2.now = System::currentTimeMillis
    }

    private val wordFieldsV1 = listOf(
        FieldDef("Word"), FieldDef("Gender"), FieldDef("Meaning"), FieldDef("MeaningFa"),
        FieldDef("Picture", kind = FieldKind.Image), FieldDef("MyPhoto", kind = FieldKind.Image), FieldDef("Audio", kind = FieldKind.Audio),
        FieldDef("Sentence"), FieldDef("SentenceMeaning"), FieldDef("IPA"), FieldDef("Notes"),
    )

    private fun word(word: String, picture: String = "", myPhoto: String = ""): Map<String, String> =
        wordFieldsV1.associate { it.name to "" } + mapOf("Word" to word, "Meaning" to "meaning of $word", "Picture" to picture, "MyPhoto" to myPhoto)

    private fun json(fields: Map<String, String>) = Converters.json.encodeToString<Map<String, String>>(fields)

    private fun SupportSQLiteDatabase.note(id: Long, typeId: Long, fields: Map<String, String>) {
        execSQL(
            "INSERT INTO note (id, guid, noteTypeId, fieldsJson, tags, source, createdAt, updatedAt) VALUES (?, ?, ?, ?, ' lesson-fr-g01 ', 'import', ?, ?)",
            arrayOf<Any>(id, "guid-$id", typeId, json(fields), created, created),
        )
        execSQL("INSERT INTO note_version (noteId, fieldsJson, changedBy, at) VALUES (?, ?, 'import', ?)", arrayOf<Any>(id, json(fields), created))
        // One new card and one that I have studied, with its schedule.
        execSQL("INSERT INTO card (noteId, ord, deckId, state, step, due, reps, lapses, suspended, flag) VALUES (?, 1, 1, 0, 0, ?, 0, 0, 0, 0)", arrayOf<Any>(id, created + id))
        execSQL(
            "INSERT INTO card (noteId, ord, deckId, state, step, due, stability, difficulty, lastReview, reps, lapses, suspended, flag) " +
                "VALUES (?, 0, 1, 2, NULL, ?, 12.5, 4.25, ?, 3, 1, 0, 2)",
            arrayOf<Any>(id, created + 86_400_000L * id, created),
        )
    }

    private val untouched = listOf("card", "review_log", "deck", "deck_config", "media")

    /**
     * Makes a version 1 database as it is on a phone: the lesson's kind of notes, studied cards, answers.
     * Returns the rows that the migration must not change.
     */
    private fun createVersion1(): Map<String, List<String>> =
        helper.createDatabase(name, 1).use { db ->
            db.execSQL(
                "INSERT INTO deck_config (id, name, newPerDay, reviewsPerDay, desiredRetention, learningSteps, relearningSteps, maxIntervalDays, fuzz, burySiblings, leechThreshold, leechSuspend, newCardOrder) " +
                    "VALUES (1, 'Français', 15, 200, 0.9, '[60,600]', '[600]', 36500, 1, 1, 8, 0, 'added')",
            )
            db.execSQL("INSERT INTO deck (id, name, language, configId, description, createdAt) VALUES (1, 'Français', 'fr', 1, '', ?)", arrayOf<Any>(created))
            db.execSQL(
                "INSERT INTO note_type (id, name, kind, fields, templates, css, builtInKey, builtInVersion) VALUES (1, 'French Word (picture)', 'standard', ?, ?, '', 'french-word', 1)",
                arrayOf<Any>(
                    Converters.json.encodeToString(wordFieldsV1),
                    """[{"ord":0,"name":"Picture → Word","front":"{{#MyPhoto}}{{MyPhoto}}{{/MyPhoto}}{{^MyPhoto}}{{Picture}}{{/MyPhoto}}","back":"{{Word}}","enabled":true}]""",
                ),
            )
            db.execSQL(
                "INSERT INTO note_type (id, name, kind, fields, templates, css, builtInKey, builtInVersion) VALUES (2, 'Basic', 'standard', ?, ?, '', 'basic', 1)",
                arrayOf<Any>(
                    Converters.json.encodeToString(listOf(FieldDef("Front"), FieldDef("Back"))),
                    """[{"ord":0,"name":"Front → Back","front":"{{Front}}","back":"{{Back}}","enabled":true}]""",
                ),
            )
            db.note(1, 1, word("je suis")) // like every note of the first lesson: no picture at all
            db.note(2, 1, word("la pomme", picture = "stock.webp", myPhoto = "mine.webp"))
            db.note(3, 1, word("le chat", myPhoto = "my-cat.webp"))
            db.note(4, 1, word("le chien", picture = "dog.webp"))
            // Another type is left alone, whatever its content says.
            db.note(5, 2, mapOf("Front" to "MyPhoto", "Back" to "a word, not a field"))
            for (cardId in listOf(2L, 4L)) {
                db.execSQL(
                    "INSERT INTO review_log (cardId, rating, reviewedAt, durationMs, stateBefore, stabilityAfter, difficultyAfter, scheduledDays) VALUES (?, 3, ?, 4200, 0, 12.5, 4.25, 12)",
                    arrayOf<Any>(cardId, created),
                )
            }
            untouched.associateWith { db.rows(it) } + ("note 5" to db.rows("note").filter { "id=5|" in it })
        }

    /** Every row of [table] as text, to compare before and after. */
    private fun SupportSQLiteDatabase.rows(table: String): List<String> = query("SELECT * FROM $table ORDER BY id").use { cursor ->
        buildList {
            while (cursor.moveToNext()) add((0 until cursor.columnCount).joinToString("|") { "${cursor.getColumnName(it)}=${cursor.getString(it)}" })
        }
    }

    @Test
    fun `MyPhoto moves into Picture, and cards, schedules and answers stay exactly as they were`() = runBlocking {
        val before = createVersion1()
        assertEquals(10, before.getValue("card").size)
        assertEquals(2, before.getValue("review_log").size)

        Migration1To2.now = { migratedAt }
        helper.runMigrationsAndValidate(name, 2, true, *Migrations.All).use { db ->
            for (table in untouched) assertEquals(table, before.getValue(table), db.rows(table))
            assertEquals(before.getValue("note 5"), db.rows("note").filter { "id=5|" in it })
        }

        val db = Room.databaseBuilder(context, RememberDatabase::class.java, name).addMigrations(*Migrations.All).build()
        try {
            val notes = NoteRepository(db, TestClock)
            val type = notes.noteTypes().first { it.builtInKey == "french-word" }
            assertEquals(2, type.builtInVersion)
            assertFalse(type.fields.any { it.name == "MyPhoto" })
            val expectedKeys = type.fields.map { it.name }.toSet()

            // Without a MyPhoto: only the empty entry is gone. No new history entry, the same "last changed".
            for ((id, picture) in listOf(1L to "", 4L to "dog.webp")) {
                val note = db.noteDao().byId(id)!!
                assertEquals(expectedKeys, note.fields.keys)
                assertEquals(picture, note.fields["Picture"])
                assertEquals(Instant.ofEpochMilli(created), note.updatedAt)
                assertEquals(1, notes.history(id).size)
            }
            // With a MyPhoto: it is the picture now (it was the one the cards showed).
            for ((id, picture) in listOf(2L to "mine.webp", 3L to "my-cat.webp")) {
                val note = db.noteDao().byId(id)!!
                assertEquals(expectedKeys, note.fields.keys)
                assertEquals(picture, note.fields["Picture"])
                assertEquals(Instant.ofEpochMilli(migratedAt), note.updatedAt)
                val history = notes.history(id)
                assertEquals(listOf(ChangedBy.Import, ChangedBy.Import), history.map { it.changedBy })
                assertEquals(note.fields, history.first().fields)
                assertEquals(Instant.ofEpochMilli(migratedAt), history.first().at)
            }
            // The stock picture that my photo replaced is still in the history …
            assertEquals("stock.webp", notes.history(2).last().fields["Picture"])
            assertEquals("mine.webp", notes.history(2).last().fields["MyPhoto"])
            assertEquals("meaning of la pomme", db.noteDao().byId(2)!!.fields["Meaning"])

            // … so the cleanup keeps its file.
            val files = MediaFiles(context)
            files.directory.deleteRecursively()
            files.directory.mkdirs()
            for (file in listOf("stock.webp", "mine.webp", "my-cat.webp", "dog.webp", "nobody.webp")) File(files.directory, file).writeText("x")
            val settings = AppSettings(PreferenceDataStoreFactory.create { File(context.cacheDir, "migration-${System.nanoTime()}.preferences_pb") })
            val library = MediaLibrary(context, db, files, settings, TestClock)
            assertEquals(1, library.deleteUnused())
            assertTrue(File(files.directory, "stock.webp").isFile)
            assertFalse(File(files.directory, "nobody.webp").exists())

            // The migrated notes can be edited and saved like any other.
            notes.updateNote(3, db.noteDao().byId(3)!!.fields + ("Meaning" to "cat"), listOf("animal"), ChangedBy.User)
            assertEquals("cat", db.noteDao().byId(3)!!.fields["Meaning"])
            assertEquals(2, db.cardDao().ofNote(3).size)
        } finally {
            db.close()
        }
    }

    @Test
    fun `running on a database without French Word notes changes nothing`() {
        helper.createDatabase("empty-1-2.db", 1).close()
        helper.runMigrationsAndValidate("empty-1-2.db", 2, true, *Migrations.All).use { db ->
            assertEquals(emptyList<String>(), db.rows("note"))
            assertEquals(emptyList<String>(), db.rows("note_version"))
        }
    }
}
