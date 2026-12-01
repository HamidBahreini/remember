package io.github.hamidbahreini.remember.ui.screens.notetypes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File

/** The list of note types connected to its data. A new copy opens in the editor at once. */
@Composable
fun NoteTypesDestination(onEdit: (typeId: Long) -> Unit, onBack: () -> Unit, viewModel: NoteTypesViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.copied) {
        state.copied?.let { id ->
            viewModel.copyOpened()
            onEdit(id)
        }
    }
    NoteTypesScreen(state = state, onEdit = onEdit, onDuplicate = viewModel::duplicate, onDelete = viewModel::delete, onBack = onBack)
}

/** The note type editor connected to its data. */
@Composable
fun NoteTypeEditorDestination(mediaDirectory: File, onBack: () -> Unit, viewModel: NoteTypeEditorViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    NoteTypeEditorScreen(state = state, actions = viewModel, mediaDirectory = mediaDirectory, onPlay = viewModel::play, onBack = onBack)
}
