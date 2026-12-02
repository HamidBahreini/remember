package io.github.hamidbahreini.remember.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hamidbahreini.remember.data.db.Converters
import io.github.hamidbahreini.remember.data.db.Migrations
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.FieldDef
import io.github.hamidbahreini.remember.srs.NewCardOrder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * Database version 2 → 3: every preset gets "mix new cards from sub-decks", turned on.
 * Nothing else may change: presets keep their values, and cards, schedules, notes and the review history stay.
 */
@RunWith(RobolectricTestRunner::class)
class Migration2To3Test {
    private val context get() = RuntimeEnvironment.getApplication()
    private val name = "migration-2-3.db"
    private val created = 1_790_000_000_000L

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), RememberDatabase::class.java)

    private val tables = listOf("deck_config", "deck", "note_type", "note", "note_version", "card", "review_log", "media")

    /** Every row of [table] as text, column by column, to compare before and after. */
    private fun SupportSQLiteDatabase.rows(table: String): List<String> = query("SELECT * FROM $table ORDER BY id").use { cursor ->
        buildList {
            while (cursor.moveToNext()) add((0 until cursor.columnCount).joinToString("|") { "${cursor.getColumnName(it)}=${cursor.getString(it)}" })
        }
    }

    /** A version 2 database as it is on a phone: two presets, a deck with a sub-deck, a studied note. */
    private fun createVersion2(): Map<String, List<String>> =
        helper.createDatabase(name, 2).use { db ->
            db.execSQL(
                "INSERT INTO deck_config (id, name, newPerDay, reviewsPerDay, desiredRetention, learningSteps, relearningSteps, maxIntervalDays, fuzz, burySiblings, leechThreshold, leechSuspend, newCardOrder) " +
                    "VALUES (1, 'Français', 15, 200, 0.9, '[60,600]', '[600]', 36500, 1, 1, 8, 0, 'added')",
            )
            db.execSQL(
                "INSERT INTO deck_config (id, name, newPerDay, reviewsPerDay, desiredRetention, learningSteps, relearningSteps, maxIntervalDays, fuzz, burySiblings, leechThreshold, leechSuspend, newCardOrder, fsrsParams) " +
                    "VALUES (2, 'Mine', 7, 50, 0.85, '[30]', '[]', 365, 0, 0, 4, 1, 'random', '[0.5,1.5]')",
            )
            db.execSQL("INSERT INTO deck (id, name, language, configId, description, createdAt) VALUES (1, 'Français', 'fr', 1, '', ?)", arrayOf<Any>(created))
            db.execSQL("INSERT INTO deck (id, name, language, configId, description, createdAt) VALUES (2, 'Français::Grammaire', 'fr', 2, 'intro', ?)", arrayOf<Any>(created))
            db.execSQL(
                "INSERT INTO note_type (id, name, kind, fields, templates, css, builtInKey, builtInVersion) VALUES (1, 'Basic', 'standard', ?, ?, '', 'basic', 1)",
                arrayOf<Any>(
                    Converters.json.encodeToString(listOf(FieldDef("Front"), FieldDef("Back"))),
                    """[{"ord":0,"name":"Front → Back","front":"{{Front}}","back":"{{Back}}","enabled":true}]""",
                ),
            )
            val fields = Converters.json.encodeToString<Map<String, String>>(mapOf("Front" to "je suis", "Back" to "I am"))
            db.execSQL(
                "INSERT INTO note (id, guid, noteTypeId, fieldsJson, tags, source, createdAt, updatedAt) VALUES (1, 'guid-1', 1, ?, ' lesson-fr-g01 ', 'import', ?, ?)",
                arrayOf<Any>(fields, created, created),
            )
            db.execSQL("INSERT INTO note_version (noteId, fieldsJson, changedBy, at) VALUES (1, ?, 'import', ?)", arrayOf<Any>(fields, created))
            db.execSQL(
                "INSERT INTO card (id, noteId, ord, deckId, state, step, due, stability, difficulty, lastReview, reps, lapses, suspended, flag) " +
                    "VALUES (1, 1, 0, 2, 2, NULL, ?, 12.5, 4.25, ?, 3, 1, 0, 2)",
                arrayOf<Any>(created + 86_400_000L, created),
            )
            db.execSQL(
                "INSERT INTO review_log (cardId, rating, reviewedAt, durationMs, stateBefore, stabilityAfter, difficultyAfter, scheduledDays) VALUES (1, 3, ?, 4200, 0, 12.5, 4.25, 12)",
                arrayOf<Any>(created),
            )
            db.execSQL(
                "INSERT INTO media (id, fileName, sha256, mime, width, height, origin, aiModel, aiPrompt, createdAt) VALUES (1, 'mine.webp', 'abc', 'image/webp', 640, 480, 'camera', NULL, NULL, ?)",
                arrayOf<Any>(created),
            )
            tables.associateWith { db.rows(it) }
        }

    @Test
    fun `every preset gets mixing turned on, and nothing else changes`() {
        val before = createVersion2()
        assertEquals(2, before.getValue("deck_config").size)
        assertEquals(1, before.getValue("review_log").size)

        helper.runMigrationsAndValidate(name, 3, true, *Migrations.All).use { db ->
            for (table in tables - "deck_config") assertEquals(table, before.getValue(table), db.rows(table))
            // The presets keep every value; the new column comes last, on.
            assertEquals(before.getValue("deck_config").map { "$it|mixSubDecks=1" }, db.rows("deck_config"))
        }

        val db = Room.databaseBuilder(context, RememberDatabase::class.java, name).addMigrations(*Migrations.All).build()
        try {
            val presets = runBlocking { db.deckConfigDao().all() }
            assertEquals(listOf("Français" to true, "Mine" to true), presets.map { it.name to it.mixSubDecks })
            val mine = presets.single { it.name == "Mine" }
            assertEquals(Triple(NewCardOrder.Random, false, listOf(0.5, 1.5)), Triple(mine.newCardOrder, mine.burySiblings, mine.fsrsParams))
            // It can be turned off and stays off.
            runBlocking { db.deckConfigDao().update(mine.copy(mixSubDecks = false)) }
            assertEquals(false, runBlocking { db.deckConfigDao().byId(2) }!!.mixSubDecks)
        } finally {
            db.close()
        }
    }

    @Test
    fun `a new database has the column with the same default`() {
        helper.createDatabase("fresh-3.db", 3).use { db ->
            db.execSQL(
                "INSERT INTO deck_config (id, name, newPerDay, reviewsPerDay, desiredRetention, learningSteps, relearningSteps, maxIntervalDays, fuzz, burySiblings, leechThreshold, leechSuspend, newCardOrder) " +
                    "VALUES (1, 'Français', 15, 200, 0.9, '[60,600]', '[600]', 36500, 1, 1, 8, 0, 'added')",
            )
            assertEquals("1", db.query("SELECT mixSubDecks FROM deck_config").use { it.moveToFirst(); it.getString(0) })
        }
    }
}
