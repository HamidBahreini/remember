package io.github.hamidbahreini.remember.ui.screens.review

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File

/** The review screen connected to its data. */
@Composable
fun ReviewDestination(
    mediaDirectory: File,
    onEditNote: (noteId: Long) -> Unit,
    onAskAi: (noteId: Long) -> Unit,
    onBack: () -> Unit,
    viewModel: ReviewViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.startAttempt() else viewModel.attemptProblem(AttemptProblem.MicrophoneDenied)
    }
    LifecycleResumeEffect(viewModel) {
        viewModel.recheckVoice()
        viewModel.refreshCard() // back from the note editor
        viewModel.setVisible(true) // a countdown to the next learning card goes on, or its card is shown
        onPauseOrDispose { viewModel.setVisible(false) }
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
        onStartAttempt = {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                viewModel.startAttempt()
            } else {
                microphone.launch(Manifest.permission.RECORD_AUDIO)
            }
        },
        onStopAttempt = viewModel::stopAttempt,
        onReplayBoth = viewModel::replayBoth,
        onAttemptProblemShown = viewModel::attemptProblemShown,
        onOpenAppSettings = {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        },
        onEditNote = onEditNote,
        onAskAi = onAskAi,
        onPlay = viewModel::play,
        onBack = onBack,
    )
}
