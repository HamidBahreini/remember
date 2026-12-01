package io.github.hamidbahreini.remember.screenshots

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import io.github.hamidbahreini.remember.data.entities.ChangedBy
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.entities.NoteVersionEntity
import io.github.hamidbahreini.remember.data.seed.BuiltInNoteTypes
import io.github.hamidbahreini.remember.media.ImageImport
import io.github.hamidbahreini.remember.ui.screens.editor.DeckChoice
import io.github.hamidbahreini.remember.ui.screens.editor.EditorMediaActions
import io.github.hamidbahreini.remember.ui.screens.editor.EditorProblem
import io.github.hamidbahreini.remember.ui.screens.editor.NoteEditorScreen
import io.github.hamidbahreini.remember.ui.screens.editor.NoteEditorUiState
import io.github.hamidbahreini.remember.ui.screens.editor.Recording
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.util.TimeZone
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A tall screen, so that the whole form is in one image. The card preview is a stand-in (CardView is a WebView). */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h1800dp-420dpi")
class NoteEditorScreenshotTest(private val variant: ScreenshotVariant) {
    init {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC")) // the history shows times in the phone's time zone
    }

    private val types = BuiltInNoteTypes.All.mapIndexed { index, type -> type.copy(id = index + 1L) }
    private fun type(key: String) = types.first { it.builtInKey == key }
    private val decks = listOf(
        DeckChoice(1, "English", DeckLanguage.English),
        DeckChoice(2, "Français", DeckLanguage.French),
        DeckChoice(3, "Français › Grammaire", DeckLanguage.French),
    )
    private val standIn: @Composable (String, Modifier) -> Unit = { _, modifier ->
        Box(modifier, contentAlignment = Alignment.Center) {
            Text("(card content: checked on the emulator)", color = MaterialTheme.colorScheme.outline)
        }
    }

    private fun editor(name: String, state: NoteEditorUiState, preview: Boolean = false, mediaDirectory: File = File("unused")) = captureScreen(name, variant) {
        NoteEditorScreen(
            state = state, mediaDirectory = mediaDirectory,
            onSelectNoteType = {}, onSelectDeck = {}, onFieldChange = { _, _ -> }, onTagsChange = {}, onSave = {},
            onOpenHistory = {}, onCloseHistory = {}, onUseVersion = {}, onAddedShown = {}, onRestoredShown = {}, onPlay = {}, onBack = {},
            media = object : EditorMediaActions {}, startWithPreview = preview, previewArea = standIn,
        )
    }

    private val word = type("french-word")
    private val wordFields = word.fields.associate { it.name to "" } + mapOf(
        "Word" to "la pomme", "Gender" to "f", "Meaning" to "apple", "MeaningFa" to "سیب", "IPA" to "la pɔm",
        "Sentence" to "Je mange une pomme.", "SentenceMeaning" to "I eat an apple.",
    )
    private val adding = NoteEditorUiState(
        loading = false, noteTypes = types, noteType = word, decks = decks, deckId = 2, fields = wordFields,
        tags = "food", changed = true, cardOrds = listOf(0, 1),
    )

    @Test
    fun `adding a French word`() = editor("editor_add_word", adding)

    @Test
    fun `a gap sentence without a gap`() {
        val cloze = type("cloze")
        editor(
            "editor_cloze_no_gap",
            NoteEditorUiState(
                loading = false, noteId = 7, noteTypes = types, noteType = cloze, decks = decks, deckId = 3,
                fields = cloze.fields.associate { it.name to "" } + mapOf("Text" to "Je suis étudiant.", "Meaning" to "I am a student."),
                changed = true, problem = EditorProblem.NoCards,
            ),
        )
    }

    @Test
    fun `the history of a note`() {
        val at = Instant.parse("2026-11-28T09:15:00Z")
        val versions = listOf(
            NoteVersionEntity(3, 7, wordFields + ("Meaning" to "an apple"), ChangedBy.User, at.plusSeconds(86_400)),
            NoteVersionEntity(2, 7, wordFields + ("Meaning" to "apple (fruit)"), ChangedBy.Ai, at.plusSeconds(3_600)),
            NoteVersionEntity(1, 7, wordFields, ChangedBy.Import, at),
        )
        editor("editor_history", adding.copy(noteId = 7, changed = false, history = versions))
    }

    @Test
    fun `the preview of a card`() = editor("editor_preview", adding, preview = true)

    /** A folder with one stored picture: a red apple-like circle, made the way the app stores pictures. */
    private fun mediaFolder(): File {
        val folder = File(RuntimeEnvironment.getApplication().cacheDir, "screenshot-media").apply { mkdirs() }
        val bitmap = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.rgb(250, 246, 238))
            drawCircle(320f, 250f, 170f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(200, 30, 40) })
            drawRect(312f, 40f, 328f, 100f, Paint().apply { color = Color.rgb(90, 60, 30) })
        }
        val png = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        File(folder, "img-apple.webp").writeBytes(ImageImport.toWebp(png).bytes)
        return folder
    }

    @Test
    fun `a French word with a picture and a recording`() = editor(
        "editor_media",
        adding.copy(fields = wordFields + mapOf("Picture" to "img-apple.webp", "Audio" to "rec-apple.m4a"), cardOrds = listOf(0, 1)),
        mediaDirectory = mediaFolder(),
    )

    @Test
    fun `recording into the audio field`() = editor("editor_recording", adding.copy(recording = Recording("Audio", seconds = 7)))

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun variants(): List<ScreenshotVariant> = ScreenshotVariant.all
    }
}
