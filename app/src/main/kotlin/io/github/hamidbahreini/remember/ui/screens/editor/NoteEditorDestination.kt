package io.github.hamidbahreini.remember.ui.screens.editor

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hamidbahreini.remember.data.entities.MediaOrigin
import java.io.File

/** The note editor connected to its data. It closes after an edited note is saved. */
@Composable
fun NoteEditorDestination(
    mediaDirectory: File,
    onDone: () -> Unit,
    onAskAi: (noteId: Long) -> Unit = {},
    viewModel: NoteEditorViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh() // back from Ask AI, which may have added to the Notes
        onPauseOrDispose { }
    }
    LaunchedEffect(state.saved) { if (state.saved) onDone() }

    val context = LocalContext.current
    // Kept across the camera app: Android may close this app while the camera is open.
    var pictureField by rememberSaveable { mutableStateOf<String?>(null) }
    var cameraPhoto by rememberSaveable { mutableStateOf<String?>(null) }
    var recordField by rememberSaveable { mutableStateOf<String?>(null) }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val photo = cameraPhoto?.let(::File)
        val field = pictureField
        cameraPhoto = null
        if (taken && photo != null && field != null) viewModel.addCameraPhoto(field, photo) else photo?.delete()
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val field = pictureField
        if (uri != null && field != null) viewModel.addPicture(field, uri, MediaOrigin.Gallery)
    }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val field = recordField
        if (granted && field != null) viewModel.startRecording(field) else if (!granted) viewModel.mediaProblem(MediaProblem.MicrophoneDenied)
    }

    val media = object : EditorMediaActions {
        override fun takePhoto(field: String) {
            // The camera app writes the photo into a file of ours (shared through the FileProvider), not into the gallery.
            val photo = viewModel.newCameraFile()
            pictureField = field
            cameraPhoto = photo.path
            try {
                camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.files", photo))
            } catch (_: ActivityNotFoundException) {
                photo.delete()
                viewModel.mediaProblem(MediaProblem.NoCamera)
            }
        }

        override fun pickPhoto(field: String) {
            pictureField = field
            gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }

        override fun pastePhoto(field: String) {
            val uri = clipboardPicture(context)
            if (uri == null) viewModel.mediaProblem(MediaProblem.NothingToPaste) else viewModel.addPicture(field, uri, MediaOrigin.Clipboard)
        }

        override fun record(field: String) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                viewModel.startRecording(field)
            } else {
                recordField = field
                microphone.launch(Manifest.permission.RECORD_AUDIO)
            }
        }

        override fun stopRecording() = viewModel.stopRecording()
        override fun remove(field: String) = viewModel.removeMedia(field)
        override fun play(field: String, slow: Boolean) = viewModel.playMedia(field, slow)
        override fun problemShown() = viewModel.mediaProblemShown()

        override fun openAppSettings() {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }
    }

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
        onAskAi = { state.noteId?.let(onAskAi) },
        onUseVersion = viewModel::useVersion,
        onAddedShown = viewModel::addedShown,
        onRestoredShown = viewModel::restoredShown,
        onPlay = viewModel::play,
        onBack = onDone,
        media = media,
    )
}

/**
 * The picture on the clipboard, for example one copied in a browser with "Copy image": a content link with
 * an image type. Null if the clipboard holds something else (text, a link to a web page) or nothing.
 */
private fun clipboardPicture(context: Context): Uri? {
    val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip ?: return null
    val described = clip.description.hasMimeType("image/*")
    return (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }.firstOrNull { uri ->
        described || context.contentResolver.getType(uri)?.startsWith("image/") == true
    }
}
