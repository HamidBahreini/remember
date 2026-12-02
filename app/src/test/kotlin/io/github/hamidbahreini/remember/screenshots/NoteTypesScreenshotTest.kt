package io.github.hamidbahreini.remember.screenshots

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import io.github.hamidbahreini.remember.data.repositories.NoteTypeDraft
import io.github.hamidbahreini.remember.data.repositories.NoteTypeInfo
import io.github.hamidbahreini.remember.data.repositories.NoteTypeProblem
import io.github.hamidbahreini.remember.data.seed.BuiltInNoteTypes
import io.github.hamidbahreini.remember.ui.screens.notetypes.NoteTypeEditorActions
import io.github.hamidbahreini.remember.ui.screens.notetypes.NoteTypeEditorScreen
import io.github.hamidbahreini.remember.ui.screens.notetypes.NoteTypeEditorUiState
import io.github.hamidbahreini.remember.ui.screens.notetypes.NoteTypesDialog
import io.github.hamidbahreini.remember.ui.screens.notetypes.NoteTypesScreen
import io.github.hamidbahreini.remember.ui.screens.notetypes.NoteTypesUiState
import io.github.hamidbahreini.remember.ui.screens.notetypes.TypeEditorDialog
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A tall screen, so that the whole editor is in one image. The card preview is a stand-in (CardView is a WebView). */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h3200dp-420dpi")
class NoteTypesScreenshotTest(private val variant: ScreenshotVariant) {
    private val builtIn = BuiltInNoteTypes.All.mapIndexed { index, type -> NoteTypeInfo(type.copy(id = index + 1L), notes = if (type.builtInKey == "french-word") 36 else if (type.builtInKey == "cloze") 21 else 0) }
    private val word = BuiltInNoteTypes.All.first { it.builtInKey == "french-word" }
    private val mine = NoteTypeInfo(word.copy(id = 20, name = "French Word (picture) (copy)", builtInKey = null, builtInVersion = 0), notes = 3)
    private val list = NoteTypesUiState(loading = false, types = builtIn + mine)

    private val standIn: @Composable (String, Modifier) -> Unit = { _, modifier ->
        Box(modifier, contentAlignment = Alignment.Center) {
            Text("(card content: checked on the emulator)", color = MaterialTheme.colorScheme.outline)
        }
    }

    private fun types(name: String, dialog: NoteTypesDialog? = null) = captureScreen(name, variant) {
        NoteTypesScreen(state = list, onEdit = {}, onDuplicate = {}, onDelete = {}, onBack = {}, initialDialog = dialog)
    }

    private fun editor(name: String, state: NoteTypeEditorUiState, dialog: TypeEditorDialog? = null) = captureScreen(name, variant) {
        NoteTypeEditorScreen(
            state = state, actions = object : NoteTypeEditorActions {}, mediaDirectory = File("unused"), onPlay = {}, onBack = {},
            initialDialog = dialog, previewArea = standIn,
        )
    }

    private val draft = NoteTypeDraft.of(mine.type)

    @Test
    fun `the list of note types`() = types("types_list")

    @Test
    fun `a built-in type can only be copied`() = types("types_copy", NoteTypesDialog.Copy(builtIn[2]))

    @Test
    fun `a type with notes can't be deleted`() = types("types_delete_used", NoteTypesDialog.Delete(mine))

    @Test
    fun `editing my copy of French Word`() = editor("type_editor", NoteTypeEditorUiState(draft = draft))

    @Test
    fun `what stands in the way of saving`() = editor(
        "type_editor_problems",
        NoteTypeEditorUiState(
            draft = draft.copy(templates = draft.templates.map { if (it.ord == 0) it.copy(front = "{{Nope}}") else it }), changed = true,
            problems = listOf(NoteTypeProblem.FieldHasContent("Meaning", 3), NoteTypeProblem.LayoutHasCards("Picture → Word", 3)),
        ),
    )

    @Test
    fun `adding a field`() = editor("type_editor_add_field", NoteTypeEditorUiState(draft = draft), TypeEditorDialog.AddField)

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun variants(): List<ScreenshotVariant> = ScreenshotVariant.all
    }
}
