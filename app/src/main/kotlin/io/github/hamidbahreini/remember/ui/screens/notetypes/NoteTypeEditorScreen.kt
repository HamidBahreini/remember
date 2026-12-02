package io.github.hamidbahreini.remember.ui.screens.notetypes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.data.entities.FieldDirection
import io.github.hamidbahreini.remember.data.entities.FieldKind
import io.github.hamidbahreini.remember.data.entities.NoteTypeKind
import io.github.hamidbahreini.remember.data.repositories.FieldDraft
import io.github.hamidbahreini.remember.data.repositories.NoteTypeDraft
import io.github.hamidbahreini.remember.data.repositories.NoteTypeProblem
import io.github.hamidbahreini.remember.review.template.CardPage
import io.github.hamidbahreini.remember.review.template.PlayTap
import io.github.hamidbahreini.remember.review.template.TemplateProblem
import io.github.hamidbahreini.remember.ui.components.embedded
import io.github.hamidbahreini.remember.ui.components.CardView
import io.github.hamidbahreini.remember.ui.components.cardColors
import io.github.hamidbahreini.remember.ui.components.inOwnDirection
import io.github.hamidbahreini.remember.ui.components.localizedNumber
import java.io.File
import kotlinx.coroutines.delay

/** What the note type editor can do; its view model does it. Nothing by default (for screenshot tests). */
interface NoteTypeEditorActions {
    fun setName(name: String) {}
    fun setCss(css: String) {}
    fun fieldNameIsFree(name: String, except: Int? = null): Boolean = true
    fun addField(name: String, kind: FieldKind) {}
    fun renameField(index: Int, name: String) {}
    fun setFieldDirection(index: Int, direction: FieldDirection) {}
    fun moveField(index: Int, by: Int) {}
    fun removeField(index: Int) {}
    fun selectLayout(index: Int) {}
    fun showAnswer(show: Boolean) {}
    fun setLayoutName(name: String) {}
    fun setLayoutEnabled(enabled: Boolean) {}
    fun setLayoutFront(front: String) {}
    fun setLayoutBack(back: String) {}
    fun addLayout(name: String) {}
    fun removeLayout() {}
    fun save() {}
    fun savedShown() {}
}

/** The dialog open in the note type editor. */
sealed interface TypeEditorDialog {
    data object AddField : TypeEditorDialog
    data class RenameField(val index: Int) : TypeEditorDialog
    data object Leave : TypeEditorDialog
}

