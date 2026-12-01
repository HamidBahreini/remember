package io.github.hamidbahreini.remember.ui.screens.review

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File

/** The review screen connected to its data. */
@Composable
fun ReviewDestination(mediaDirectory: File, onEditNote: (noteId: Long) -> Unit, onBack: () -> Unit, viewModel: ReviewViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.recheckVoice()
        viewModel.refreshCard() // back from the note editor
        onPauseOrDispose { }
    }
    ReviewScreen(
        state = state,
        mediaDirectory = mediaDirectory,
        onShowAnswer = viewModel::showAnswer,
        onAnswer = viewModel::answer,
        onUndo = viewModel::undo,
        onReplay = { viewModel.replay() },
        onReplaySlowly = { viewModel.replay(slow = true) },
        onBury = viewModel::bury,
        onSuspend = viewModel::suspendCard,
        onFlag = viewModel::setFlag,
        onEditNote = onEditNote,
        onPlay = viewModel::play,
        onBack = onBack,
    )
}
