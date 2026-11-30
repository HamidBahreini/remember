package io.github.hamidbahreini.remember.ui.screens.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File

/** The note editor connected to its data. It closes after an edited note is saved. */
@Composable
fun NoteEditorDestination(mediaDirectory: File, onDone: () -> Unit, viewModel: NoteEditorViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.saved) { if (state.saved) onDone() }
    NoteEditorScreen(
        state = state,
        mediaDirectory = mediaDirectory,
        onSelectNoteType = viewModel::selectNoteType,
        onSelectDeck = viewModel::selectDeck,
        onFieldChange = viewModel::setField,
        onTagsChange = viewModel::setTags,
        onSave = viewModel::save,
        onOpenHistory = viewModel::openHistory,
        onCloseHistory = viewModel::closeHistory,
        onUseVersion = viewModel::useVersion,
        onAddedShown = viewModel::addedShown,
        onRestoredShown = viewModel::restoredShown,
        onPlay = viewModel::play,
        onBack = onDone,
    )
}
