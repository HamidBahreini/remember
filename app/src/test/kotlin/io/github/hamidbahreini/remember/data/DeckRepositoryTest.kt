package io.github.hamidbahreini.remember.data

import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.CardEntity
import io.github.hamidbahreini.remember.data.entities.DeckConfigEntity
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.repositories.DeckDeletion
import io.github.hamidbahreini.remember.data.repositories.DeckNotEmptyException
import io.github.hamidbahreini.remember.data.repositories.DeckRepository
import io.github.hamidbahreini.remember.data.repositories.InvalidDeckNameException
import io.github.hamidbahreini.remember.data.repositories.InvalidPresetException
import io.github.hamidbahreini.remember.data.repositories.NameTakenException
import io.github.hamidbahreini.remember.data.repositories.NoteRepository
import io.github.hamidbahreini.remember.data.repositories.StudyRepository
import io.github.hamidbahreini.remember.data.repositories.toFsrsConfig
import io.github.hamidbahreini.remember.data.repositories.toStudyCard
import io.github.hamidbahreini.remember.data.repositories.toStudyOptions
import io.github.hamidbahreini.remember.data.repositories.withStudy
import io.github.hamidbahreini.remember.srs.CardState
import io.github.hamidbahreini.remember.srs.Fsrs6Scheduler
import io.github.hamidbahreini.remember.srs.NewCardOrder
import io.github.hamidbahreini.remember.srs.Rating
import io.github.hamidbahreini.remember.srs.StudyCalendar
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class DeckRepositoryTest {
    private lateinit var db: RememberDatabase
    private lateinit var repository: DeckRepository

    @Before fun open() {
        db = testDatabase(starterContent = true)
        repository = DeckRepository(db, TestClock)
    }

    @After fun close() { db.close() }

    private suspend fun preset(name: String): DeckConfigEntity = db.deckConfigDao().byName(name)!!

    @Test
    fun `I can change the number of new cards per day of a preset`() = runTest {
        repository.updatePreset(preset("English").copy(newPerDay = 8))
        repository.updatePreset(preset("Français").copy(newPerDay = 20, newCardOrder = NewCardOrder.Random))

        assertEquals(8, preset("English").newPerDay)
        assertEquals(20, preset("Français").newPerDay)
        assertEquals(NewCardOrder.Random, preset("Français").newCardOrder)
        // The study engine sees the new values.
        assertEquals(8, preset("English").toStudyOptions().newPerDay)
    }

    @Test
    fun `a new deck uses the preset I pick`() = runTest {
        val french = preset("Français")
        val id = repository.createDeck("  Français ::  Verbes ", DeckLanguage.French, french.id, description = " verbs ")

        val deck = db.deckDao().byId(id)!!
        assertEquals("Français::Verbes", deck.name)
        assertEquals("verbs", deck.description)
        assertEquals(french.id, deck.configId)
        assertEquals(TestNow, deck.createdAt)
        assertEquals(listOf("Français", "Français::Verbes"), repository.decksUsingPreset(french.id).map { it.name })
        assertEquals(3, repository.observeDecks().first().size)
    }

    @Test
    fun `bad deck names and names already in use are refused`() = runTest {
        val presetId = preset("English").id
        fun refused(type: Class<out Throwable>, name: String) = assertThrows(type) { runBlocking { repository.createDeck(name, DeckLanguage.English, presetId) } }

        refused(InvalidDeckNameException::class.java, "   ")
        refused(InvalidDeckNameException::class.java, "English::")
        refused(InvalidDeckNameException::class.java, "English:: ::Idioms")
        refused(NameTakenException::class.java, "English")
        refused(NameTakenException::class.java, " English ")
        assertThrows(IllegalArgumentException::class.java) { runBlocking { repository.createDeck("New", DeckLanguage.English, presetId = 999) } }
    }

    private suspend fun deckNames() = db.deckDao().all().map { it.name }
    private suspend fun deckId(name: String) = db.deckDao().byName(name)!!.id

    @Test
    fun `renaming a deck takes its sub-decks along`() = runTest {
        val french = preset("Français").id
        repository.createDeck("Français::Verbes", DeckLanguage.French, french)
        repository.createDeck("Français::Verbes::Passé", DeckLanguage.French, french)
        repository.createDeck("Français2", DeckLanguage.French, french) // only looks like a sub-deck

        repository.renameDeck(deckId("Français"), " French ")
        assertEquals(listOf("English", "Français2", "French", "French::Verbes", "French::Verbes::Passé"), deckNames())

        repository.renameDeck(deckId("French::Verbes"), "French::Verbs")
        assertEquals(listOf("English", "Français2", "French", "French::Verbs", "French::Verbs::Passé"), deckNames())

        // A deck can move under its own old name, and capital letters can change.
        repository.renameDeck(deckId("French"), "French::Old")
        assertEquals(listOf("English", "Français2", "French::Old", "French::Old::Verbs", "French::Old::Verbs::Passé"), deckNames())
        repository.renameDeck(deckId("English"), "ENGLISH")
        assertTrue("ENGLISH" in deckNames())
    }

    @Test
    fun `a rename that would clash with another deck is refused and nothing changes`() = runTest {
        val french = preset("Français").id
        repository.createDeck("Français::Verbes", DeckLanguage.French, french)
        repository.createDeck("French::Verbes", DeckLanguage.French, french)
        val before = deckNames()
        fun refused(type: Class<out Throwable>, deck: Long, name: String) = assertThrows(type) { runBlocking { repository.renameDeck(deck, name) } }

        refused(NameTakenException::class.java, deckId("Français"), "english")
        refused(NameTakenException::class.java, deckId("Français"), "French") // its sub-deck would clash with "French::Verbes"
        refused(InvalidDeckNameException::class.java, deckId("Français"), " :: ")
        assertThrows(NameTakenException::class.java) { runBlocking { repository.createDeck("ENGLISH", DeckLanguage.English, french) } }
        assertEquals(before, deckNames())
    }

    @Test
    fun `a deck can switch to another preset`() = runTest {
        repository.setPreset(deckId("English"), preset("Français").id)
        assertEquals(listOf("English", "Français"), repository.decksUsingPreset(preset("Français").id).map { it.name })
        assertThrows(IllegalArgumentException::class.java) { runBlocking { repository.setPreset(deckId("English"), 999) } }
    }

    @Test
    fun `a deck with cards is not deleted, an empty one is, with its empty sub-decks`() = runTest {
        val notes = NoteRepository(db, TestClock)
        val word = notes.noteTypes().first { it.builtInKey == "french-word" }.id
        val verbs = repository.createDeck("Français::Verbes", DeckLanguage.French, preset("Français").id)
        val note = notes.addNote(word, verbs, mapOf("Word" to "manger", "Meaning" to "to eat"))

        // The cards are in a sub-deck: neither the sub-deck nor its parent can go.
        for (deck in listOf(verbs, deckId("Français"))) {
            val error = assertThrows(DeckNotEmptyException::class.java) { runBlocking { repository.deleteDeck(deck) } }
            assertEquals(2, error.cards)
        }
        assertEquals(listOf("English", "Français", "Français::Verbes"), deckNames())
        assertEquals(2, db.cardDao().ofNote(note).size)

        repository.createDeck("English::Idioms", DeckLanguage.English, preset("English").id)
        assertEquals(DeckDeletion(subDecks = 1, cards = 0, notes = 0), repository.deleteDeck(deckId("English")))
        assertEquals(listOf("Français", "Français::Verbes"), deckNames())
    }

    @Test
    fun `deleting a deck with its cards removes sub-decks, cards and notes, but nothing of other decks`() = runTest {
        val notes = NoteRepository(db, TestClock)
        val word = notes.noteTypes().first { it.builtInKey == "french-word" }.id
        val french = deckId("Français")
        val verbs = repository.createDeck("Français::Verbes", DeckLanguage.French, preset("Français").id)
        val english = deckId("English")
        suspend fun add(text: String, deck: Long) = notes.addNote(word, deck, mapOf("Word" to text, "MeaningFa" to "معنی")) // two cards each

        val pomme = add("la pomme", french)
        val manger = add("manger", verbs)
        val shared = add("le livre", french)
        val apple = add("apple", english)
        // One card of "le livre" lives in the English deck.
        db.cardDao().ofNote(shared).last().let { db.cardDao().update(it.copy(deckId = english)) }
        // A review, to see that the history stays.
        val study = StudyRepository(db, TestClock) { StudyCalendar(ZoneOffset.UTC, dayStartHour = 4) }
        study.answer(db.cardDao().ofNote(pomme).first().id, Rating.Good, durationMs = 1000)

        assertEquals(DeckDeletion(subDecks = 1, cards = 5, notes = 2), repository.deletionPreview(french))
        assertEquals(DeckDeletion(subDecks = 1, cards = 5, notes = 2), repository.deleteDeck(french, withCards = true))

        assertEquals(listOf("English"), deckNames())
        assertEquals(null, db.noteDao().byId(pomme))
        assertEquals(null, db.noteDao().byId(manger))
        assertEquals(1, db.cardDao().ofNote(shared).size) // the note stays, with its card in the English deck
        assertEquals(2, db.cardDao().ofNote(apple).size)
        assertEquals(1, db.reviewLogDao().count())
        assertEquals(2, repository.observePresets().first().size)
        assertEquals(emptyList<Long>(), db.noteDao().versionsOf(pomme).map { it.id })
    }

    @Test
    fun `values outside their allowed range are refused and nothing is stored`() = runTest {
        val english = preset("English")
        fun refused(field: String, changed: DeckConfigEntity) {
            val error = assertThrows(InvalidPresetException::class.java) { runBlocking { repository.updatePreset(changed) } }
            assertEquals(field, error.field)
        }
        refused("newPerDay", english.copy(newPerDay = -1))
        refused("newPerDay", english.copy(newPerDay = 10_000))
        refused("reviewsPerDay", english.copy(reviewsPerDay = -5))
        refused("desiredRetention", english.copy(desiredRetention = 0.5))
        refused("desiredRetention", english.copy(desiredRetention = 1.0))
        refused("maxIntervalDays", english.copy(maxIntervalDays = 0))
        refused("leechThreshold", english.copy(leechThreshold = 0))
        refused("steps", english.copy(learningSteps = listOf(Duration.ZERO)))
        refused("name", english.copy(name = "  "))
        refused("fsrs", english.copy(fsrsParams = listOf(1.0, 2.0)))
        assertThrows(NameTakenException::class.java) { runBlocking { repository.updatePreset(english.copy(name = "Français")) } }

        assertEquals(english, preset("English"))
    }

    @Test
    fun `a copy of a preset can be saved under a new name`() = runTest {
        val id = repository.createPreset(preset("Français").copy(name = "Français rapide", newPerDay = 30))
        assertEquals(30, db.deckConfigDao().byId(id)!!.newPerDay)
        assertEquals(3, repository.observePresets().first().size)
        assertThrows(NameTakenException::class.java) { runBlocking { repository.createPreset(preset("English")) } }
    }

    @Test
    fun `a preset turns into the settings of the study engine`() = runTest {
        val preset = preset("Français").copy(desiredRetention = 0.85, maxIntervalDays = 365, fuzz = false, learningSteps = listOf(Duration.ofMinutes(5)), leechThreshold = 4, leechSuspend = true, burySiblings = false, reviewsPerDay = 50)
        val options = preset.toStudyOptions()
        assertEquals(15, options.newPerDay); assertEquals(50, options.reviewsPerDay)
        assertEquals(4, options.leechThreshold); assertTrue(options.leechSuspend); assertTrue(!options.burySiblings)
        val fsrs = preset.toFsrsConfig()
        assertEquals(0.85, fsrs.desiredRetention, 0.0); assertEquals(365, fsrs.maximumIntervalDays)
        assertEquals(listOf(Duration.ofMinutes(5)), fsrs.learningSteps); assertTrue(!fsrs.enableFuzzing)
    }

    @Test
    fun `a card row survives a trip through the study engine unchanged, and takes over a new schedule`() = runTest {
        val f = testDatabase().let { empty -> empty.insertFixture().also { empty.close() } } // ids only
        val row = CardEntity(id = 5, noteId = f.noteId, ord = 0, deckId = f.deckId, state = CardState.Review, step = null, due = TestNow, stability = 30.25, difficulty = 4.5, lastReview = TestNow.minusSeconds(86_400 * 30), reps = 6, lapses = 1, buriedUntil = TestNow.plusSeconds(60), flag = 2)
        assertEquals(row, row.withStudy(row.toStudyCard()))

        val answered = row.toStudyCard().copy(schedule = Fsrs6Scheduler().review(row.toStudyCard().schedule, Rating.Good, TestNow), reps = 7)
        val stored = row.withStudy(answered)
        assertEquals(7, stored.reps)
        assertEquals(TestNow, stored.lastReview)
        assertTrue(stored.due > TestNow && stored.stability!! > 30.25)
        assertEquals(2, stored.flag); assertEquals(row.deckId, stored.deckId) // untouched
        assertThrows(IllegalArgumentException::class.java) { row.withStudy(answered.copy(id = 6)) }
    }
}
