package io.github.hamidbahreini.remember.ui.screens.editor

import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.data.entities.FieldDef
import io.github.hamidbahreini.remember.data.entities.FieldKind
import io.github.hamidbahreini.remember.ui.components.currentLocale
import java.io.File

/** What the picture and audio fields of the editor can do; the editor's destination does it. Nothing by default. */
interface EditorMediaActions {
    fun takePhoto(field: String) {}
    fun pickPhoto(field: String) {}
    fun pastePhoto(field: String) {}
    fun record(field: String) {}
    fun stopRecording() {}
    fun remove(field: String) {}
    fun play(field: String, slow: Boolean) {}
    fun problemShown() {}
    fun openAppSettings() {}
}

/**
 * A picture field (a thumbnail; camera, gallery, paste, remove) or an audio field (▶ and 🐢; record, stop,
 * remove). [enabled] is false while another field is recording or being stored.
 */
@Composable
internal fun MediaField(
    def: FieldDef,
    label: String,
    value: String,
    mediaDirectory: File,
    busy: Boolean,
    recording: Recording?,
    enabled: Boolean,
    actions: EditorMediaActions,
) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val fileName = value.trim()
            when (def.kind) {
                FieldKind.Image -> Picture(def.name, label, fileName, mediaDirectory, enabled, actions)
                FieldKind.Audio -> Audio(def.name, fileName, mediaDirectory, recording, enabled, actions)
                FieldKind.Text -> Unit
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Picture(field: String, label: String, fileName: String, mediaDirectory: File, enabled: Boolean, actions: EditorMediaActions) {
    if (fileName.isEmpty()) {
        Text(stringResource(R.string.editor_media_no_picture), color = MaterialTheme.colorScheme.outline)
    } else {
        val file = File(mediaDirectory, fileName)
        val bitmap = remember(file) { thumbnail(file) }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = label,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.heightIn(max = 200.dp).clip(RoundedCornerShape(12.dp)),
                )
            } else {
                Text(fileName, color = MaterialTheme.colorScheme.outline) // the file is missing
            }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { actions.takePhoto(field) }, enabled = enabled) { Text(stringResource(R.string.editor_media_camera)) }
        OutlinedButton(onClick = { actions.pickPhoto(field) }, enabled = enabled) { Text(stringResource(R.string.editor_media_gallery)) }
        OutlinedButton(onClick = { actions.pastePhoto(field) }, enabled = enabled) { Text(stringResource(R.string.editor_media_paste)) }
        if (fileName.isNotEmpty()) {
            TextButton(onClick = { actions.remove(field) }, enabled = enabled) { Text(stringResource(R.string.editor_media_remove)) }
        }
    }
}

@Composable
private fun Audio(field: String, fileName: String, mediaDirectory: File, recording: Recording?, enabled: Boolean, actions: EditorMediaActions) {
    when {
        recording?.field == field -> Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(12.dp).background(MaterialTheme.colorScheme.error, CircleShape))
            Text(
                text = stringResource(R.string.editor_media_recording, minutesAndSeconds(recording.seconds)),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(start = 8.dp).weight(1f),
            )
            Button(onClick = actions::stopRecording) { Text(stringResource(R.string.editor_media_stop)) }
        }
        fileName.isNotEmpty() -> Row(verticalAlignment = Alignment.CenterVertically) {
            val playDescription = stringResource(R.string.editor_media_play)
            FilledTonalIconButton(onClick = { actions.play(field, false) }) {
                Icon(Icons.Filled.PlayArrow, contentDescription = playDescription)
            }
            val slowDescription = stringResource(R.string.editor_media_play_slowly)
            FilledTonalIconButton(onClick = { actions.play(field, true) }, modifier = Modifier.semantics { contentDescription = slowDescription }) {
                Text("🐢")
            }
            val length = remember(fileName) { durationSeconds(File(mediaDirectory, fileName)) }
            if (length != null) Text(minutesAndSeconds(length), modifier = Modifier.padding(start = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { actions.remove(field) }, enabled = enabled) { Text(stringResource(R.string.editor_media_remove)) }
        }
        else -> Text(stringResource(R.string.editor_media_no_recording), color = MaterialTheme.colorScheme.outline)
    }
    if (recording?.field != field) {
        OutlinedButton(onClick = { actions.record(field) }, enabled = enabled) {
            Box(Modifier.size(10.dp).background(MaterialTheme.colorScheme.error, CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(if (fileName.isEmpty()) R.string.editor_media_record else R.string.editor_media_record_again))
        }
    }
}

/** "0:07", "1:30", in the digits of the app language. */
@Composable
private fun minutesAndSeconds(seconds: Int): String = String.format(currentLocale, "%d:%02d", seconds / 60, seconds % 60)

/** A small copy of a stored picture for the editor (at most about 600 pixels), or null if the file is missing. */
internal fun thumbnail(file: File): ImageBitmap? {
    if (!file.isFile) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 600) sample *= 2
    return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}

/** How long a recording is, rounded up to whole seconds; null if it can't be read. */
private fun durationSeconds(file: File): Int? {
    if (!file.isFile) return null
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(file.path)
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { ((it + 999) / 1000).toInt() }
    } catch (_: RuntimeException) {
        null
    } finally {
        retriever.release()
    }
}
