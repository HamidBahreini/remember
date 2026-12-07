package io.github.hamidbahreini.remember.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hamidbahreini.remember.data.db.Converters
import io.github.hamidbahreini.remember.data.db.Migrations
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.AiFeature
import io.github.hamidbahreini.remember.data.entities.AiOutcome
import io.github.hamidbahreini.remember.data.entities.AiProvider
import io.github.hamidbahreini.remember.data.entities.ChangedBy
import io.github.hamidbahreini.remember.data.entities.ChatContext
import io.github.hamidbahreini.remember.data.entities.ChatMessageEntity
import io.github.hamidbahreini.remember.data.entities.ChatRole
import io.github.hamidbahreini.remember.data.entities.ChatThreadEntity
import io.github.hamidbahreini.remember.data.entities.FieldDef
import io.github.hamidbahreini.remember.data.entities.NoteVersionEntity
import io.github.hamidbahreini.remember.data.entities.PromptOverrideEntity
import io.github.hamidbahreini.remember.data.entities.UsageRecordEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.Instant

/**
 * Database version 3 → 4: the AI tables (usage records, Ask AI's threads and messages, my own prompt versions) and a
 * note version's AI model. Nothing that was there may change: presets, decks, notes, their history, cards, schedules,
 * the review history and media stay exactly as they were.
 */
@RunWith(RobolectricTestRunner::class)
class Migration3To4Test {
    private val context get() = RuntimeEnvironment.getApplication()
    private val name = "migration-3-4.db"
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

    /** A version 3 database as it is on the phone: a preset, a deck, a studied note with its history, a picture. */
    private fun createVersion3(): Map<String, List<String>> =
        helper.createDatabase(name, 3).use { db ->
            db.execSQL(
                "INSERT INTO deck_config (id, name, newPerDay, reviewsPerDay, desiredRetention, learningSteps, relearningSteps, maxIntervalDays, fuzz, burySiblings, leechThreshold, leechSuspend, newCardOrder, mixSubDecks) " +
                    "VALUES (1, 'Français', 15, 200, 0.9, '[60,600]', '[600]', 36500, 1, 1, 8, 0, 'added', 0)",
            )
            db.execSQL("INSERT INTO deck (id, name, language, configId, description, createdAt) VALUES (1, 'Français', 'fr', 1, '', ?)", arrayOf<Any>(created))
            db.execSQL(
                "INSERT INTO note_type (id, name, kind, fields, templates, css, builtInKey, builtInVersion) VALUES (1, 'Basic', 'standard', ?, ?, '', 'basic', 1)",
                arrayOf<Any>(
                    Converters.json.encodeToString(listOf(FieldDef("Front"), FieldDef("Back"))),
                    """[{"ord":0,"name":"Front → Back","front":"{{Front}}","back":"{{Back}}","enabled":true}]""",
                ),
            )
            val fields = Converters.json.encodeToString<Map<String, String>>(mapOf("Front" to "la bibliothèque", "Back" to "the library"))
            db.execSQL(
                "INSERT INTO note (id, guid, noteTypeId, fieldsJson, tags, source, createdAt, updatedAt) VALUES (1, 'guid-1', 1, ?, '', 'manual', ?, ?)",
                arrayOf<Any>(fields, created, created),
            )
            db.execSQL("INSERT INTO note_version (noteId, fieldsJson, changedBy, at) VALUES (1, ?, 'user', ?)", arrayOf<Any>(fields, created))
            db.execSQL(
                "INSERT INTO card (id, noteId, ord, deckId, state, step, due, stability, difficulty, lastReview, reps, lapses, suspended, flag) " +
                    "VALUES (1, 1, 0, 1, 2, NULL, ?, 12.5, 4.25, ?, 3, 1, 0, 2)",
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
    fun `the AI tables are added empty, and nothing that was there changes`() {
        val before = createVersion3()
        assertEquals(1, before.getValue("review_log").size)

        helper.runMigrationsAndValidate(name, 4, true, *Migrations.All).use { db ->
            for (table in tables - "note_version") assertEquals(table, before.getValue(table), db.rows(table))
            // The note's history keeps every value; the new column comes last, empty.
            assertEquals(before.getValue("note_version").map { "$it|aiModel=null" }, db.rows("note_version"))
            for (table in listOf("usage_record", "chat_thread", "chat_message")) assertEquals(table, emptyList<String>(), db.rows(table))
            assertEquals(0, db.query("SELECT COUNT(*) FROM prompt_override").use { it.moveToFirst(); it.getInt(0) })
        }
    }

    @Test
    fun `after the migration a chat about a note keeps its usage, and deleting things keeps what must stay`() {
        createVersion3()
        helper.runMigrationsAndValidate(name, 4, true, *Migrations.All).close()

        val db = Room.databaseBuilder(context, RememberDatabase::class.java, name).addMigrations(*Migrations.All).allowMainThreadQueries().build()
        try {
            runBlocking {
                val at = Instant.ofEpochMilli(created + 1000)
                val usage = db.usageDao().insert(
                    UsageRecordEntity(
                        provider = AiProvider.Gemini, model = "gemini-3.8-flash", feature = AiFeature.AskAi, tokensIn = 1200, tokensOut = 400,
                        tokensThinking = 150, estCostMicroUsd = 2400, paidTier = true, outcome = AiOutcome.Complete, at = at,
                    ),
                )
                val thread = db.chatDao().insertThread(ChatThreadEntity(title = "la bibliothèque", context = ChatContext.Note, noteId = 1, createdAt = at, updatedAt = at))
                db.chatDao().insertMessage(ChatMessageEntity(threadId = thread, role = ChatRole.User, text = "Explain this", createdAt = at))
                val answer = db.chatDao().insertMessage(
                    ChatMessageEntity(
                        threadId = thread, role = ChatRole.Model, text = "**la bibliothèque** (f.): the library. False friend: *la librairie* is a bookshop.",
                        provider = AiProvider.Gemini, model = "gemini-3.8-flash", providerData = """[{"type":"model_output"}]""", usageId = usage, createdAt = at,
                    ),
                )
                assertEquals(AiOutcome.Complete, db.chatDao().messageById(answer)!!.outcome) // the column's default
                assertEquals(listOf(ChatRole.User, ChatRole.Model), db.chatDao().messagesOf(thread).map { it.role })

                // "Save to card" records the model in the note's history.
                db.noteDao().insertVersion(NoteVersionEntity(noteId = 1, fields = mapOf("Front" to "la bibliothèque", "Back" to "the library"), changedBy = ChangedBy.Ai, at = at, aiModel = "gemini-3.8-flash"))
                assertEquals("gemini-3.8-flash", db.noteDao().versionsOf(1).first().aiModel)

                db.promptOverrideDao().upsert(PromptOverrideEntity("ask_ai", baseVersion = 1, content = "mine", updatedAt = at))
                db.promptOverrideDao().upsert(PromptOverrideEntity("ask_ai", baseVersion = 1, content = "mine, changed", updatedAt = at))
                assertEquals("mine, changed", db.promptOverrideDao().byName("ask_ai")!!.content)

                // Deleting the note keeps the thread (it stops pointing at the note).
                db.noteDao().deleteByIds(listOf(1))
                assertNull(db.chatDao().threadById(thread)!!.noteId)
                // Deleting the thread deletes its messages but keeps the month's usage.
                db.chatDao().deleteThread(thread)
                assertEquals(emptyList<ChatMessageEntity>(), db.chatDao().messagesOf(thread))
                assertEquals(listOf(usage), db.usageDao().since(Instant.EPOCH).map { it.id })
            }
        } finally {
            db.close()
        }
    }
}
