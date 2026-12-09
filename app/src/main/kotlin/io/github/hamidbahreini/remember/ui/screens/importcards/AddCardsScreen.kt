package io.github.hamidbahreini.remember.ui.screens.importcards

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.data.interop.CardImportPrompts
import io.github.hamidbahreini.remember.data.interop.CardImportType
import io.github.hamidbahreini.remember.data.interop.CardTextParser
import io.github.hamidbahreini.remember.data.interop.ImportPreview
import io.github.hamidbahreini.remember.data.interop.ImportWarning
import io.github.hamidbahreini.remember.data.interop.LineProblem
import io.github.hamidbahreini.remember.data.interop.ParsedNote
import io.github.hamidbahreini.remember.data.interop.SkippedNote
import io.github.hamidbahreini.remember.ui.components.inOwnDirection

/**
 * "Add cards from text" (SPEC §9.2): the card type, the prompt for the Gemini app, the pasted answer and what it would
 * add, then the batch with Undo.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddCardsScreen(
    state: AddCardsUiState,
    actions: AddCardsActions,
    onBack: () -> Unit,
    onCopyPrompt: () -> Unit,
    onPaste: () -> Unit,
    onOpenFile: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val preview = state.preview
    val list = rememberLazyListState()
    // "Added" and "Removed" are at the top, where the list may be far from after a long preview.
    LaunchedEffect(state.added, state.removed) {
        if (state.added != null || state.removed != null) list.animateScrollToItem(0)
    }
    Scaffold(
        modifier = modifier,
        // The answer field is near the end: the list makes room for the keyboard, so the field stays in sight.
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets.union(WindowInsets.ime),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.add_cards_title), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (state.deckTitle.isNotEmpty()) {
                            Text(
                                state.deckTitle,
                                style = MaterialTheme.typography.bodyMedium.inOwnDirection,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
        bottomBar = {
            if (preview != null && preview.notes.isNotEmpty() && state.added == null) {
                Surface(tonalElevation = 3.dp) {
                    Button(
                        onClick = actions::add,
                        enabled = !state.adding,
                        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Text(pluralStringResource(R.plurals.add_cards_add, preview.notes.size, preview.notes.size))
                    }
                }
            }
        },
    ) { innerPadding ->
        // Padding, not content padding: the list ends above the keyboard, so a focused field can be scrolled into sight.
        LazyColumn(modifier = Modifier.fillMaxSize().padding(innerPadding), state = list) {
            state.added?.let { batch ->
                item {
                    Added(batch.noteIds.size, state.deckTitle, batch.tag, onUndo = actions::undo, onDone = onBack)
                }
            }
            state.removed?.let { count ->
                item { Line(pluralStringResource(R.plurals.add_cards_removed, count, count)) }
            }

            item { StepTitle(stringResource(R.string.add_cards_step_type)) }
            items(state.types) { type -> TypeRow(type, selected = type == state.type, onSelect = { actions.chooseType(type) }) }

            item { StepTitle(stringResource(R.string.add_cards_step_ask)) }
            item { Ask(state, actions, onCopyPrompt) }

            item { StepTitle(stringResource(R.string.add_cards_step_paste)) }
            item { Paste(state, actions, onPaste, onOpenFile) }

            if (preview != null) previewItems(preview)
            item { Spacer(Modifier.size(24.dp)) }
        }
    }
}

private fun LazyListScope.previewItems(preview: ImportPreview) {
    if (preview.isPrompt) {
        item { Line(stringResource(R.string.add_cards_pasted_prompt), MaterialTheme.colorScheme.error) }
        return
    }
    if (preview.empty) {
        item { Line(stringResource(R.string.add_cards_nothing_found), MaterialTheme.colorScheme.error) }
        return
    }
    item {
        HorizontalDivider(Modifier.padding(top = 16.dp))
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                pluralStringResource(R.plurals.add_cards_to_add, preview.notes.size, preview.notes.size),
                style = MaterialTheme.typography.titleMedium,
            )
            if (preview.skipped.isNotEmpty()) {
                Text(pluralStringResource(R.plurals.add_cards_left_out, preview.skipped.size, preview.skipped.size), style = MaterialTheme.typography.bodyMedium)
            }
            if (preview.problems.isNotEmpty()) {
                Text(
                    pluralStringResource(R.plurals.add_cards_not_read, preview.problems.size, preview.problems.size),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
    items(preview.problems) { Line(problemText(it), MaterialTheme.colorScheme.error) }
    items(preview.warnings) { Line(warningText(it), MaterialTheme.colorScheme.tertiary) }
    items(preview.skipped) { Line(skippedText(it), MaterialTheme.colorScheme.onSurfaceVariant) }
    if (preview.notes.isNotEmpty()) {
        item { StepTitle(stringResource(R.string.add_cards_section_to_add)) }
        items(preview.notes) { NoteRow(it, preview.type) }
    }
}

@Composable
private fun StepTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp),
    )
}

@Composable
private fun Line(text: String, color: Color = Color.Unspecified) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = color,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp),
    )
}

@Composable
private fun TypeRow(type: CardImportType, selected: Boolean, onSelect: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(role = Role.RadioButton, onClick = onSelect).padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(horizontal = 12.dp))
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(stringResource(typeName(type)), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(typeDescription(type)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Ask(state: AddCardsUiState, actions: AddCardsActions, onCopyPrompt: () -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = state.topic,
                onValueChange = actions::setTopic,
                label = { Text(stringResource(R.string.add_cards_topic)) },
                placeholder = { Text(stringResource(R.string.add_cards_topic_example)) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.inOwnDirection,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = state.count,
                onValueChange = actions::setCount,
                label = { Text(stringResource(R.string.add_cards_count)) },
                placeholder = { Text(CardImportPrompts.DefaultCount.toString()) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(96.dp),
            )
        }
        FilledTonalButton(onClick = onCopyPrompt) { Text(stringResource(R.string.add_cards_copy_prompt)) }
        Text(
            stringResource(if (state.promptCopied) R.string.add_cards_prompt_copied else R.string.add_cards_ask_help),
            style = MaterialTheme.typography.bodyMedium,
            color = if (state.promptCopied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Paste(state: AddCardsUiState, actions: AddCardsActions, onPaste: () -> Unit, onOpenFile: () -> Unit) {
    // The field is near the end of the list: while I type in it, it stays above the keyboard as that opens.
    val inSight = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    val keyboard = WindowInsets.ime.getBottom(LocalDensity.current)
    LaunchedEffect(focused, keyboard) {
        if (focused && keyboard > 0) inSight.bringIntoView()
    }
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onPaste) { Text(stringResource(R.string.add_cards_paste)) }
            OutlinedButton(onClick = onOpenFile) { Text(stringResource(R.string.add_cards_open_file)) }
            if (state.text.isNotEmpty()) TextButton(onClick = { actions.setText("") }) { Text(stringResource(R.string.add_cards_clear)) }
        }
        when {
            state.clipboardEmpty -> Text(stringResource(R.string.add_cards_clipboard_empty), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            state.fileProblem == FileProblem.TooBig -> Text(stringResource(R.string.add_cards_file_too_big), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            state.fileProblem == FileProblem.Unreadable -> Text(stringResource(R.string.add_cards_file_unreadable), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        OutlinedTextField(
            value = state.text,
            onValueChange = actions::setText,
            label = { Text(stringResource(R.string.add_cards_answer)) },
            minLines = 3,
            maxLines = 8,
            // French and English lines: the keyboard is asked not to correct or capitalize them.
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
            // Cards are written left to right; a line without letters (a code block's ```) stays so on a Persian screen.
            textStyle = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.ContentOrLtr),
            modifier = Modifier.fillMaxWidth().bringIntoViewRequester(inSight).onFocusChanged { focused = it.isFocused },
        )
    }
}

@Composable
private fun NoteRow(note: ParsedNote, type: CardImportType) {
    val (first, second) = summary(note, type)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(first, style = MaterialTheme.typography.bodyLarge.inOwnDirection, fontWeight = FontWeight.Medium)
        if (second.isNotEmpty()) {
            Text(second, style = MaterialTheme.typography.bodyMedium.inOwnDirection, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Added(count: Int, deck: String, tag: String, onUndo: () -> Unit, onDone: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth().padding(16.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(pluralStringResource(R.plurals.add_cards_added, count, count, isolated(deck), isolated(tag)), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.add_cards_added_later), style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.align(Alignment.End)) {
                TextButton(onClick = onUndo) { Text(stringResource(R.string.add_cards_undo)) }
                Button(onClick = onDone) { Text(stringResource(R.string.add_cards_done)) }
            }
        }
    }
}

/** What the list shows of a note: its first field, and the most telling other fields. */
private fun summary(note: ParsedNote, type: CardImportType): Pair<String, String> {
    fun field(name: String) = CardTextParser.plain(note.fields[name].orEmpty())
    return when (type) {
        CardImportType.FrenchWord -> field("Word") to listOf(field("Gender"), field("Meaning")).filter { it.isNotEmpty() }.joinToString(" · ")
        CardImportType.Cloze -> Gaps.replace(field("Text")) { "[${it.groupValues[1]}]" } to field("Meaning")
        CardImportType.Phrase -> field("Phrase") to field("Situation")
        CardImportType.Basic, CardImportType.BasicReverse -> field("Front") to field("Back")
    }
}

