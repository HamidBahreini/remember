package io.github.hamidbahreini.remember.data.interop

import io.github.hamidbahreini.remember.ai.PromptTemplates
import io.github.hamidbahreini.remember.data.TestNow
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.ChangedBy
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.entities.NoteSource
import io.github.hamidbahreini.remember.data.entities.Tags
import io.github.hamidbahreini.remember.data.repositories.DeckRepository
import io.github.hamidbahreini.remember.data.repositories.NoteRepository
import io.github.hamidbahreini.remember.data.seed.BuiltInNoteTypes
import io.github.hamidbahreini.remember.data.testDatabase
import io.github.hamidbahreini.remember.settings.LearnerProfile
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.TimeZone
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Adding cards from text (SPEC §9.2): the preview, the batch with its tag and history, the order of the cards, undo. */
@RunWith(RobolectricTestRunner::class)
class CardImporterTest {
    private class MovingClock(var now: Instant) : Clock() {
        override fun instant(): Instant = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?): Clock = this
    }

    private lateinit var db: RememberDatabase
    private lateinit var notes: NoteRepository
    private lateinit var importer: CardImporter
    private val clock = MovingClock(TestNow)
    private var french = 0L
    private val timeZone = TimeZone.getDefault()

    @Before fun open() = runTest {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC")) // the tag has the local date
        db = testDatabase(starterContent = true)
        notes = NoteRepository(db, clock)
        importer = CardImporter(db, notes, clock)
        french = DeckRepository(db, clock).createDeck("Français::Mots du jour", DeckLanguage.French, db.deckConfigDao().byName("Français")!!.id)
    }

    @After fun close() {
        db.close()
        TimeZone.setDefault(timeZone)
    }

    private val words = """
        ```
        Word | Gender | Meaning | IPA | Sentence | SentenceMeaning | Notes
        le pain | m | bread | lə pɛ̃ | Je prends du **pain**. | I take some bread. |
        l'école | f | school | le.kɔl | Ma fille va à **l'école**. | My daughter goes to school. | une école
        ```
    """.trimIndent()

    private suspend fun type(key: String) = notes.noteTypes().first { it.builtInKey == key }

    @Test
    fun `a batch is added with the day's tag, as an import, in the history too`() = runTest {
        val preview = importer.preview(CardImportType.FrenchWord, words)
        assertEquals(listOf("le pain", "l'école"), preview.notes.map { it.fields["Word"] })
        assertTrue(preview.problems.isEmpty() && preview.skipped.isEmpty())

        val batch = importer.add(french, preview)

        assertEquals("import-2026-03-10", batch.tag)
        assertEquals(2, batch.noteIds.size)
        for (id in batch.noteIds) {
            val note = notes.note(id)!!
            assertEquals(listOf("import-2026-03-10"), Tags.decode(note.tags))
            assertEquals(NoteSource.Import, note.source)
            assertEquals(listOf(ChangedBy.Import), notes.history(id).map { it.changedBy })
            assertEquals(french, notes.deckOf(id))
        }
        val ecole = notes.note(batch.noteIds[1])!!.fields
        assertEquals("f", ecole["Gender"])
        assertEquals("Ma fille va à <b>l'école</b>.", ecole["Sentence"])
        assertEquals("", ecole["Picture"])
    }

    @Test
    fun `each batch of a day gets a tag of its own`() = runTest {
        val tags = listOf("le pain", "le lait", "le sel").map { word ->
            importer.add(french, importer.preview(CardImportType.FrenchWord, "Word | Gender | Meaning\n$word | m | x")).tag
        }
        assertEquals(listOf("import-2026-03-10", "import-2026-03-10-2", "import-2026-03-10-3"), tags)

        clock.now = TestNow + Duration.ofDays(1)
        assertEquals("import-2026-03-11", importer.add(french, importer.preview(CardImportType.FrenchWord, "Word | Meaning\nle riz | rice")).tag)
    }

    @Test
    fun `a note I have already, in any deck, is left out with that deck's name, and a note twice in the text comes once`() = runTest {
        val fruits = DeckRepository(db, clock).createDeck("Français::Vocabulaire::Les fruits", DeckLanguage.French, db.deckConfigDao().byName("Français")!!.id)
        notes.addNote(type(BuiltInNoteTypes.FrenchWordKey).id, fruits, mapOf("Word" to "la pomme", "Meaning" to "apple"))

        val preview = importer.preview(
            CardImportType.FrenchWord,
            """
            Word | Gender | Meaning
            La Pomme | f | apple
            le pain | m | bread
            le pain | m | loaf
            l’école | f | school
            l'école | f | school
            """.trimIndent(),
        )

        assertEquals(listOf("le pain", "l’école"), preview.notes.map { it.fields["Word"] })
        assertEquals(
            listOf(
                SkippedNote.InMyCards(2, "La Pomme", "Les fruits"),
                SkippedNote.Repeated(4, "le pain", 3),
                SkippedNote.Repeated(6, "l'école", 5),
            ),
            preview.skipped,
        )
    }

    @Test
    fun `a phrase is the same when its French is, whatever the situation says`() = runTest {
        notes.addNote(type("phrase").id, french, mapOf("Situation" to "You greet the baker.", "Phrase" to "Bonjour, madame !"))

        val preview = importer.preview(
            CardImportType.Phrase,
            """
            Situation | Phrase | Example | Notes
            You say hello to the woman at the bakery. | Bonjour, madame ! | |
            You greet the baker. | Bonsoir, madame ! | |
            """.trimIndent(),
        )

        // The text gets French typography (a no-break space before "!"), and is still the same phrase.
        assertEquals(listOf("Bonsoir, madame\u00A0!"), preview.notes.map { it.fields["Phrase"] })
        assertEquals(listOf<SkippedNote>(SkippedNote.InMyCards(2, "Bonjour, madame\u00A0!", "Mots du jour")), preview.skipped)
    }

    @Test
    fun `the new cards come after the ones there already, in the text's order, the listening card first`() = runTest {
        val before = notes.addNote(type(BuiltInNoteTypes.FrenchWordKey).id, french, mapOf("Word" to "le sel", "Meaning" to "salt"))
        clock.now = TestNow + Duration.ofMinutes(5)

        val batch = importer.add(french, importer.preview(CardImportType.FrenchWord, words))

        val queue = db.cardDao().ofNotes(listOf(before) + batch.noteIds).sortedWith(compareBy({ it.due }, { it.id }))
        val (pain, ecole) = batch.noteIds
        assertEquals(
            listOf(before to 0, before to 1, pain to 1, pain to 0, ecole to 1, ecole to 0),
            queue.map { it.noteId to it.ord },
        )
        assertEquals(clock.now, queue[2].due)
    }

    @Test
    fun `cloze, phrase and basic notes get the fields of their note type`() = runTest {
        val cloze = importer.add(french, importer.preview(CardImportType.Cloze, "Text | Meaning | Extra\nJe {{c1::prends}} le bus. | I take the bus. | prendre"))
        assertEquals("I take the bus.", notes.note(cloze.noteIds.single())!!.fields["Meaning"])
        assertEquals(1, db.cardDao().ofNote(cloze.noteIds.single()).size)

        val phrase = importer.add(french, importer.preview(CardImportType.Phrase, "You thank someone. | Merci beaucoup ! | Merci bien ! | "))
        assertEquals("Merci bien\u00A0!", notes.note(phrase.noteIds.single())!!.fields["Example"])

        val reverse = importer.add(french, importer.preview(CardImportType.BasicReverse, "Front | Back\nla gare | the station"))
        assertEquals(2, db.cardDao().ofNote(reverse.noteIds.single()).size)
        assertEquals("basic-reverse", db.noteTypeDao().byId(notes.note(reverse.noteIds.single())!!.noteTypeId)!!.builtInKey)
    }

    @Test
    fun `every column is a field of its note type, and the key field is one of the columns`() = runTest {
        for (type in CardImportType.entries) {
            val fields = type(type.noteTypeKey).fields.map { it.name }
            for (column in type.columns) assertTrue("${type.name}: ${column.field}", column.field in fields)
            assertTrue(type.name, type.keyField in type.columns.map { it.field })
        }
    }

    @Test
    fun `the prompt pasted instead of Gemini's answer adds nothing and is named`() = runTest {
        val prompt = CardImportPrompts(PromptTemplates(RuntimeEnvironment.getApplication(), db.promptOverrideDao()))
            .prompt(CardImportType.FrenchWord, DeckLanguage.French, LearnerProfile(), topic = "", count = 20)

        val preview = importer.preview(CardImportType.FrenchWord, prompt)

        assertTrue(preview.isPrompt)
        assertTrue(preview.notes.isEmpty() && preview.problems.isEmpty())
        assertFalse(importer.preview(CardImportType.FrenchWord, words).isPrompt)
    }

    @Test
    fun `undo takes the batch back with its cards and history, and nothing else`() = runTest {
        val mine = notes.addNote(type(BuiltInNoteTypes.FrenchWordKey).id, french, mapOf("Word" to "le sel", "Meaning" to "salt"))
        val batch = importer.add(french, importer.preview(CardImportType.FrenchWord, words))

        importer.undo(batch)

        assertEquals(listOf(mine), db.noteDao().all().map { it.id })
        assertTrue(db.cardDao().ofNotes(batch.noteIds).isEmpty())
        assertTrue(db.noteDao().versionsOfNotes(batch.noteIds).isEmpty())
        assertEquals(2, db.cardDao().ofNote(mine).size)
    }
}
