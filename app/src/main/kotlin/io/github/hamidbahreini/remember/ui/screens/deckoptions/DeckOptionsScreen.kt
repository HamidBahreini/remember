package io.github.hamidbahreini.remember.ui.screens.deckoptions

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hamidbahreini.remember.ui.components.embedded
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.ui.components.inOwnDirection
import io.github.hamidbahreini.remember.ui.screens.home.presetSummary
import io.github.hamidbahreini.remember.srs.NewCardOrder

/**
 * The study options of a deck: which preset it uses, and the values of that preset.
 * Nothing is stored until I tap one of the Save buttons.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeckOptionsScreen(
    state: DeckOptionsUiState,
    onSelectPreset: (Long) -> Unit,
    onEdit: ((PresetForm) -> PresetForm) -> Unit,
    onSave: () -> Unit,
    onSaveOnlyForThisDeck: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var askBeforeLeaving by remember { mutableStateOf(false) }
    val leave = { if (state.changed) askBeforeLeaving = true else onBack() }
    BackHandler(enabled = state.changed) { askBeforeLeaving = true }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.options_title), maxLines = 1)
                        Text(state.deckTitle, style = MaterialTheme.typography.bodyMedium.inOwnDirection, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = leave) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { innerPadding ->
        val form = state.form ?: return@Scaffold // still loading
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            PresetPicker(state, onSelectPreset)
            Text(
                text = if (state.sharedWith.isEmpty()) {
                    stringResource(R.string.options_not_shared)
                } else {
                    stringResource(R.string.options_shared, state.sharedWith.map { stringResource(R.string.quoted_name, embedded(it)) }.joinToString(stringResource(R.string.list_separator)))
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            SectionTitle(R.string.options_section_daily)
            NumberField(R.string.options_new_per_day, form.newPerDay, PresetField.NewPerDay in state.wrongFields, R.string.options_error_cards_per_day) { value ->
                onEdit { it.copy(newPerDay = value) }
            }
            NumberField(R.string.options_reviews_per_day, form.reviewsPerDay, PresetField.ReviewsPerDay in state.wrongFields, R.string.options_error_cards_per_day) { value ->
                onEdit { it.copy(reviewsPerDay = value) }
            }
            Column(modifier = Modifier.selectableGroup()) {
                Text(stringResource(R.string.options_order_label), style = MaterialTheme.typography.bodyLarge)
                for ((order, label) in listOf(NewCardOrder.Added to R.string.options_order_added, NewCardOrder.Random to R.string.options_order_random)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = form.newCardOrder == order, role = Role.RadioButton) { onEdit { it.copy(newCardOrder = order) } }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = form.newCardOrder == order, onClick = null)
                        Text(stringResource(label), modifier = Modifier.padding(start = 12.dp))
                    }
                }
            }
            SwitchLine(R.string.options_mix_sub_decks, R.string.options_mix_sub_decks_help, form.mixSubDecks) { value -> onEdit { it.copy(mixSubDecks = value) } }

            HorizontalDivider()
            SectionTitle(R.string.options_section_advanced)
            Text(
                text = stringResource(R.string.options_advanced_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            NumberField(
                R.string.options_retention, form.retentionPercent, PresetField.Retention in state.wrongFields, R.string.options_error_retention,
                help = R.string.options_retention_help, keyboard = KeyboardType.Decimal,
            ) { value -> onEdit { it.copy(retentionPercent = value) } }
            NumberField(
                R.string.options_learning_steps, form.learningSteps, PresetField.LearningSteps in state.wrongFields, R.string.options_error_steps,
                help = R.string.options_learning_steps_help, keyboard = KeyboardType.Ascii,
            ) { value -> onEdit { it.copy(learningSteps = value) } }
            NumberField(
                R.string.options_relearning_steps, form.relearningSteps, PresetField.RelearningSteps in state.wrongFields, R.string.options_error_steps,
                help = R.string.options_relearning_steps_help, keyboard = KeyboardType.Ascii,
            ) { value -> onEdit { it.copy(relearningSteps = value) } }
            NumberField(R.string.options_max_interval, form.maxIntervalDays, PresetField.MaxInterval in state.wrongFields, R.string.options_error_max_interval) { value ->
                onEdit { it.copy(maxIntervalDays = value) }
            }
            SwitchLine(R.string.options_bury_siblings, R.string.options_bury_siblings_help, form.burySiblings) { value -> onEdit { it.copy(burySiblings = value) } }
            NumberField(R.string.options_leech_threshold, form.leechThreshold, PresetField.LeechThreshold in state.wrongFields, R.string.options_error_leech_threshold) { value ->
                onEdit { it.copy(leechThreshold = value) }
            }
            SwitchLine(R.string.options_leech_suspend, R.string.options_leech_suspend_help, form.leechSuspend) { value -> onEdit { it.copy(leechSuspend = value) } }
            SwitchLine(R.string.options_fuzz, R.string.options_fuzz_help, form.fuzz) { value -> onEdit { it.copy(fuzz = value) } }

            HorizontalDivider()
            val nameWrong = PresetField.Name in state.wrongFields
            OutlinedTextField(
                value = form.name,
                onValueChange = { value -> onEdit { it.copy(name = value) } },
                label = { Text(stringResource(R.string.options_preset_name)) },
                singleLine = true,
                isError = nameWrong || state.nameTaken,
                supportingText = when {
                    nameWrong -> ({ Text(stringResource(R.string.options_error_name_empty)) })
                    state.nameTaken -> ({ Text(stringResource(R.string.options_error_name_taken)) })
                    else -> null
                },
                modifier = Modifier.fillMaxWidth(),
            )

            if (state.wrongFields.isNotEmpty() || state.nameTaken) {
                Text(stringResource(R.string.options_fix_errors), color = MaterialTheme.colorScheme.error)
            }
            Button(onClick = onSave, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(if (state.sharedWith.isEmpty()) R.string.action_save else R.string.options_save_shared))
            }
            if (state.sharedWith.isNotEmpty()) {
                OutlinedButton(onClick = onSaveOnlyForThisDeck, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.options_save_only_this_deck))
                }
            }
        }
    }

    if (askBeforeLeaving) {
        AlertDialog(
            onDismissRequest = { askBeforeLeaving = false },
            title = { Text(stringResource(R.string.options_leave_title)) },
            text = { Text(stringResource(R.string.options_leave_body)) },
            confirmButton = {
                TextButton(onClick = { askBeforeLeaving = false; onBack() }) { Text(stringResource(R.string.options_leave_confirm)) }
            },
            dismissButton = { TextButton(onClick = { askBeforeLeaving = false }) { Text(stringResource(R.string.options_leave_stay)) } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PresetPicker(state: DeckOptionsUiState, onSelectPreset: (Long) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val selected = state.presets.firstOrNull { it.id == state.presetId }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }) {
        OutlinedTextField(
            value = selected?.name.orEmpty(),
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(stringResource(R.string.options_preset_label)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (preset in state.presets) {
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(preset.name)
                            Text(presetSummary(preset), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    onClick = {
                        open = false
                        onSelectPreset(preset.id)
                    },
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(text: Int) {
    Text(stringResource(text), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

/** A text field for a number or for steps. Below it: the error if the value is wrong, otherwise the help text. */
@Composable
private fun NumberField(
    label: Int,
    value: String,
    wrong: Boolean,
    error: Int,
    help: Int? = null,
    keyboard: KeyboardType = KeyboardType.Number,
    onChange: (String) -> Unit,
) {
    val below = if (wrong) error else help
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        singleLine = true,
        isError = wrong,
        supportingText = below?.let { text -> { Text(stringResource(text)) } },
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun SwitchLine(label: Int, help: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
            Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(help), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
