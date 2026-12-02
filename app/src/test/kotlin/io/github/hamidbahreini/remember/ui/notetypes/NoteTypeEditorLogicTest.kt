package io.github.hamidbahreini.remember.ui.notetypes

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import io.github.hamidbahreini.remember.ui.TestViewModels
import io.github.hamidbahreini.remember.review.template.TemplateProblem
import io.github.hamidbahreini.remember.data.TestClock
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.FieldKind
import io.github.hamidbahreini.remember.data.repositories.NoteRepository
import io.github.hamidbahreini.remember.data.repositories.NoteTypeProblem
import io.github.hamidbahreini.remember.data.repositories.NoteTypeRepository
import io.github.hamidbahreini.remember.data.testDatabase
import io.github.hamidbahreini.remember.media.MediaFiles
import io.github.hamidbahreini.remember.media.RecordingSoundPlayer
import io.github.hamidbahreini.remember.media.tts.TtsEngine
import io.github.hamidbahreini.remember.media.tts.VoiceStatus
import io.github.hamidbahreini.remember.review.CardAudioPlayer
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.ui.screens.editor.FieldInput
import io.github.hamidbahreini.remember.ui.screens.editor.FieldPresentation
import io.github.hamidbahreini.remember.ui.screens.notetypes.NoteTypeEditorViewModel
import io.github.hamidbahreini.remember.ui.screens.notetypes.NoteTypesViewModel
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The note type manager through its view models, with a real database. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class NoteTypeEditorLogicTest {
    private object SilentVoice : TtsEngine {
        override suspend fun status(locale: String) = VoiceStatus.Ready
        override suspend fun speak(text: String, locale: String, rate: Float) = true
        override fun stop() = Unit
    }

    private lateinit var db: RememberDatabase
    private lateinit var notes: NoteRepository
    private lateinit var types: NoteTypeRepository
    private lateinit var player: CardAudioPlayer
    private var french = 0L

    @Before fun open() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val app = RuntimeEnvironment.getApplication()
        val settings = AppSettings(PreferenceDataStoreFactory.create { File(app.cacheDir, "types-${System.nanoTime()}.preferences_pb") })
        player = CardAudioPlayer(SilentVoice, settings, RecordingSoundPlayer(), MediaFiles(app))
        db = testDatabase(starterContent = true)
        notes = NoteRepository(db, TestClock)
        types = NoteTypeRepository(db, TestClock)
        notes.ensureBuiltInNoteTypes()
        french = db.deckDao().byName("Français")!!.id
    }

    private val models = TestViewModels()

    @After fun close() {
        models.finish()
        db.close()
        Dispatchers.resetMain()
    }

    private suspend fun editorOfCopy(key: String): Pair<Long, NoteTypeEditorViewModel> {
        val id = types.duplicate(notes.noteTypes().first { it.builtInKey == key }.id)
        val model = models.track(NoteTypeEditorViewModel(types, player, SavedStateHandle(mapOf("typeId" to id))))
        model.state.first { it.draft != null }
        return id to model
    }

    @Test
    fun `the list puts the built-in types first, and a new copy is opened in the editor`() = runTest {
        val model = models.track(NoteTypesViewModel(types, notes))
        var state = model.state.first { !it.loading }
        assertTrue(state.types.all { it.type.builtInKey != null })
        model.duplicate(state.types.first { it.type.builtInKey == "basic" }.type.id)
        state = model.state.first { it.copied != null && it.types.size == 8 }
        val copy = state.types.last()
        assertEquals("Basic (copy)", copy.type.name)
        assertEquals(copy.type.id, state.copied)
        model.copyOpened()
        model.delete(copy.type.id)
        assertEquals(7, model.state.first { it.types.none { type -> type.type.id == copy.type.id } }.types.size)
    }

    @Test
    fun `a copy of French Word is edited, previewed with sample text, and saved with my notes following`() = runTest {
        val (id, model) = editorOfCopy("french-word")
        val noteId = notes.addNote(id, french, mapOf("Word" to "la pomme", "Meaning" to "apple"))
        assertFalse(model.state.value.changed)

        // The preview: sample text while there was no note when the editor opened.
        val preview = model.state.value.preview()!!
        assertTrue(preview.html, "(Meaning)" in preview.html)
        assertEquals(emptyList<TemplateProblem>(), preview.problems)
        // A mistake in a template shows up at once.
        model.setLayoutFront("{{Nope}}")
        assertEquals(listOf(TemplateProblem.UnknownField("{{Nope}}")), model.state.value.preview()!!.problems)
        model.setLayoutFront("{{Meaning}}")

        // Names that are taken or invalid are refused; a rename goes into the layouts.
        val meaning = model.state.value.draft!!.fields.indexOfFirst { it.name == "Meaning" }
        assertFalse(model.fieldNameIsFree("Word"))
        assertFalse(model.fieldNameIsFree("a{b"))
        model.renameField(meaning, "Word")
        assertEquals("Meaning", model.state.value.draft!!.fields[meaning].name)
        val before = model.state.value.textVersion
        model.renameField(meaning, "English")
        assertEquals("{{English}}", model.state.value.draft!!.templates[0].front)
        assertTrue(model.state.value.textVersion > before)

        model.addField("Plural", FieldKind.Text)
        model.moveField(model.state.value.draft!!.fields.lastIndex, -1)
        model.setName("Mot français")
        model.addLayout("Card 4")
        assertEquals(3, model.state.value.layout) // the new layout is selected
        model.setLayoutBack("{{FrontSide}} = {{English}}")
        model.setCss(".card { color: red; }")
        assertTrue(model.state.value.changed)

        model.save()
        val saved = model.state.first { it.saved }
        assertFalse(saved.changed)
        val type = types.type(id)!!
        assertEquals("Mot français", type.name)
        assertEquals(listOf("Plural", "Notes"), type.fields.takeLast(2).map { it.name })
        assertEquals("Card 4", type.templates.last().name)
        assertEquals(".card { color: red; }", type.css)
        assertEquals("apple", db.noteDao().byId(noteId)!!.fields["English"])
        assertEquals(3, db.cardDao().ofNote(noteId).size) // the new layout made its card
        // After saving, the preview uses my note.
        assertTrue("apple" in model.state.value.preview()!!.html || "la pomme" in model.state.value.preview()!!.html)

        // Turning off a layout that has cards is refused, with the reason.
        model.selectLayout(0)
        model.setLayoutEnabled(false)
        model.save()
        val refused = model.state.first { it.problems.isNotEmpty() }
        assertEquals(listOf(NoteTypeProblem.LayoutHasCards("Picture → Word", 1)), refused.problems)

        // The copy keeps the gender choice of French words; a copy without "Word" would not.
        assertEquals(FieldInput.Gender, FieldPresentation.input(type, type.fields.first { it.name == "Gender" }))
    }
}
