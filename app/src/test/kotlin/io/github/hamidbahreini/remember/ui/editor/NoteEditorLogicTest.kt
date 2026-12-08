package io.github.hamidbahreini.remember.ui.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import io.github.hamidbahreini.remember.ui.TestViewModels
import io.github.hamidbahreini.remember.data.TestClock
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.ChangedBy
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.entities.MediaOrigin
import io.github.hamidbahreini.remember.data.entities.Tags
import io.github.hamidbahreini.remember.data.repositories.DeckRepository
import io.github.hamidbahreini.remember.data.repositories.NoteRepository
import io.github.hamidbahreini.remember.data.testDatabase
import io.github.hamidbahreini.remember.media.FakeVoiceRecorder
import io.github.hamidbahreini.remember.media.MediaFiles
import io.github.hamidbahreini.remember.media.MediaLibrary
import io.github.hamidbahreini.remember.media.RecordingSoundPlayer
import io.github.hamidbahreini.remember.media.tts.TtsEngine
import io.github.hamidbahreini.remember.media.tts.VoiceStatus
import io.github.hamidbahreini.remember.review.CardAudioPlayer
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.ui.screens.editor.EditorProblem
import io.github.hamidbahreini.remember.ui.screens.editor.FrenchGender
import io.github.hamidbahreini.remember.ui.screens.editor.MediaProblem
import io.github.hamidbahreini.remember.ui.screens.editor.NoteEditorUiState
import io.github.hamidbahreini.remember.ui.screens.editor.NoteEditorViewModel
import io.github.hamidbahreini.remember.ui.screens.editor.Recording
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
import org.robolectric.annotation.GraphicsMode

