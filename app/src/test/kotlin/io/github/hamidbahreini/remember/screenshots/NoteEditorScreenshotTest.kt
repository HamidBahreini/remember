package io.github.hamidbahreini.remember.screenshots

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
import io.github.hamidbahreini.remember.ui.screens.editor.DeckChoice
import io.github.hamidbahreini.remember.ui.screens.editor.EditorProblem
import io.github.hamidbahreini.remember.ui.screens.editor.NoteEditorScreen
import io.github.hamidbahreini.remember.ui.screens.editor.NoteEditorUiState
import java.io.File
import java.time.Instant
import java.util.TimeZone
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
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

    private fun editor(name: String, state: NoteEditorUiState, preview: Boolean = false) = captureScreen(name, variant) {
        NoteEditorScreen(
            state = state, mediaDirectory = File("unused"),
            onSelectNoteType = {}, onSelectDeck = {}, onFieldChange = { _, _ -> }, onTagsChange = {}, onSave = {},
            onOpenHistory = {}, onCloseHistory = {}, onUseVersion = {}, onAddedShown = {}, onRestoredShown = {}, onPlay = {}, onBack = {},
            startWithPreview = preview, previewArea = standIn,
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

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun variants(): List<ScreenshotVariant> = ScreenshotVariant.all
    }
}
