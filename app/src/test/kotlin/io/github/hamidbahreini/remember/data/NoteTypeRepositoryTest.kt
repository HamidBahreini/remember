package io.github.hamidbahreini.remember.data

import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.ChangedBy
import io.github.hamidbahreini.remember.data.entities.NoteTypeEntity
import io.github.hamidbahreini.remember.data.repositories.FieldDraft
import io.github.hamidbahreini.remember.data.repositories.NoteRepository
import io.github.hamidbahreini.remember.data.repositories.NoteTypeDraft
import io.github.hamidbahreini.remember.data.repositories.NoteTypeProblem
import io.github.hamidbahreini.remember.data.repositories.NoteTypeRepository
import io.github.hamidbahreini.remember.data.repositories.TemplateFields
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** My own note types: copies of the built-in ones that I can change without losing anything (SPEC §5.1). */
@RunWith(RobolectricTestRunner::class)
class NoteTypeRepositoryTest {
    private lateinit var db: RememberDatabase
    private lateinit var notes: NoteRepository
    private lateinit var types: NoteTypeRepository
    private var french = 0L

    @Before fun open() = runBlocking {
        db = testDatabase(starterContent = true)
        notes = NoteRepository(db, TestClock)
        types = NoteTypeRepository(db, TestClock)
        notes.ensureBuiltInNoteTypes()
        french = db.deckDao().byName("Français")!!.id
    }

    @After fun close() = db.close()

    private suspend fun builtIn(key: String): NoteTypeEntity = notes.noteTypes().first { it.builtInKey == key }
    private suspend fun copyOf(key: String): NoteTypeEntity = types.type(types.duplicate(builtIn(key).id))!!

    @Test
    fun `a copy is my own type with a new name, and the list says how many notes use each type`() = runTest {
        val word = builtIn("french-word")
        val copy = copyOf("french-word")
        assertEquals("French Word (picture) (copy)", copy.name)
        assertNull(copy.builtInKey)
        assertEquals(word.fields to word.templates, copy.fields to copy.templates)
        assertEquals("French Word (picture) (copy 2)", copyOf("french-word").name)

        notes.addNote(copy.id, french, mapOf("Word" to "la pomme", "Meaning" to "apple"))
        val list = types.observe().first()
        assertEquals(1, list.first { it.type.id == copy.id }.notes)
        assertEquals(0, list.first { it.type.id == word.id }.notes)
    }

    @Test
    fun `renaming a field keeps the content of every note, its history and the layouts that show it`() = runTest {
        val copy = copyOf("french-word")
        val id = notes.addNote(copy.id, french, mapOf("Word" to "la pomme", "Meaning" to "apple"))
        notes.updateNote(id, mapOf("Word" to "la pomme", "Meaning" to "an apple"), emptyList(), ChangedBy.User)
        val cardsBefore = db.cardDao().ofNote(id)

        val index = copy.fields.indexOfFirst { it.name == "Meaning" }
        val draft = NoteTypeDraft.of(copy).renameField(index, "English")
        assertEquals(emptyList<NoteTypeProblem>(), types.save(draft))

        val saved = types.type(copy.id)!!
        assertTrue("English" in saved.fields.map { it.name } && "Meaning" !in saved.fields.map { it.name })
        assertTrue(saved.templates.none { "{{Meaning}}" in it.front + it.back || "{{#Meaning}}" in it.front + it.back })
        assertTrue(saved.templates.any { "{{English}}" in it.front + it.back })
        val note = db.noteDao().byId(id)!!
        assertEquals("an apple", note.fields["English"])
        assertFalse("Meaning" in note.fields)
        assertEquals(listOf("an apple", "apple"), notes.history(id).map { it.fields["English"] })
        assertEquals(cardsBefore, db.cardDao().ofNote(id))
        // The note can still be edited.
        notes.updateNote(id, note.fields + ("English" to "the apple"), emptyList(), ChangedBy.User)
    }

