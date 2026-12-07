package io.github.hamidbahreini.remember.ui.screens.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.speech.tts.TextToSpeech
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hamidbahreini.remember.settings.AppLanguage

/** The Settings screen connected to its data. */
@Composable
fun SettingsDestination(
    language: AppLanguage,
    onLanguageChange: (AppLanguage) -> Unit,
    onOpenAi: () -> Unit,
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Back from the phone's settings: a voice may have been installed.
    LifecycleResumeEffect(viewModel) {
        viewModel.recheckVoices()
        onPauseOrDispose { }
    }
    SettingsScreen(
        state = state,
        language = language,
        actions = viewModel,
        onLanguageChange = onLanguageChange,
        onOpenVoiceSettings = { openVoiceSettings(context) },
        onOpenAi = onOpenAi,
        onBack = onBack,
    )
}

/** Opens the phone's text-to-speech settings, where voices are installed (or the engine's own voice installer). */
private fun openVoiceSettings(context: Context) {
    for (action in listOf("com.android.settings.TTS_SETTINGS", TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)) {
        try {
            context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: ActivityNotFoundException) {
            // try the next one
        }
    }
}
