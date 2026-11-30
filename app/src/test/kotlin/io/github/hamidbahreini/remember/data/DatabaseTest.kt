package io.github.hamidbahreini.remember.data

import android.database.sqlite.SQLiteConstraintException
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.CardEntity
import io.github.hamidbahreini.remember.data.entities.CardTemplate
import io.github.hamidbahreini.remember.data.entities.ChangedBy
import io.github.hamidbahreini.remember.data.entities.DeckConfigEntity
import io.github.hamidbahreini.remember.data.entities.DeckEntity
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.entities.FieldDef
import io.github.hamidbahreini.remember.data.entities.FieldDirection
import io.github.hamidbahreini.remember.data.entities.FieldKind
import io.github.hamidbahreini.remember.data.entities.MediaEntity
import io.github.hamidbahreini.remember.data.entities.MediaOrigin
import io.github.hamidbahreini.remember.data.entities.NoteEntity
import io.github.hamidbahreini.remember.data.entities.NoteSource
import io.github.hamidbahreini.remember.data.entities.NoteTypeEntity
import io.github.hamidbahreini.remember.data.entities.NoteTypeKind
import io.github.hamidbahreini.remember.data.entities.NoteVersionEntity
import io.github.hamidbahreini.remember.data.entities.ReviewLogEntity
import io.github.hamidbahreini.remember.data.entities.Tags
import io.github.hamidbahreini.remember.srs.CardState
import io.github.hamidbahreini.remember.srs.NewCardOrder
import io.github.hamidbahreini.remember.srs.Rating
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class DatabaseTest {
    private lateinit var db: RememberDatabase

    @Before fun open() { db = testDatabase() }
    @After fun close() { db.close() }

    @Test
    fun `every table stores and returns all of its values`() = runTest {
        val preset = DeckConfigEntity(
            name = "Mon préréglage", newPerDay = 7, reviewsPerDay = 120, desiredRetention = 0.87,
            learningSteps = listOf(Duration.ofSeconds(30), Duration.ofMinutes(15), Duration.ofDays(1)), relearningSteps = emptyList(),
            maxIntervalDays = 400, fuzz = false, burySiblings = false, leechThreshold = 5, leechSuspend = true,
            newCardOrder = NewCardOrder.Random, fsrsParams = List(21) { 0.5 + it / 100.0 },
        )
        val presetId = db.deckConfigDao().insert(preset)
        assertEquals(preset.copy(id = presetId), db.deckConfigDao().byId(presetId))

        val deck = DeckEntity(name = "Français::Vocabulaire", language = DeckLanguage.French, configId = presetId, description = "واژه‌ها", createdAt = TestNow)
        val deckId = db.deckDao().insert(deck)
        assertEquals(deck.copy(id = deckId), db.deckDao().byId(deckId))

        val noteType = NoteTypeEntity(
            name = "French Word", kind = NoteTypeKind.Cloze,
            fields = listOf(FieldDef("Word"), FieldDef("MeaningFa", FieldDirection.Rtl), FieldDef("Picture", kind = FieldKind.Image), FieldDef("Audio", kind = FieldKind.Audio)),
            templates = listOf(CardTemplate(0, "Picture → Word", "<img src=\"{{Picture}}\">", "{{Word}}"), CardTemplate(1, "Word → Meaning", "{{Word}}", "{{MeaningFa}}", enabled = false)),
            css = ".card { color: #123; }", builtInKey = "french-word", builtInVersion = 3,
        )
        val noteTypeId = db.noteTypeDao().insert(noteType)
        assertEquals(noteType.copy(id = noteTypeId), db.noteTypeDao().byId(noteTypeId))
        assertEquals(noteTypeId, db.noteTypeDao().byBuiltInKey("french-word")?.id)

        val fields = mapOf("Word" to "l'œuf \"frais\" <b>été</b>", "MeaningFa" to "تخم‌مرغِ تازه", "Picture" to "abc.webp", "Audio" to "")
        val note = NoteEntity(guid = "g-1", noteTypeId = noteTypeId, fields = fields, tags = Tags.encode(listOf("leech", "food")), source = NoteSource.Ai, createdAt = TestNow, updatedAt = TestNow.plusSeconds(5))
        val noteId = db.noteDao().insert(note)
        assertEquals(note.copy(id = noteId), db.noteDao().byId(noteId))
        assertEquals(noteId, db.noteDao().byGuid("g-1")?.id)

        val version = NoteVersionEntity(noteId = noteId, fields = fields, changedBy = ChangedBy.Ai, at = TestNow)
        val versionId = db.noteDao().insertVersion(version)
        assertEquals(listOf(version.copy(id = versionId)), db.noteDao().versionsOf(noteId))

        val card = CardEntity(
            noteId = noteId, ord = 1, deckId = deckId, state = CardState.Relearning, step = 2, due = TestNow.plusSeconds(600),
            stability = 12.345678901234567, difficulty = 6.5, lastReview = TestNow, reps = 9, lapses = 2, suspended = true,
            buriedUntil = TestNow.plusSeconds(3600), flag = 3,
        )
        val cardId = db.cardDao().insert(card)
        assertEquals(card.copy(id = cardId), db.cardDao().byId(cardId))

        val newCardId = db.cardDao().insert(CardEntity(noteId = noteId, ord = 0, deckId = deckId, due = TestNow))
        val newCard = db.cardDao().byId(newCardId)!!
        assertEquals(CardState.New, newCard.state)
        assertNull(newCard.stability); assertNull(newCard.lastReview); assertNull(newCard.buriedUntil)

        val log = ReviewLogEntity(cardId = cardId, rating = Rating.Hard, reviewedAt = TestNow, durationMs = 4200, stateBefore = CardState.Review, stabilityAfter = 20.5, difficultyAfter = 6.6, scheduledDays = 18)
        val logId = db.reviewLogDao().insert(log)
        assertEquals(listOf(log.copy(id = logId)), db.reviewLogDao().ofCard(cardId))

        val media = MediaEntity(fileName = "abc.webp", sha256 = "ab".repeat(32), mime = "image/webp", width = 1024, height = 768, origin = MediaOrigin.Ai, aiModel = "some-model", aiPrompt = "a red apple", createdAt = TestNow)
        val mediaId = db.mediaDao().insert(media)
        assertEquals(media.copy(id = mediaId), db.mediaDao().bySha256("ab".repeat(32)))
        val audio = MediaEntity(fileName = "a.mp3", sha256 = "cd".repeat(32), mime = "audio/mpeg", origin = MediaOrigin.Recording, createdAt = TestNow)
        assertEquals(audio.copy(id = db.mediaDao().insert(audio)), db.mediaDao().byFileName("a.mp3"))
    }

    @Test
    fun `values are stored by fixed codes, not by their names in code`() = runTest {
        val f = db.insertFixture()
        db.cardDao().update(db.cardDao().byId(f.cardId)!!.copy(state = CardState.Review, step = null))
        db.reviewLogDao().insert(ReviewLogEntity(cardId = f.cardId, rating = Rating.Easy, reviewedAt = TestNow, durationMs = 1, stateBefore = CardState.Relearning, stabilityAfter = 1.0, difficultyAfter = 1.0, scheduledDays = 1))
        db.noteDao().insertVersion(NoteVersionEntity(noteId = f.noteId, fields = emptyMap(), changedBy = ChangedBy.Import, at = TestNow))
        db.mediaDao().insert(MediaEntity(fileName = "x", sha256 = "y", mime = "z", origin = MediaOrigin.Tts, createdAt = TestNow))

        fun stored(sql: String): String = db.openHelper.readableDatabase.query(sql).use { it.moveToFirst(); it.getString(0) }

        assertEquals("fr", stored("SELECT language FROM deck"))
        assertEquals("added", stored("SELECT newCardOrder FROM deck_config"))
        assertEquals("[60,600]", stored("SELECT learningSteps FROM deck_config"))
        assertEquals("standard", stored("SELECT kind FROM note_type"))
        assertEquals("""[{"name":"Front","dir":"ltr","kind":"text"},{"name":"Back","dir":"ltr","kind":"text"}]""", stored("SELECT fields FROM note_type"))
        assertEquals("manual", stored("SELECT source FROM note"))
        assertEquals("""{"Front":"la pomme","Back":"سیب"}""", stored("SELECT fieldsJson FROM note"))
        assertEquals("2", stored("SELECT state FROM card"))
        assertEquals(TestNow.toEpochMilli().toString(), stored("SELECT due FROM card"))
        assertEquals("4", stored("SELECT rating FROM review_log"))
        assertEquals("3", stored("SELECT stateBefore FROM review_log"))
        assertEquals("import", stored("SELECT changedBy FROM note_version"))
        assertEquals("tts", stored("SELECT origin FROM media"))
    }

    @Test
    fun `deleting a note deletes its cards and versions but keeps the review history`() = runTest {
        val f = db.insertFixture()
        db.noteDao().insertVersion(NoteVersionEntity(noteId = f.noteId, fields = emptyMap(), changedBy = ChangedBy.User, at = TestNow))
        db.reviewLogDao().insert(ReviewLogEntity(cardId = f.cardId, rating = Rating.Good, reviewedAt = TestNow, durationMs = 1, stateBefore = CardState.New, stabilityAfter = 1.0, difficultyAfter = 1.0, scheduledDays = 0))

        db.noteDao().delete(db.noteDao().byId(f.noteId)!!)

        assertNull(db.cardDao().byId(f.cardId))
        assertEquals(emptyList<NoteVersionEntity>(), db.noteDao().versionsOf(f.noteId))
        assertEquals(1, db.reviewLogDao().count())
        assertEquals(emptyList<ReviewLogEntity>(), db.reviewLogDao().ofCard(f.cardId))
    }

    @Test
    fun `things that are still in use cannot be deleted`() = runTest {
        val f = db.insertFixture()
        assertThrows(SQLiteConstraintException::class.java) { kotlinx.coroutines.runBlocking { db.deckDao().delete(db.deckDao().byId(f.deckId)!!) } }
        assertThrows(SQLiteConstraintException::class.java) { kotlinx.coroutines.runBlocking { db.deckConfigDao().delete(db.deckConfigDao().byId(f.presetId)!!) } }
    }

    @Test
    fun `duplicates of unique values are refused`() = runTest {
        val f = db.insertFixture()
        fun refused(block: suspend () -> Unit) = assertThrows(SQLiteConstraintException::class.java) { kotlinx.coroutines.runBlocking { block() } }

        refused { db.noteDao().insert(NoteEntity(guid = "guid-1", noteTypeId = f.noteTypeId, fields = emptyMap(), createdAt = TestNow, updatedAt = TestNow)) }
        refused { db.cardDao().insert(CardEntity(noteId = f.noteId, ord = 0, deckId = f.deckId, due = TestNow)) }
        refused { db.deckDao().insert(DeckEntity(name = "Test deck", language = DeckLanguage.Other, configId = f.presetId, createdAt = TestNow)) }
        refused { db.deckConfigDao().insert(DeckConfigEntity(name = "Test preset")) }
        refused { db.cardDao().insert(CardEntity(noteId = 999, ord = 0, deckId = f.deckId, due = TestNow)) } // no such note
    }

    @Test
    fun `studiedSince counts new cards once and every review answer, per deck and from the given time`() = runTest {
        val f = db.insertFixture()
        val otherDeck = db.deckDao().insert(DeckEntity(name = "Other", language = DeckLanguage.English, configId = f.presetId, createdAt = TestNow))
        val card2 = db.cardDao().insert(CardEntity(noteId = f.noteId, ord = 1, deckId = f.deckId, due = TestNow))
        val cardInOtherDeck = db.cardDao().insert(CardEntity(noteId = f.noteId, ord = 2, deckId = otherDeck, due = TestNow))

        suspend fun log(card: Long, before: CardState, secondsAfterNow: Long) = db.reviewLogDao().insert(
            ReviewLogEntity(cardId = card, rating = Rating.Good, reviewedAt = TestNow.plusSeconds(secondsAfterNow), durationMs = 1, stateBefore = before, stabilityAfter = 1.0, difficultyAfter = 1.0, scheduledDays = 0),
        )
        log(f.cardId, CardState.New, 10); log(f.cardId, CardState.Learning, 20); log(f.cardId, CardState.New, 30) // undo and answer again: still one new card
        log(card2, CardState.Review, 40); log(card2, CardState.Review, 50)
        log(card2, CardState.Review, -3600) // before "since"
        log(cardInOtherDeck, CardState.New, 60); log(cardInOtherDeck, CardState.Review, 70)

        val counts = db.reviewLogDao().studiedSince(listOf(f.deckId), TestNow)
        assertEquals(1, counts.newCards)
        assertEquals(2, counts.reviews)
        val both = db.reviewLogDao().studiedSince(listOf(f.deckId, otherDeck), TestNow)
        assertEquals(2, both.newCards)
        assertEquals(3, both.reviews)
    }

    @Test
    fun `tags are stored with a space around each tag`() {
        assertEquals(" leech food ", Tags.encode(listOf("leech", " food ", "leech", "")))
        assertEquals(" two_words ", Tags.encode(listOf("two words")))
        assertEquals("", Tags.encode(emptyList()))
        assertEquals(listOf("leech", "food"), Tags.decode(" leech food "))
        assertEquals(emptyList<String>(), Tags.decode(""))
        assertEquals("% leech %", Tags.likePattern("leech"))
    }
}
