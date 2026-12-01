package io.github.hamidbahreini.remember.ui.screens.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** The Browse screen connected to its data. */
@Composable
fun BrowseDestination(
    onOpenNote: (noteId: Long) -> Unit,
    onBack: () -> Unit,
    viewModel: BrowseViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    BrowseScreen(state = state, actions = viewModel, onOpenNote = onOpenNote, onBack = onBack)
}