    @Test
    fun `a field with content can't be removed, an empty one can`() = runTest {
        val copy = copyOf("french-word")
        val id = notes.addNote(copy.id, french, mapOf("Word" to "la pomme", "Meaning" to "apple"))
        val draft = NoteTypeDraft.of(copy)

        val withoutMeaning = draft.copy(fields = draft.fields.filterNot { it.name == "Meaning" })
        assertEquals(listOf(NoteTypeProblem.FieldHasContent("Meaning", 1)), types.save(withoutMeaning))
        assertEquals("apple", db.noteDao().byId(id)!!.fields["Meaning"])

        val withoutIpa = draft.copy(fields = draft.fields.filterNot { it.name == "IPA" } + FieldDraft(null, "Plural"))
        assertEquals(emptyList<NoteTypeProblem>(), types.save(withoutIpa))
        assertFalse("IPA" in db.noteDao().byId(id)!!.fields)
        assertEquals("apple", db.noteDao().byId(id)!!.fields["Meaning"])
        assertTrue("Plural" in types.type(copy.id)!!.fields.map { it.name })
    }

    @Test
    fun `turning a layout on makes its cards for the notes I have, and a layout with cards can't be turned off`() = runTest {
        val copy = copyOf("french-word")
        val id = notes.addNote(copy.id, french, mapOf("Word" to "la pomme", "Meaning" to "apple"))
        assertEquals(listOf(0, 1), db.cardDao().ofNote(id).map { it.ord })
        val draft = NoteTypeDraft.of(copy)

        val allOn = draft.copy(templates = draft.templates.map { it.copy(enabled = true) })
        assertEquals(emptyList<NoteTypeProblem>(), types.save(allOn))
        val cards = db.cardDao().ofNote(id)
        assertEquals(listOf(0, 1, 2), cards.map { it.ord })
        assertEquals(setOf(french), cards.map { it.deckId }.toSet())

        val firstOff = allOn.copy(templates = allOn.templates.map { if (it.ord == 0) it.copy(enabled = false) else it })
        assertEquals(listOf(NoteTypeProblem.LayoutHasCards("Picture → Word", 1)), types.save(firstOff))
        assertEquals(3, db.cardDao().ofNote(id).size)
    }

    @Test
    fun `what can't be saved is said, and built-in types are never changed here`() = runTest {
        val copy = copyOf("basic")
        val draft = NoteTypeDraft.of(copy)
        assertEquals(listOf(NoteTypeProblem.NameEmpty), types.problems(draft.copy(name = "  ")))
        assertEquals(listOf(NoteTypeProblem.NameTaken), types.problems(draft.copy(name = "Basic")))
        assertEquals(listOf(NoteTypeProblem.FieldNameTwice("Front")), types.problems(draft.copy(fields = draft.fields + FieldDraft(null, "Front"))))
        assertEquals(
            listOf(NoteTypeProblem.FieldNameEmpty, NoteTypeProblem.FieldNameInvalid("a:b")),
            types.problems(draft.copy(fields = draft.fields + FieldDraft(null, "") + FieldDraft(null, "a:b"))),
        )
        assertEquals(listOf(NoteTypeProblem.NoLayout), types.problems(draft.copy(templates = draft.templates.map { it.copy(enabled = false) })))
        val cloze = NoteTypeDraft.of(copyOf("cloze"))
        assertEquals(listOf(NoteTypeProblem.NoGapField), types.problems(cloze.copy(templates = cloze.templates.map { it.copy(front = "{{Text}}") })))

        val failure = runCatching { types.save(NoteTypeDraft.of(builtIn("basic")).copy(css = "x")) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun `only my own types without notes can be deleted`() = runTest {
        val used = copyOf("basic")
        notes.addNote(used.id, french, mapOf("Front" to "a", "Back" to "b"))
        val unused = copyOf("basic")
        assertFalse(types.delete(used.id))
        assertFalse(types.delete(builtIn("basic").id))
        assertTrue(types.delete(unused.id))
        assertNull(types.type(unused.id))
    }

    @Test
    fun `a field is renamed in every kind of reference, and nowhere else`() {
        val template = "{{Word}} {{#Word}}x{{/Word}} {{^Word}}y{{/Word}} {{cloze:Word}} {{text:Word}} {{tts fr_FR:Word}} {{tts:Word}} {{ Word }} {{Words}} Word {{FrontSide}}"
        assertEquals(
            "{{Mot}} {{#Mot}}x{{/Mot}} {{^Mot}}y{{/Mot}} {{cloze:Mot}} {{text:Mot}} {{tts fr_FR:Mot}} {{tts:Mot}} {{Mot}} {{Words}} Word {{FrontSide}}",
            TemplateFields.rename(template, "Word", "Mot"),
        )
        assertTrue(TemplateFields.isValidName("Meaning (Persian)"))
        for (bad in listOf("", " ", "a:b", "{x}", "#x", "/x", "FrontSide")) assertFalse(bad, TemplateFields.isValidName(bad))
    }
}
