package io.github.hamidbahreini.remember.ui.screens.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hamidbahreini.remember.AppRestart
import kotlinx.coroutines.delay

/** The backup screen connected to its data and to the system file picker. */
@Composable
fun BackupDestination(onBack: () -> Unit, viewModel: BackupViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val create = rememberLauncherForActivityResult(CreateBackupFile()) { uri -> uri?.let(viewModel::backUpTo) }
    // A zip is often typed as "octet-stream" by the place it lies in (a USB stick, a cloud app).
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::check) }
    // Google's own screen for Drive: which account, and whether I allow the app to use it.
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        viewModel.finishConnectDrive(result.resultCode, result.data)
    }
    val chooseFile = { open.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }
    BackupScreen(
        state = state,
        actions = viewModel,
        onBackUp = { create.launch(viewModel.suggestedName()) },
        onChooseFile = chooseFile,
        onBack = onBack,
    )
    // Opened from Home's offer to restore from a file: the file picker at once.
    LaunchedEffect(Unit) { if (viewModel.takeRestoreFromFileRequest()) chooseFile() }
    LaunchedEffect(state.driveConsent) {
        state.driveConsent?.let { pending ->
            viewModel.driveConsentShown()
            consent.launch(IntentSenderRequest.Builder(pending).build())
        }
    }
    LaunchedEffect(state.restarting) {
        if (state.restarting) {
            delay(1_500) // long enough to read "The app restarts"
            AppRestart.restart(context.applicationContext)
        }
    }
}

/** "Save as" in the system file picker, starting in Downloads where the phone allows it. */
private class CreateBackupFile : ActivityResultContracts.CreateDocument("application/zip") {
    override fun createIntent(context: Context, input: String): Intent =
        super.createIntent(context, input).putExtra(DocumentsContract.EXTRA_INITIAL_URI, Downloads)

    companion object {
        val Downloads: Uri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download")
    }
}