/** Adding and editing notes through the editor's view model, with a real database. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real picture decoding, as on a phone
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
    private lateinit var files: MediaFiles
    private lateinit var library: MediaLibrary
    private val sound = RecordingSoundPlayer()
    private val recorder = FakeVoiceRecorder()
    private var french = 0L
    private var english = 0L

    @Before fun open() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val settings = AppSettings(PreferenceDataStoreFactory.create { File(RuntimeEnvironment.getApplication().cacheDir, "editor-${System.nanoTime()}.preferences_pb") })
        files = MediaFiles(RuntimeEnvironment.getApplication())
        player = CardAudioPlayer(SilentVoice, settings, sound, files)
        db = testDatabase(starterContent = true)
        library = MediaLibrary(RuntimeEnvironment.getApplication(), db, files, settings, TestClock)
        files.directory.deleteRecursively()
        files.incoming.deleteRecursively()
        notes = NoteRepository(db, TestClock)
        decks = DeckRepository(db, TestClock)
        notes.ensureBuiltInNoteTypes()
        french = db.deckDao().byName("Français")!!.id
        english = db.deckDao().byName("English")!!.id
    }

    private val models = TestViewModels()

    @After fun close() {
        models.finish()
        db.close()
        Dispatchers.resetMain()
    }

    private fun editor(noteId: Long = 0, deckId: Long = 0) =
        models.track(NoteEditorViewModel(notes, decks, player, library, recorder, SavedStateHandle(mapOf("noteId" to noteId, "deckId" to deckId))))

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

    @Test
    fun `back from Ask AI, the editor shows what "Save to card" added, but never over my unsaved changes`() = runTest {
        val noteId = notes.addNote(typeId("french-word"), french, mapOf("Word" to "bref", "Meaning" to "short"))
        val model = editor(noteId = noteId)
        val loaded = model.loaded()
        val stored = notes.note(noteId)!!

        // "Save to card" in Ask AI while the editor waits behind it.
        notes.updateNote(noteId, stored.fields + ("Notes" to "<b>en bref</b>: in short"), emptyList(), ChangedBy.Ai, aiModel = "gemini-3.8-flash")
        model.refresh()
        val refreshed = model.state.first { it.fields["Notes"] == "<b>en bref</b>: in short" }
        assertFalse(refreshed.changed)
        assertEquals(loaded.fieldsVersion + 1, refreshed.fieldsVersion)
        assertEquals("gemini-3.8-flash", notes.history(noteId).first().aiModel)

        // With a change of mine waiting, the stored note doesn't replace it.
        model.setField("Meaning", "short, brief")
        notes.updateNote(noteId, notes.note(noteId)!!.fields + ("Notes" to "other"), emptyList(), ChangedBy.Ai)
        model.refresh()
        assertEquals("short, brief", model.state.value.fields["Meaning"])
        assertEquals("<b>en bref</b>: in short", model.state.value.fields["Notes"])
    }

    private fun pngFile(name: String, color: Int): File {
        val bitmap = Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawColor(color)
        return File(RuntimeEnvironment.getApplication().cacheDir, name).apply { outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    @Test
    fun `a picture from the gallery or the camera fills the field, and a new note with only a picture has changed`() = runTest {
        val model = editor(deckId = french)
        model.loaded()
        model.addPicture("Picture", Uri.fromFile(pngFile("gallery.png", Color.MAGENTA)), MediaOrigin.Gallery)
        var state = model.state.first { it.fields["Picture"].orEmpty().isNotEmpty() && it.mediaBusy == null }
        val picture = state.fields.getValue("Picture")
        assertTrue(File(files.directory, picture).isFile)
        assertTrue(state.changed)
        assertTrue(state.canSave)
        assertEquals(listOf(0), state.cardOrds) // picture → word; no listening card yet: there is no word to hear

        val photo = pngFile("camera.png", Color.CYAN)
        model.addCameraPhoto("Picture", photo)
        state = model.state.first { it.fields["Picture"] != picture && it.mediaBusy == null }
        assertFalse(photo.exists()) // the camera's file is deleted once stored
        assertEquals(MediaOrigin.Camera, db.mediaDao().byFileName(state.fields.getValue("Picture"))!!.origin)
        assertEquals(MediaOrigin.Gallery, db.mediaDao().byFileName(picture)!!.origin)

        model.removeMedia("Picture")
        assertEquals("", model.state.value.fields["Picture"])
        assertTrue(File(files.directory, picture).isFile) // the file stays until the cleanup
    }

    @Test
    fun `something that is not a picture leaves the field empty and says so`() = runTest {
        val model = editor(deckId = french)
        model.loaded()
        val text = File(RuntimeEnvironment.getApplication().cacheDir, "page.html").apply { writeText("<html></html>") }
        model.addPicture("Picture", Uri.fromFile(text), MediaOrigin.Clipboard)
        val state = model.state.first { it.mediaProblem != null }
        assertEquals(MediaProblem.NotAPicture, state.mediaProblem)
        assertEquals("", state.fields["Picture"])
        model.mediaProblemShown()
        assertNull(model.state.value.mediaProblem)
    }

    @Test
    fun `recording fills the audio field, and plays at normal and slow speed`() = runTest {
        val model = editor(deckId = french)
        model.loaded()
        model.startRecording("Audio")
        assertEquals(Recording("Audio"), model.state.value.recording)
        assertFalse(model.state.value.canSave) // not while recording
        model.stopRecording()
        val state = model.state.first { it.fields["Audio"].orEmpty().isNotEmpty() && it.mediaBusy == null }
        val name = state.fields.getValue("Audio")
        assertTrue(name.endsWith(".m4a"))
        assertNull(state.recording)
        assertEquals("fake m4a", File(files.directory, name).readText())
        assertTrue(files.incoming.listFiles().orEmpty().isEmpty()) // the recording's temporary file is gone

        model.playMedia("Audio", slow = false)
        model.playMedia("Audio", slow = true)
        assertEquals(listOf(name to 1f, name to 0.6f), sound.played)
    }

    @Test
    fun `a recording with nothing in it says so`() = runTest {
        val model = editor(deckId = french)
        model.loaded()
        recorder.nextLength = null
        model.startRecording("Audio")
        model.stopRecording()
        assertEquals(MediaProblem.RecordingFailed, model.state.value.mediaProblem)
        assertEquals("", model.state.value.fields["Audio"])
        assertNull(model.state.value.recording)
    }

    @Test
    fun `the article fills in the gender, and my own choice stays while I go on typing`() = runTest {
        val model = editor(deckId = french)
        model.loaded()
        fun gender() = model.state.value.fields["Gender"]

        model.setField("Word", "la")
        assertEquals("", gender()) // no noun yet
        model.setField("Word", "la p")
        assertEquals("f", gender())
        model.setField("Word", "la pomme")
        assertEquals("f", gender())

        // I know better (or want none): it stays, also when I correct the spelling.
        model.setField("Gender", "")
        model.setField("Word", "la pommes")
        assertEquals("", gender())
        // Another article changes it again.
        model.setField("Word", "Le livre")
        assertEquals("m", gender())
        model.setField("Word", "une table")
        assertEquals("f", gender())
        model.setField("Word", "un livre")
        assertEquals("m", gender())

        // l' and les don't say: what was chosen stays.
        model.setField("Word", "l’école")
        assertEquals("m", gender())
        model.setField("Gender", "f")
        model.setField("Word", "les écoles")
        assertEquals("f", gender())

        // Only French words: a basic card has no gender, and its text is left alone.
        val basic = editor(deckId = english)
        basic.loaded()
        basic.setField("Front", "la pomme")
        assertEquals(setOf("Front", "Back"), basic.state.value.fields.keys)
    }

    @Test
    fun `what the article of a French word says about its gender`() {
        assertEquals("m", FrenchGender.fromArticle("le chat"))
        assertEquals("m", FrenchGender.fromArticle("  Un chien "))
        assertEquals("f", FrenchGender.fromArticle("la maison"))
        assertEquals("f", FrenchGender.fromArticle("UNE table"))
        for (unknown in listOf("l'ami", "l’école", "les enfants", "des pommes", "je suis", "le", "la ", "lapin", "unetable", "")) {
            assertNull(unknown, FrenchGender.fromArticle(unknown))
        }
        assertEquals("f", FrenchGender.of(" F "))
        assertEquals("", FrenchGender.of("m/f"))
    }
}
