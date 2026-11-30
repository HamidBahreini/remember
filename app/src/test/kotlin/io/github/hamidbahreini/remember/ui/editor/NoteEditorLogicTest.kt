package io.github.hamidbahreini.remember.ui.editor

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import io.github.hamidbahreini.remember.data.TestClock
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.ChangedBy
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.entities.Tags
import io.github.hamidbahreini.remember.data.repositories.DeckRepository
import io.github.hamidbahreini.remember.data.repositories.NoteRepository
import io.github.hamidbahreini.remember.data.testDatabase
import io.github.hamidbahreini.remember.media.tts.TtsEngine
import io.github.hamidbahreini.remember.media.tts.VoiceStatus
import io.github.hamidbahreini.remember.review.CardAudioPlayer
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.ui.screens.editor.EditorProblem
import io.github.hamidbahreini.remember.ui.screens.editor.NoteEditorUiState
import io.github.hamidbahreini.remember.ui.screens.editor.NoteEditorViewModel
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Adding and editing notes through the editor's view model, with a real database. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class NoteEditorLogicTest {
    private object SilentVoice : TtsEngine {
        override suspend fun status(locale: String) = VoiceStatus.Ready
        override suspend fun speak(text: String, locale: String, rate: Float) = true
        override fun stop() = Unit
    }

    private lateinit var db: RememberDatabase
    private lateinit var notes: NoteRepository
    private lateinit var decks: DeckRepository
    private lateinit var player: CardAudioPlayer
    private var french = 0L
    private var english = 0L

    @Before fun open() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val settings = AppSettings(PreferenceDataStoreFactory.create { File(RuntimeEnvironment.getApplication().cacheDir, "editor-${System.nanoTime()}.preferences_pb") })
        player = CardAudioPlayer(SilentVoice, settings)
        db = testDatabase(starterContent = true)
        notes = NoteRepository(db, TestClock)
        decks = DeckRepository(db, TestClock)
        notes.ensureBuiltInNoteTypes()
        french = db.deckDao().byName("Français")!!.id
        english = db.deckDao().byName("English")!!.id
    }

    @After fun close() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun editor(noteId: Long = 0, deckId: Long = 0) =
        NoteEditorViewModel(notes, decks, player, SavedStateHandle(mapOf("noteId" to noteId, "deckId" to deckId)))

    private suspend fun NoteEditorViewModel.loaded(): NoteEditorUiState = state.first { !it.loading }

    private suspend fun typeId(key: String) = notes.noteTypes().first { it.builtInKey == key }.id

    @Test
    fun `a new note in a French deck starts as a French word, and nothing is changed yet`() = runTest {
        val state = editor(deckId = french).loaded()
        assertTrue(state.isNew)
        assertEquals("french-word", state.noteType?.builtInKey)
        assertEquals(french, state.deckId)
        assertFalse(state.changed)
        assertEquals(emptyList<Int>(), state.cardOrds)
        assertEquals("basic", editor(deckId = english).loaded().noteType?.builtInKey)
    }

    @Test
    fun `adding a word stores it with its cards and clears the form for the next one`() = runTest {
        val model = editor(deckId = french)
        model.loaded()
        model.setField("Word", "la pomme")
        model.setField("Meaning", "apple")
        model.setTags("food  fruit ")
        assertTrue(model.state.value.changed)
        assertEquals(listOf(0, 1), model.state.value.cardOrds) // say it (meaning → word) and listen
        model.save()

        val state = model.state.first { it.addedCards != null }
        assertEquals(2, state.addedCards)
        assertEquals("", state.fields["Word"])
        assertFalse(state.changed)
        assertEquals("food  fruit ", state.tags) // tags stay for the next note
        val note = db.noteDao().byId(db.cardDao().inDecks(listOf(french)).first().noteId)!!
        assertEquals("la pomme", note.fields["Word"])
        assertEquals(listOf("food", "fruit"), Tags.decode(note.tags))
        assertEquals(2, db.cardDao().countInDeck(french))
    }

    @Test
    fun `a note that makes no card is not stored`() = runTest {
        val model = editor(deckId = french)
        model.loaded()
        model.setField("Notes", "only a note")
        model.save()
        assertEquals(EditorProblem.NoCards, model.state.value.problem)
        assertEquals(0, db.noteDao().count())

        model.selectNoteType(typeId("cloze"))
        model.setField("Text", "Je suis étudiant.")
        model.save()
        assertEquals(EditorProblem.NoCards, model.state.value.problem) // a gap sentence without a gap
        model.setField("Text", "Je {{c1::suis}} étudiant.")
        assertNull(model.state.value.problem)
        assertEquals(listOf(0), model.state.value.cardOrds)
    }

    @Test
    fun `another note type keeps the fields with the same name`() = runTest {
        val model = editor(deckId = english)
        model.loaded()
        model.setField("Front", "hello")
        model.selectNoteType(typeId("basic-reverse"))
        assertEquals("hello", model.state.value.fields["Front"])
        model.selectNoteType(typeId("phrase"))
        assertEquals(setOf("Situation", "Phrase", "Example", "Audio", "Notes"), model.state.value.fields.keys)
    }

    @Test
    fun `editing stores a new version, moves the note to another deck, and an old version can come back`() = runTest {
        val noteId = notes.addNote(typeId("basic"), french, mapOf("Front" to "chat", "Back" to "cat"))
        val model = editor(noteId = noteId)
        val loaded = model.loaded()
        assertFalse(loaded.isNew)
        assertEquals("chat", loaded.fields["Front"])
        assertFalse(loaded.changed)

        model.setField("Back", "a cat")
        model.selectDeck(english)
        assertTrue(model.state.value.changed)
        model.save()
        model.state.first { it.saved }
        assertEquals("a cat", notes.note(noteId)!!.fields["Back"])
        assertEquals(english, notes.deckOf(noteId))
        val history = notes.history(noteId)
        assertEquals(listOf(ChangedBy.User, ChangedBy.User), history.map { it.changedBy }) // added by hand, then edited

        // The history, newest first; the first version goes back into the editor, unsaved.
        val again = editor(noteId = noteId)
        again.loaded()
        again.openHistory()
        val versions = again.state.first { it.history != null }.history!!
        assertEquals(listOf("a cat", "cat"), versions.map { it.fields["Back"] })
        again.useVersion(versions.last())
        val restored = again.state.value
        assertNull(restored.history)
        assertEquals("cat", restored.fields["Back"])
        assertTrue(restored.changed)
        assertEquals("a cat", notes.note(noteId)!!.fields["Back"]) // not stored until I save
    }
}
