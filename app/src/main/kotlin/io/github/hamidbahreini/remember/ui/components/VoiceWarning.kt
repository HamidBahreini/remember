package io.github.hamidbahreini.remember.ui.components

import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.media.tts.VoiceStatus
import io.github.hamidbahreini.remember.ui.screens.home.labelRes

/**
 * Says that the phone has no voice for the deck's language, with a button to the phone's
 * text-to-speech settings (SPEC §5.5). Shows nothing while the voice is ready or still being checked.
 */
@Composable
fun VoiceWarning(voice: VoiceStatus?, language: DeckLanguage, modifier: Modifier = Modifier) {
    if (voice == null || voice == VoiceStatus.Ready || language == DeckLanguage.Other) return
    val context = LocalContext.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 4.dp)) {
            Text(
                text = stringResource(
                    if (voice == VoiceStatus.MissingData) R.string.voice_missing else R.string.voice_not_supported,
                    stringResource(language.labelRes),
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(
                onClick = {
                    // The engine's own "install voice data" screen if it has one, else the phone's text-to-speech settings.
                    for (action in listOf(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA, "com.android.settings.TTS_SETTINGS")) {
                        try {
                            context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            break
                        } catch (_: ActivityNotFoundException) {
                            continue
                        }
                    }
                },
            ) { Text(stringResource(R.string.voice_install)) }
        }
    }
}
