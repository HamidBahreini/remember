package io.github.hamidbahreini.remember.ui.screens.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.hamidbahreini.remember.ui.components.embedded
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.data.db.StarterPreset
import io.github.hamidbahreini.remember.data.entities.DeckConfigEntity
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.repositories.DeckDeletion
import io.github.hamidbahreini.remember.srs.NewCardOrder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.launch

/** "15 new cards a day, in the order added": the one-line description of a preset. */
@Composable
fun presetSummary(preset: DeckConfigEntity): String = stringResource(
    R.string.preset_summary,
    pluralStringResource(R.plurals.preset_new_per_day, preset.newPerDay, preset.newPerDay),
    stringResource(if (preset.newCardOrder == NewCardOrder.Added) R.string.preset_order_added else R.string.preset_order_random),
)

@Composable
private fun DeckNameProblem.message(): String = stringResource(
    when (this) {
        DeckNameProblem.Empty -> R.string.deck_name_empty
        DeckNameProblem.HasSeparator -> R.string.deck_name_has_separator
        DeckNameProblem.Taken -> R.string.deck_name_taken
    },
)

@Composable
private fun DeckNameField(name: String, onNameChange: (String) -> Unit, problem: DeckNameProblem?) {
    OutlinedTextField(
        value = name,
        onValueChange = onNameChange,
        label = { Text(stringResource(R.string.deck_name_label)) },
        singleLine = true,
        isError = problem != null,
        supportingText = problem?.message()?.let { text -> { Text(text) } },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * Asks for the name, the language and the study preset of a new deck.
 *
 * @param parent the deck the new one is created in, or null for a top-level deck
 * @param onCreate creates the deck; returns null if it worked, else what is wrong with the name
 */
@Composable
fun CreateDeckDialog(
    parent: DeckRow?,
    presets: List<DeckConfigEntity>,
    onCreate: suspend (name: String, language: DeckLanguage, presetId: Long) -> DeckNameProblem?,
    onDismiss: () -> Unit,
    initialProblem: DeckNameProblem? = null,
) {
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("") }
    var problem by remember { mutableStateOf(initialProblem) }
    // A sub-deck starts with the language and the preset of the deck it sits in.
    var language by rememberSaveable { mutableStateOf(parent?.language ?: DeckLanguage.French) }
    var presetId by rememberSaveable { mutableStateOf(parent?.presetId ?: defaultPreset(language, presets)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.deck_create_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (parent != null) {
                    Text(stringResource(R.string.deck_create_inside, embedded(parent.name.replace("::", " › "))))
                }
                DeckNameField(name = name, onNameChange = { name = it; problem = null }, problem = problem)
                Text(stringResource(R.string.deck_language_label), style = MaterialTheme.typography.labelLarge)
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    DeckLanguage.entries.forEachIndexed { index, choice ->
                        SegmentedButton(
                            selected = choice == language,
                            onClick = {
                                language = choice
                                // Picking a language also picks its ready-made preset; I can still choose another one below.
                                defaultPreset(choice, presets)?.let { presetId = it }
                            },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = DeckLanguage.entries.size),
                            icon = {},
                        ) { Text(stringResource(choice.labelRes), maxLines = 1) }
                    }
                }
                Text(stringResource(R.string.deck_preset_label), style = MaterialTheme.typography.labelLarge)
                Column(modifier = Modifier.selectableGroup()) {
                    for (preset in presets) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(selected = preset.id == presetId, role = Role.RadioButton, onClick = { presetId = preset.id })
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = preset.id == presetId, onClick = null)
                            Column(modifier = Modifier.padding(start = 12.dp)) {
                                Text(preset.name, style = MaterialTheme.typography.bodyLarge)
                                Text(presetSummary(preset), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = presetId != null,
                onClick = { scope.launch { problem = onCreate(name, language, presetId!!); if (problem == null) onDismiss() } },
            ) { Text(stringResource(R.string.action_create)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** The ready-made preset for a language ("Français" for French), or else the first preset there is. */
private fun defaultPreset(language: DeckLanguage, presets: List<DeckConfigEntity>): Long? {
    val starter = StarterPreset.entries.firstOrNull { it.language == language }
    return (presets.firstOrNull { it.name == starter?.presetName } ?: presets.firstOrNull())?.id
}

val DeckLanguage.labelRes: Int
    get() = when (this) {
        DeckLanguage.French -> R.string.deck_language_french
        DeckLanguage.English -> R.string.deck_language_english
        DeckLanguage.Other -> R.string.deck_language_other
    }

/** @param onRename renames the deck; returns null if it worked, else what is wrong with the name */
@Composable
fun RenameDeckDialog(deck: DeckRow, onRename: suspend (name: String) -> DeckNameProblem?, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf(deck.title) }
    var problem by remember { mutableStateOf<DeckNameProblem?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.deck_rename_title)) },
        text = { DeckNameField(name = name, onNameChange = { name = it; problem = null }, problem = problem) },
        confirmButton = {
            TextButton(onClick = { scope.launch { problem = onRename(name); if (problem == null) onDismiss() } }) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/**
 * Asks before an empty deck is deleted. A deck that holds cards can't be deleted yet (until backups
 * exist, Phase 2); the dialog then says so and what to do first.
 */
@Composable
fun DeleteDeckDialog(deck: DeckRow, contents: DeckDeletion, onDelete: () -> Unit, onDismiss: () -> Unit) {
    if (contents.cards > 0) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.deck_delete_blocked_title, embedded(deck.title))) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(pluralStringResource(R.plurals.deck_delete_blocked_cards, contents.cards, contents.cards))
                    Text(stringResource(R.string.deck_delete_blocked_why))
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_ok)) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.deck_delete_title, embedded(deck.title))) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.deck_delete_empty))
                if (contents.subDecks > 0) {
                    Text(pluralStringResource(R.plurals.deck_delete_sub_decks, contents.subDecks, contents.subDecks))
                    Text(stringResource(R.string.deck_delete_no_undo), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDelete, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Text(stringResource(R.string.action_delete))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/**
 * Picks my exam date.
 *
 * @param current the date that is set now, or null
 * @param onPick called with the chosen date, or with null for "Remove date"
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamDateDialog(current: LocalDate?, today: LocalDate, onPick: (LocalDate?) -> Unit, onDismiss: () -> Unit) {
    // The picker counts in milliseconds of UTC days.
    fun LocalDate.toPickerMillis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val picker = rememberDatePickerState(
        initialSelectedDateMillis = current?.toPickerMillis(),
        initialDisplayedMonthMillis = (current ?: today).toPickerMillis(),
        yearRange = minOf(today.year, current?.year ?: today.year)..today.year + 10,
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = picker.selectedDateMillis != null,
                onClick = { picker.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) } },
            ) { Text(stringResource(R.string.action_ok)) }
        },
        dismissButton = {
            Row {
                if (current != null) {
                    TextButton(onClick = { onPick(null) }) { Text(stringResource(R.string.exam_remove)) }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    ) {
        DatePicker(
            state = picker,
            title = { Text(stringResource(R.string.exam_picker_title), modifier = Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp)) },
        )
    }
}