/**
 * Editing one of my own note types (SPEC §5.1): its name, its fields, its card layouts (question and answer
 * side as templates) and its style, with a preview that follows what I type.
 *
 * @param previewArea draws the preview card. The app uses [CardView]; host screenshot tests pass a stand-in.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteTypeEditorScreen(
    state: NoteTypeEditorUiState,
    actions: NoteTypeEditorActions,
    mediaDirectory: File,
    onPlay: (PlayTap) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    initialDialog: TypeEditorDialog? = null,
    previewArea: @Composable (page: String, modifier: Modifier) -> Unit = { page, areaModifier ->
        CardView(page = page, mediaDirectory = mediaDirectory, onPlay = onPlay, modifier = areaModifier)
    },
) {
    var dialog by remember { mutableStateOf(initialDialog) }
    val leave = { if (state.changed) dialog = TypeEditorDialog.Leave else onBack() }
    BackHandler(enabled = state.changed) { dialog = TypeEditorDialog.Leave }

    val snackbar = remember { SnackbarHostState() }
    val savedText = stringResource(R.string.type_saved)
    LaunchedEffect(state.saved) {
        if (state.saved) {
            snackbar.showSnackbar(savedText)
            actions.savedShown()
        }
    }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets.union(WindowInsets.ime),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.type_editor_title)) },
                navigationIcon = {
                    IconButton(onClick = leave) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = { TextButton(onClick = actions::save, enabled = state.changed) { Text(stringResource(R.string.action_save)) } },
            )
        },
    ) { innerPadding ->
        val draft = state.draft ?: return@Scaffold // still loading
        Column(
            modifier = Modifier.fillMaxSize().padding(innerPadding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            for (problem in state.problems) {
                Text(problemText(problem), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            DraftText(draft.name, key = "name", version = state.textVersion, label = stringResource(R.string.type_name), onChange = actions::setName, singleLine = true)

            SectionTitle(stringResource(R.string.type_fields))
            draft.fields.forEachIndexed { index, field ->
                FieldLine(
                    field = field, first = index == 0, last = index == draft.fields.lastIndex,
                    onRename = { dialog = TypeEditorDialog.RenameField(index) },
                    onDirection = { actions.setFieldDirection(index, it) },
                    onMove = { actions.moveField(index, it) },
                    onRemove = { actions.removeField(index) },
                )
            }
            OutlinedButton(onClick = { dialog = TypeEditorDialog.AddField }) { Text(stringResource(R.string.type_field_add)) }

            SectionTitle(stringResource(R.string.type_layouts))
            Layouts(state, draft, actions) { Preview(state, actions, previewArea) }

            SectionTitle(stringResource(R.string.type_css))
            DraftText(draft.css, key = "css", version = state.textVersion, label = stringResource(R.string.type_css), onChange = actions::setCss, code = true)
        }
    }

    when (val open = dialog) {
        null -> Unit
        TypeEditorDialog.AddField -> FieldNameDialog(
            title = stringResource(R.string.type_field_add), start = "", withKind = true, confirm = stringResource(R.string.type_field_add_confirm),
            isFree = { actions.fieldNameIsFree(it) },
            onConfirm = { name, kind -> dialog = null; actions.addField(name, kind) },
            onDismiss = { dialog = null },
        )
        is TypeEditorDialog.RenameField -> FieldNameDialog(
            title = stringResource(R.string.type_field_rename), start = state.draft?.fields?.getOrNull(open.index)?.name.orEmpty(), withKind = false,
            confirm = stringResource(R.string.type_field_rename_confirm),
            isFree = { actions.fieldNameIsFree(it, except = open.index) },
            onConfirm = { name, _ -> dialog = null; actions.renameField(open.index, name) },
            onDismiss = { dialog = null },
        )
        TypeEditorDialog.Leave -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.options_leave_title)) },
            text = { Text(stringResource(R.string.options_leave_body)) },
            confirmButton = { TextButton(onClick = { dialog = null; onBack() }) { Text(stringResource(R.string.options_leave_confirm)) } },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text(stringResource(R.string.options_leave_stay)) } },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

/**
 * A text box whose text lives here while I type (so the cursor never jumps); the view model gets every change.
 * It takes a new [value] from outside only when [key] or [version] changes.
 */
@Composable
private fun DraftText(
    value: String,
    key: Any,
    version: Int,
    label: String,
    onChange: (String) -> Unit,
    singleLine: Boolean = false,
    code: Boolean = false,
) {
    var text by remember(key, version) { mutableStateOf(value) }
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            onChange(it)
        },
        label = { Text(label) },
        singleLine = singleLine,
        // Templates and CSS are code: left to right, in a fixed-width font, never auto-corrected.
        textStyle = if (code) LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr) else LocalTextStyle.current.inOwnDirection,
        keyboardOptions = if (code) KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false) else KeyboardOptions.Default,
        minLines = if (code) 3 else 1,
        modifier = Modifier.fillMaxWidth(),
    )
}

private val FieldKind.label: Int
    get() = when (this) {
        FieldKind.Text -> R.string.type_field_text
        FieldKind.Image -> R.string.type_field_picture
        FieldKind.Audio -> R.string.type_field_recording
    }

private val FieldDirection.label: Int
    get() = when (this) {
        FieldDirection.Ltr -> R.string.type_field_ltr
        FieldDirection.Rtl -> R.string.type_field_rtl
        FieldDirection.Auto -> R.string.type_field_auto
    }

