package io.github.hamidbahreini.remember.data

import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.MediaOrigin
import io.github.hamidbahreini.remember.data.entities.MediaEntity
import io.github.hamidbahreini.remember.data.entities.ChangedBy
import io.github.hamidbahreini.remember.data.entities.NoteSource
import io.github.hamidbahreini.remember.data.entities.NoteTypeEntity
import io.github.hamidbahreini.remember.data.entities.Tags
import io.github.hamidbahreini.remember.data.repositories.CardGenerator
import io.github.hamidbahreini.remember.data.repositories.DeckCounts
import io.github.hamidbahreini.remember.data.repositories.DeckRepository
import io.github.hamidbahreini.remember.data.repositories.NoCardsException
import io.github.hamidbahreini.remember.data.repositories.NoteRepository
import io.github.hamidbahreini.remember.data.repositories.StudyRepository
import io.github.hamidbahreini.remember.data.seed.BuiltInNoteTypes
import io.github.hamidbahreini.remember.review.template.CardSide
import io.github.hamidbahreini.remember.review.template.PlayItem
import io.github.hamidbahreini.remember.review.template.TemplateRenderer
import io.github.hamidbahreini.remember.srs.CardState
import io.github.hamidbahreini.remember.srs.Rating
import io.github.hamidbahreini.remember.srs.StudyCalendar
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class NotesAndStudyTest {
    private lateinit var db: RememberDatabase
    private lateinit var notes: NoteRepository
    private lateinit var study: StudyRepository
    private lateinit var types: Map<String, NoteTypeEntity>
    private var french = 0L
    private var english = 0L

    @Before fun open() = runBlocking {
        db = testDatabase(starterContent = true)
        notes = NoteRepository(db, TestClock)
        study = StudyRepository(db, TestClock) { StudyCalendar(ZoneOffset.UTC, dayStartHour = 4) }
        types = notes.noteTypes().associateBy { it.builtInKey!! }
        french = db.deckDao().byName("Français")!!.id
        english = db.deckDao().byName("English")!!.id
    }

    @After fun close() { db.close() }

    private val pomme = mapOf("Word" to "la pomme", "Gender" to "f", "MeaningFa" to "سیب", "Picture" to "pomme.webp")
    private suspend fun addWord(word: String, deck: Long = french) =
        notes.addNote(types.getValue("french-word").id, deck, mapOf("Word" to word, "MeaningFa" to "معنی $word"))

    // ---------- built-in note types

    @Test
    fun `the seven built-in note types are stored once and their templates have no mistakes`() = runTest {
        assertEquals(listOf("basic", "basic-reverse", "french-word", "minimal-pair", "phrase", "cloze", "error-fix"), BuiltInNoteTypes.All.map { it.builtInKey })
        NoteRepository(db, TestClock).ensureBuiltInNoteTypes() // a second start adds nothing
        assertEquals(7, db.noteTypeDao().all().size)

        for (type in BuiltInNoteTypes.All) {
            val renderer = TemplateRenderer(type.fields)
            val filled = type.fields.associate { it.name to if (it.name == "Text") "Je {{c1::mange}}." else "x.png" }
            for (template in type.templates) {
                val front = renderer.render(template.front, filled, CardSide.Front, clozeNumber = 1)
                val back = renderer.render(template.back, filled, CardSide.Back, clozeNumber = 1, frontSide = front)
                assertEquals("${type.name} / ${template.name}", emptyList<String>(), front.problems + back.problems)
                assertTrue("${type.name} / ${template.name}: both sides must show something", front.html.isNotBlank() && back.html.isNotBlank())
                assertNotEquals("${type.name} / ${template.name}: the back must differ from the front", front.html, back.html)
            }
        }
    }

    @Test
    fun `a French word card shows its picture, colours the word by gender and reads it aloud`() {
        val type = types.getValue("french-word")
        val renderer = TemplateRenderer(type.fields)
        val template = type.templates[0]

        val front = renderer.render(template.front, pomme, CardSide.Front)
        assertEquals("<img class=\"field field-Picture\" src=\"/media/pomme.webp\" alt=\"\">", front.html)

        val back = renderer.render(template.back, pomme, CardSide.Back, frontSide = front)
        assertTrue(back.html.contains("<div class=\"word gender-f\"><span class=\"field field-Word\" dir=\"ltr\">la pomme</span></div>"))
        assertTrue(back.html.contains("dir=\"rtl\">سیب"))
        assertEquals(listOf(PlayItem.Tts("fr_FR", "la pomme")), back.playItems) // no recording, so the phone reads it
        val recorded = renderer.render(template.back, pomme + ("Audio" to "pomme.mp3"), CardSide.Back, frontSide = front)
        assertEquals(listOf(PlayItem.File("pomme.mp3")), recorded.playItems)
    }

    @Test
    fun `a note makes the cards its content allows`() {
        val word = types.getValue("french-word")
        assertEquals(listOf(0, 1), CardGenerator.cardOrds(word, pomme)) // Word → Meaning is off by default
        assertEquals(listOf(1), CardGenerator.cardOrds(word, mapOf("Word" to "la pomme"))) // nothing to show on the picture card
        assertEquals(listOf(0), CardGenerator.cardOrds(word, mapOf("MeaningFa" to "سیب")))
        assertEquals(emptyList<Int>(), CardGenerator.cardOrds(word, mapOf("Notes" to "only a note")))

        assertEquals(listOf(0, 1), CardGenerator.cardOrds(types.getValue("basic-reverse"), mapOf("Front" to "a", "Back" to "b")))
        assertEquals(listOf(0), CardGenerator.cardOrds(types.getValue("basic-reverse"), mapOf("Front" to "a")))
        assertEquals(listOf(0, 2), CardGenerator.cardOrds(types.getValue("cloze"), mapOf("Text" to "{{c3::Je}} {{c1::mange}} {{c1::bien}}")))
        assertEquals(emptyList<Int>(), CardGenerator.cardOrds(types.getValue("cloze"), mapOf("Text" to "no cloze here")))
        assertEquals(listOf(0, 1), CardGenerator.cardOrds(types.getValue("minimal-pair"), mapOf("WordA" to "rue", "WordB" to "roue")))
    }

    // ---------- notes

    @Test
    fun `adding a note stores it with a random guid, its cards and its first history entry`() = runTest {
        val id = notes.addNote(types.getValue("french-word").id, french, pomme, tags = listOf("food"), source = NoteSource.Manual)
        val other = notes.addNote(types.getValue("french-word").id, french, pomme)

        val note = db.noteDao().byId(id)!!
        assertEquals("la pomme", note.fields["Word"])
        assertEquals("", note.fields["Notes"]) // every field of the type is present
        assertEquals(" food ", note.tags)
        assertEquals(36, note.guid.length)
        assertNotEquals(note.guid, db.noteDao().byId(other)!!.guid) // same content, still another guid

        val cards = db.cardDao().ofNote(id)
        assertEquals(listOf(0, 1), cards.map { it.ord })
        assertTrue(cards.all { it.state == CardState.New && it.deckId == french && it.due == TestNow })
        assertEquals(listOf(ChangedBy.User), notes.history(id).map { it.changedBy })
    }

    @Test
    fun `a note that would make no card, or names an unknown field, is refused and nothing is stored`() = runTest {
        val type = types.getValue("french-word").id
        assertThrows(NoCardsException::class.java) { runBlocking { notes.addNote(type, french, mapOf("Notes" to "x")) } }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { notes.addNote(type, french, mapOf("Wrod" to "x")) } }
        assertEquals(0, db.noteDao().count())
    }

    @Test
    fun `editing a note adds history and new cards but never removes a card`() = runTest {
        val id = notes.addNote(types.getValue("cloze").id, french, mapOf("Text" to "Je {{c1::mange}} une {{c2::pomme}}."))
        assertEquals(listOf(0, 1), db.cardDao().ofNote(id).map { it.ord })

        notes.updateNote(id, mapOf("Text" to "Je {{c1::mange}} une pomme {{c3::rouge}}."), tags = listOf("fruit"))

        assertEquals(listOf(0, 1, 2), db.cardDao().ofNote(id).map { it.ord }) // card 2 (ord 1) stays
        assertEquals(2, notes.history(id).size)
        assertEquals(" fruit ", db.noteDao().byId(id)!!.tags)

        notes.updateNote(id, db.noteDao().byId(id)!!.fields, tags = listOf("fruit", "verb")) // only the tags change
        assertEquals(2, notes.history(id).size)
    }

    @Test
    fun `an older version can be restored`() = runTest {
        val id = notes.addNote(types.getValue("basic").id, english, mapOf("Front" to "first", "Back" to "b"))
        notes.updateNote(id, mapOf("Front" to "second", "Back" to "b"), emptyList())
        val first = notes.history(id).last()

        notes.restoreVersion(id, first.id)

        assertEquals("first", db.noteDao().byId(id)!!.fields["Front"])
        assertEquals(listOf("first", "second", "first"), notes.history(id).map { it.fields["Front"] })
    }

    private suspend fun media(fileName: String, origin: MediaOrigin) {
        db.mediaDao().insert(MediaEntity(fileName = fileName, sha256 = fileName.padEnd(64, '0'), mime = "image/webp", origin = origin, createdAt = TestNow))
    }

    @Test
    fun `AI can change a note, but it never replaces or removes a picture or recording I added myself`() = runTest {
        media("mine.webp", MediaOrigin.Camera)
        media("my-voice.m4a", MediaOrigin.Recording)
        media("ai.webp", MediaOrigin.Ai)
        media("ai-2.webp", MediaOrigin.Ai)
        val id = notes.addNote(types.getValue("french-word").id, french, pomme + mapOf("Picture" to "mine.webp", "Audio" to "my-voice.m4a"))

        notes.updateNote(id, pomme + mapOf("Picture" to "ai.webp", "Audio" to "", "Meaning" to "an apple"), emptyList(), ChangedBy.Ai)
        val afterAi = db.noteDao().byId(id)!!
        assertEquals("mine.webp", afterAi.fields["Picture"]) // not replaced
        assertEquals("my-voice.m4a", afterAi.fields["Audio"]) // not removed
        assertEquals("an apple", afterAi.fields["Meaning"]) // the rest of the change is made
        assertEquals(ChangedBy.Ai, notes.history(id).first().changedBy)

        // After I said yes to exactly this replacement, it is made; I can always change it myself.
        notes.updateNote(id, afterAi.fields + ("Picture" to "ai.webp"), emptyList(), ChangedBy.Ai, replaceMyMedia = true)
        assertEquals("ai.webp", db.noteDao().byId(id)!!.fields["Picture"])
        // A picture the AI made is the AI's to replace.
        notes.updateNote(id, afterAi.fields + ("Picture" to "ai-2.webp"), emptyList(), ChangedBy.Ai)
        assertEquals("ai-2.webp", db.noteDao().byId(id)!!.fields["Picture"])
        notes.updateNote(id, afterAi.fields + ("Picture" to "mine.webp"), emptyList(), ChangedBy.User)
        assertEquals("mine.webp", db.noteDao().byId(id)!!.fields["Picture"])

        // A picture of unknown origin (no row in the media table) counts as mine.
        val other = notes.addNote(types.getValue("french-word").id, french, pomme + ("Picture" to "old-import.jpg"))
        notes.updateNote(other, pomme + ("Picture" to "ai.webp"), emptyList(), ChangedBy.Ai)
        assertEquals("old-import.jpg", db.noteDao().byId(other)!!.fields["Picture"])
        // An empty picture field is free for the AI.
        val empty = notes.addNote(types.getValue("french-word").id, french, pomme + ("Picture" to ""))
        notes.updateNote(empty, pomme + ("Picture" to "ai.webp"), emptyList(), ChangedBy.Ai)
        assertEquals("ai.webp", db.noteDao().byId(empty)!!.fields["Picture"])
    }

    // ---------- studying

    @Test
    fun `the French deck offers 15 new cards a day and the English deck 5, and I can change that`() = runTest {
        repeat(20) { addWord("mot$it") }
        repeat(20) { addWord("word$it", english) }

        assertEquals(15, study.queue(french).newCards.size)
        assertEquals(5, study.queue(english).newCards.size)

        val decks = DeckRepository(db, TestClock)
        decks.updatePreset(db.deckConfigDao().byName("English")!!.copy(newPerDay = 8))
        assertEquals(8, study.queue(english).newCards.size)
    }

    @Test
    fun `new cards come in the order I added them, and a deck includes its sub-decks`() = runTest {
        val verbs = DeckRepository(db, TestClock).createDeck("Français::Verbes", io.github.hamidbahreini.remember.data.entities.DeckLanguage.French, db.deckConfigDao().byName("Français")!!.id)
        val first = addWord("un"); val second = addWord("deux", verbs); val third = addWord("trois")

        val queue = study.queue(french).newCards.map { it.noteId }
        assertEquals(listOf(first, second, third), queue)
        assertEquals(listOf(second), study.queue(verbs).newCards.map { it.noteId })
    }

    /** "Français::Grammaire::01" with ten notes, then "Français::Vocabulaire::01" with ten, one card each. */
    private suspend fun grammarAndVocabulary(): Pair<Long, Long> {
        val decks = DeckRepository(db, TestClock)
        val preset = db.deckConfigDao().byName("Français")!!.id
        val language = io.github.hamidbahreini.remember.data.entities.DeckLanguage.French
        val ids = listOf("Français::Grammaire", "Français::Grammaire::01", "Français::Vocabulaire", "Français::Vocabulaire::01")
            .map { decks.createDeck(it, language, preset) }
        repeat(10) { notes.addNote(types.getValue("basic").id, ids[1], mapOf("Front" to "g$it", "Back" to "x")) }
        repeat(10) { notes.addNote(types.getValue("basic").id, ids[3], mapOf("Front" to "v$it", "Back" to "x")) }
        return ids[1] to ids[3]
    }

    /** Answers the first new card of [deck]'s queue [times] times; returns "g" or "v" for each, by the card's deck. */
    private suspend fun studyNew(deck: Long, times: Int, grammar: Long): String = buildString {
        repeat(times) {
            val card = study.queue(deck).newCards.firstOrNull() ?: return@buildString
            append(if (db.cardDao().byId(card.id)!!.deckId == grammar) "g" else "v")
            study.answer(card.id, Rating.Good, durationMs = 1000)
        }
    }

    @Test
    fun `new cards of sub-decks take turns, within the daily limit of the deck I study`() = runTest {
        val (grammar, _) = grammarAndVocabulary()
        assertTrue(db.deckConfigDao().byName("Français")!!.mixSubDecks) // on by default

        // 15 new cards a day for "Français" as a whole: grammar and vocabulary take turns, with the queue built again
        // after every answer, as on the study screen. Then the day's new cards are used up.
        assertEquals("gvgvgvgvgvgvgvg", studyNew(french, 20, grammar))
        assertEquals(0, study.queue(french).newCards.size)
    }

    @Test
    fun `cards I studied in a sub-deck alone count for its turns`() = runTest {
        val (grammar, _) = grammarAndVocabulary()
        assertEquals("ggg", studyNew(grammar, 3, grammar)) // in the morning, only the grammar lesson
        assertEquals("vvvgvg", studyNew(french, 6, grammar)) // in the evening, all of French: vocabulary catches up first
    }

    @Test
    fun `without mixing a deck gives its new cards in the order they were added`() = runTest {
        val (grammar, _) = grammarAndVocabulary()
        DeckRepository(db, TestClock).updatePreset(db.deckConfigDao().byName("Français")!!.copy(mixSubDecks = false))
        assertEquals("g".repeat(10) + "v".repeat(5), studyNew(french, 20, grammar))
    }

    @Test
    fun `the deck list counts today's cards like the queue, with sub-decks and daily limits`() = runTest {
        val verbs = DeckRepository(db, TestClock).createDeck("Français::Verbes", io.github.hamidbahreini.remember.data.entities.DeckLanguage.French, db.deckConfigDao().byName("Français")!!.id)
        repeat(12) { addWord("mot$it") }
        repeat(6) { addWord("verbe$it", verbs) }
        repeat(2) { addWord("word$it", english) }

        var counts = study.deckCounts()
        // 18 notes with two cards each; one card per note and day, and at most 15 new cards.
        assertEquals(DeckCounts(newCards = 15, learning = 0, reviews = 0, total = 36), counts.getValue(french))
        assertEquals(DeckCounts(newCards = 6, learning = 0, reviews = 0, total = 12), counts.getValue(verbs))
        assertEquals(DeckCounts(newCards = 2, learning = 0, reviews = 0, total = 4), counts.getValue(english))
        assertEquals(15, counts.getValue(french).dueToday)

        // One answer: that card is now in its learning steps, and one new card of today's 15 is used up.
        study.answer(study.queue(french).next(TestNow)!!.id, Rating.Good, durationMs = 1000)
        counts = study.deckCounts()
        assertEquals(DeckCounts(newCards = 14, learning = 1, reviews = 0, total = 36), counts.getValue(french))
        for ((deckId, count) in counts) {
            val queue = study.queue(deckId)
            assertEquals(Triple(queue.newCards.size, queue.learning.size, queue.reviews.size), Triple(count.newCards, count.learning, count.reviews))
        }
    }

    @Test
    fun `answering stores the schedule and the log, counts for today and hides the sibling card`() = runTest {
        val noteId = notes.addNote(types.getValue("french-word").id, french, pomme) // two cards
        repeat(3) { addWord("mot$it") }
        val card = study.queue(french).next(TestNow)!!
        assertEquals(noteId, card.noteId)
        val preview = study.preview(card.id)

        val outcome = study.answer(card.id, Rating.Good, durationMs = 3500)

        val stored = db.cardDao().byId(card.id)!!
        assertEquals(CardState.Learning, stored.state)
        assertEquals(preview.getValue(Rating.Good).due, stored.due) // the button showed exactly this
        assertEquals(1, stored.reps)
        val log = db.reviewLogDao().ofCard(card.id).single()
        assertEquals(Rating.Good, log.rating); assertEquals(3500, log.durationMs); assertEquals(CardState.New, log.stateBefore); assertEquals(TestNow, log.reviewedAt)
        assertFalse(outcome.becameLeech)

        val sibling = db.cardDao().ofNote(noteId).single { it.id != card.id }
        assertEquals(java.time.Instant.parse("2026-03-11T04:00:00Z"), sibling.buriedUntil)

        val after = study.queue(french)
        assertEquals(listOf(card.id), after.learning.map { it.id })
        assertEquals(3, after.newCards.size) // 15 a day minus the one I started; the sibling is hidden
        assertTrue(after.newCards.none { it.noteId == noteId })
    }

    @Test
    fun `undo puts everything back as it was`() = runTest {
        val noteId = notes.addNote(types.getValue("french-word").id, french, pomme)
        val before = db.cardDao().ofNote(noteId)
        val card = study.queue(french).next(TestNow)!!

        val outcome = study.answer(card.id, Rating.Easy, durationMs = 1000)
        assertNotEquals(before, db.cardDao().ofNote(noteId))
        study.undo(outcome.undo)

        assertEquals(before, db.cardDao().ofNote(noteId))
        assertEquals(0, db.reviewLogDao().count())
        assertEquals(card.id, study.queue(french).next(TestNow)!!.id)
    }

    @Test
    fun `the eighth lapse tags the note as a leech, and undo removes the tag again`() = runTest {
        val noteId = addWord("difficile")
        val row = db.cardDao().ofNote(noteId).first()
        db.cardDao().update(row.copy(state = CardState.Review, step = null, stability = 5.0, difficulty = 8.0, lastReview = TestNow.minusSeconds(86_400 * 5), reps = 20, lapses = 7))

        val outcome = study.answer(row.id, Rating.Again, durationMs = 1)

        assertTrue(outcome.becameLeech)
        assertEquals(listOf("leech"), Tags.decode(db.noteDao().byId(noteId)!!.tags))
        assertEquals(8, db.cardDao().byId(row.id)!!.lapses)
        assertFalse(db.cardDao().byId(row.id)!!.suspended) // suspending leeches is off by default

        study.undo(outcome.undo)
        assertEquals("", db.noteDao().byId(noteId)!!.tags)
        assertEquals(7, db.cardDao().byId(row.id)!!.lapses)
    }

    @Test
    fun `a buried or suspended card leaves today's queue`() = runTest {
        // Basic notes have one card each, so no sibling stays behind.
        suspend fun basicCard(front: String) = db.cardDao().ofNote(notes.addNote(types.getValue("basic").id, french, mapOf("Front" to front, "Back" to "x"))).single().id
        val a = basicCard("un")
        val b = basicCard("deux")
        study.bury(a)
        study.setSuspended(b, true)
        assertTrue(study.queue(french).isEmpty)
        assertNull(study.queue(french).next(TestNow))
        study.setSuspended(b, false)
        assertEquals(listOf(b), study.queue(french).newCards.map { it.id })
    }
}