private val Gaps = Regex("""\{\{c\d+::(.*?)(?:::[^}]*)?\}\}""")

/** A name or tag inside a sentence of either direction keeps its own direction. */
private fun isolated(text: String) = "\u2068$text\u2069"

@Composable
private fun problemText(problem: LineProblem): String = when (problem) {
    is LineProblem.ColumnCount -> pluralStringResource(R.plurals.add_cards_problem_columns, problem.found, problem.line, problem.found, problem.expected)
    is LineProblem.EmptyField -> stringResource(R.string.add_cards_problem_empty, problem.line, isolated(problem.field))
    is LineProblem.NoGap -> stringResource(R.string.add_cards_problem_no_gap, problem.line)
    is LineProblem.MissingColumn -> stringResource(R.string.add_cards_problem_missing_column, isolated(problem.field))
}

@Composable
private fun warningText(warning: ImportWarning): String = when (warning) {
    is ImportWarning.UnusedColumn -> stringResource(R.string.add_cards_warning_unused, isolated(warning.name))
    is ImportWarning.NoGender -> stringResource(R.string.add_cards_warning_no_gender, warning.line, isolated(warning.word))
}

@Composable
private fun skippedText(skipped: SkippedNote): String = when (skipped) {
    is SkippedNote.InMyCards -> stringResource(R.string.add_cards_skipped_in_cards, skipped.line, isolated(skipped.first), isolated(skipped.deck))
    is SkippedNote.Repeated -> stringResource(R.string.add_cards_skipped_repeated, skipped.line, isolated(skipped.first), skipped.firstLine)
}

private fun typeName(type: CardImportType) = when (type) {
    CardImportType.FrenchWord -> R.string.add_cards_type_word
    CardImportType.Cloze -> R.string.add_cards_type_cloze
    CardImportType.Phrase -> R.string.add_cards_type_phrase
    CardImportType.Basic -> R.string.add_cards_type_basic
    CardImportType.BasicReverse -> R.string.add_cards_type_basic_reverse
}

private fun typeDescription(type: CardImportType) = when (type) {
    CardImportType.FrenchWord -> R.string.add_cards_type_word_about
    CardImportType.Cloze -> R.string.add_cards_type_cloze_about
    CardImportType.Phrase -> R.string.add_cards_type_phrase_about
    CardImportType.Basic -> R.string.add_cards_type_basic_about
    CardImportType.BasicReverse -> R.string.add_cards_type_basic_reverse_about
}