@Composable
private fun FieldLine(
    field: FieldDraft,
    first: Boolean,
    last: Boolean,
    onRename: () -> Unit,
    onDirection: (FieldDirection) -> Unit,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(field.name, style = MaterialTheme.typography.bodyLarge.inOwnDirection)
            Text(
                text = stringResource(field.kind.label) + if (field.kind == FieldKind.Text) " · " + stringResource(field.dir.label) else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.type_field_menu_for, field.name))
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                @Composable
                fun item(label: Int, enabled: Boolean = true, checked: Boolean? = null, action: () -> Unit) = DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    enabled = enabled,
                    leadingIcon = if (checked == null) null else { { if (checked) Icon(Icons.Filled.Check, contentDescription = null) else Box(Modifier.padding(12.dp)) } },
                    onClick = { menuOpen = false; action() },
                )
                item(R.string.type_field_rename) { onRename() }
                item(R.string.type_field_up, enabled = !first) { onMove(-1) }
                item(R.string.type_field_down, enabled = !last) { onMove(1) }
                item(R.string.type_field_remove) { onRemove() }
                if (field.kind == FieldKind.Text) {
                    HorizontalDivider()
                    for (direction in FieldDirection.entries) item(direction.label, checked = field.dir == direction) { onDirection(direction) }
                }
            }
        }
    }
}

