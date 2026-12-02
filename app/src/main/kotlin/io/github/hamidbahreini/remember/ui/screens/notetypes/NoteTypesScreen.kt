package io.github.hamidbahreini.remember.ui.screens.notetypes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.hamidbahreini.remember.ui.components.embedded
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.data.repositories.NoteTypeInfo
import io.github.hamidbahreini.remember.ui.components.inOwnDirection
import io.github.hamidbahreini.remember.ui.components.localizedNumber

/** The dialog open on the list of note types. */
sealed interface NoteTypesDialog {
    /** A built-in type was tapped: it can only be copied. */
    data class Copy(val info: NoteTypeInfo) : NoteTypesDialog
    data class Delete(val info: NoteTypeInfo) : NoteTypesDialog
}

/**
 * The note types (SPEC §5.1). The ones that come with the app can't be changed, only copied; a copy is my own
 * type, which I can edit, and delete while no note uses it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteTypesScreen(
    state: NoteTypesUiState,
    onEdit: (Long) -> Unit,
    onDuplicate: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    initialDialog: NoteTypesDialog? = null,
) {
    var dialog by remember { mutableStateOf(initialDialog) }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.types_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(Modifier.fillMaxSize().padding(innerPadding)) {
            items(state.types, key = { it.type.id }) { info ->
                TypeLine(
                    info = info,
                    onOpen = { if (info.type.builtInKey == null) onEdit(info.type.id) else dialog = NoteTypesDialog.Copy(info) },
                    onEdit = { onEdit(info.type.id) },
                    onDuplicate = { onDuplicate(info.type.id) },
                    onDelete = { dialog = NoteTypesDialog.Delete(info) },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }

    when (val open = dialog) {
        null -> Unit
        is NoteTypesDialog.Copy -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.types_copy_title)) },
            text = { Text(stringResource(R.string.types_copy_body)) },
            confirmButton = {
                TextButton(onClick = { dialog = null; onDuplicate(open.info.type.id) }) { Text(stringResource(R.string.types_duplicate)) }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
        is NoteTypesDialog.Delete -> {
            val used = open.info.notes
            AlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text(stringResource(if (used == 0) R.string.types_delete_title else R.string.types_delete_blocked_title, embedded(open.info.type.name))) },
                text = {
                    Text(if (used == 0) stringResource(R.string.types_delete_body) else pluralStringResource(R.plurals.types_delete_used, used, localizedNumber(used)))
                },
                confirmButton = {
                    if (used == 0) {
                        TextButton(onClick = { dialog = null; onDelete(open.info.type.id) }) {
                            Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                        }
                    }
                },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text(stringResource(if (used == 0) R.string.action_cancel else R.string.action_ok)) } },
            )
        }
    }
}

@Composable
private fun TypeLine(info: NoteTypeInfo, onOpen: () -> Unit, onEdit: () -> Unit, onDuplicate: () -> Unit, onDelete: () -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    val mine = info.type.builtInKey == null
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(info.type.name, style = MaterialTheme.typography.titleMedium.inOwnDirection)
            Text(
                text = stringResource(if (mine) R.string.types_mine else R.string.types_built_in) + " · " +
                    pluralStringResource(R.plurals.types_notes, info.notes, localizedNumber(info.notes)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.types_menu_for, info.type.name))
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                if (mine) DropdownMenuItem(text = { Text(stringResource(R.string.types_edit)) }, onClick = { menuOpen = false; onEdit() })
                DropdownMenuItem(text = { Text(stringResource(R.string.types_duplicate)) }, onClick = { menuOpen = false; onDuplicate() })
                if (mine) DropdownMenuItem(text = { Text(stringResource(R.string.types_delete)) }, onClick = { menuOpen = false; onDelete() })
            }
        }
    }
}
