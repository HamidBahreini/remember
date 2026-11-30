package io.github.hamidbahreini.remember.ui.screens.deck

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File

/** The deck introduction connected to its data. */
@Composable
fun DeckIntroDestination(mediaDirectory: File, onStudy: () -> Unit, onBack: () -> Unit, viewModel: DeckIntroViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose { }
    }
    DeckIntroScreen(state = state, mediaDirectory = mediaDirectory, onPlay = viewModel::play, onStudy = onStudy, onBack = onBack)
}