/** The layouts as chips, and the chosen one: its preview, its name, whether it makes cards, and its two templates. */
@Composable
private fun Layouts(state: NoteTypeEditorUiState, draft: NoteTypeDraft, actions: NoteTypeEditorActions, preview: @Composable () -> Unit) {
    val newName = stringResource(R.string.type_layout_new_name, localizedNumber(draft.templates.size + 1))
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        draft.templates.forEachIndexed { index, template ->
            FilterChip(selected = index == state.layout, onClick = { actions.selectLayout(index) }, label = { Text(template.name, maxLines = 1) })
        }
        // A gap sentence has one layout: its cards come from the gaps in the text.
        if (draft.kind == NoteTypeKind.Standard) TextButton(onClick = { actions.addLayout(newName) }) { Text(stringResource(R.string.type_layout_add)) }
    }
    val template = draft.templates.getOrNull(state.layout) ?: return
    // The preview comes right under the chips, above the templates it shows.
    preview()
    val key = "layout-${template.ord}"
    DraftText(template.name, key = "$key-name", version = state.textVersion, label = stringResource(R.string.type_layout_name), onChange = actions::setLayoutName, singleLine = true)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.type_layout_enabled), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = template.enabled, onCheckedChange = actions::setLayoutEnabled)
    }
    DraftText(template.front, key = "$key-front", version = state.textVersion, label = stringResource(R.string.type_layout_front), onChange = actions::setLayoutFront, code = true)
    DraftText(template.back, key = "$key-back", version = state.textVersion, label = stringResource(R.string.type_layout_back), onChange = actions::setLayoutBack, code = true)
    Text(stringResource(R.string.type_layout_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (draft.kind == NoteTypeKind.Standard && draft.templates.size > 1) {
        TextButton(onClick = actions::removeLayout) { Text(stringResource(R.string.type_layout_remove), color = MaterialTheme.colorScheme.error) }
    }
}

/** The card of the chosen layout, drawn a moment after I stop typing. */
@Composable
private fun Preview(state: NoteTypeEditorUiState, actions: NoteTypeEditorActions, previewArea: @Composable (page: String, modifier: Modifier) -> Unit) {
    val preview = state.preview() ?: return
    val page = CardPage.build(preview.html, preview.css, cardColors(), preview.ord)
    var shown by remember { mutableStateOf(page) }
    LaunchedEffect(page) {
        delay(300)
        shown = page
    }
    Text(stringResource(R.string.type_preview), style = MaterialTheme.typography.titleSmall)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = !state.showAnswer, onClick = { actions.showAnswer(false) }, label = { Text(stringResource(R.string.editor_preview_question)) })
        FilterChip(selected = state.showAnswer, onClick = { actions.showAnswer(true) }, label = { Text(stringResource(R.string.editor_preview_answer)) })
    }
    OutlinedCard(Modifier.fillMaxWidth()) { previewArea(shown, Modifier.fillMaxWidth().height(260.dp)) }
    for (problem in preview.problems) {
        Text(stringResource(R.string.type_preview_problems, templateProblemText(problem)), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
    Text(stringResource(R.string.type_preview_sample), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Asks for a field's name; for a new field also for what it holds (text, a picture, a recording). */
@Composable
private fun FieldNameDialog(
    title: String,
    start: String,
    withKind: Boolean,
    confirm: String,
    isFree: (String) -> Boolean,
    onConfirm: (String, FieldKind) -> Unit,
    onDismiss: () -> Unit,
) {
    // The old name is selected, so typing replaces it; the keyboard opens at once.
    var field by remember { mutableStateOf(TextFieldValue(start, TextRange(0, start.length))) }
    val name = field.text
    var kind by remember { mutableStateOf(FieldKind.Text) }
    val usable = isFree(name)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = field,
                    onValueChange = { field = it },
                    label = { Text(stringResource(R.string.type_field_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    isError = name.isNotEmpty() && !usable,
                    supportingText = {
                        Text(stringResource(if (name.isNotEmpty() && !usable) R.string.type_field_name_invalid else if (withKind) R.string.type_field_kind else R.string.type_field_rename_help))
                    },
                )
                if (withKind) {
                    for (choice in FieldKind.entries) {
                        Row(
                            modifier = Modifier.fillMaxWidth().selectable(selected = kind == choice, onClick = { kind = choice }),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = kind == choice, onClick = { kind = choice })
                            Text(stringResource(choice.label))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(name, kind) }, enabled = usable) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun problemText(problem: NoteTypeProblem): String = when (problem) {
    NoteTypeProblem.NameEmpty -> stringResource(R.string.type_problem_name_empty)
    NoteTypeProblem.NameTaken -> stringResource(R.string.type_problem_name_taken)
    NoteTypeProblem.NoFields -> stringResource(R.string.type_problem_no_fields)
    NoteTypeProblem.FieldNameEmpty -> stringResource(R.string.type_problem_field_empty)
    is NoteTypeProblem.FieldNameTwice -> stringResource(R.string.type_problem_field_twice, embedded(problem.name))
    is NoteTypeProblem.FieldNameInvalid -> stringResource(R.string.type_problem_field_invalid, embedded(problem.name))
    is NoteTypeProblem.FieldHasContent -> pluralStringResource(R.plurals.type_problem_field_content, problem.notes, localizedNumber(problem.notes), embedded(problem.name))
    NoteTypeProblem.NoLayout -> stringResource(R.string.type_problem_no_layout)
    NoteTypeProblem.LayoutNameEmpty -> stringResource(R.string.type_problem_layout_name)
    is NoteTypeProblem.LayoutHasCards -> pluralStringResource(R.plurals.type_problem_layout_cards, problem.cards, localizedNumber(problem.cards), embedded(problem.name))
    NoteTypeProblem.NoGapField -> stringResource(R.string.type_problem_no_gap_field)
}

@Composable
private fun templateProblemText(problem: TemplateProblem): String = when (problem) {
    is TemplateProblem.UnknownField -> stringResource(R.string.template_problem_unknown_field, embedded(problem.placeholder))
    is TemplateProblem.SectionNotClosed -> stringResource(R.string.template_problem_not_closed, embedded(problem.opening), embedded(problem.closing))
    is TemplateProblem.NothingToClose -> stringResource(R.string.template_problem_nothing_to_close, embedded(problem.closing))
}
