package io.github.hamidbahreini.remember.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.settings.SpeechSpeed
import io.github.hamidbahreini.remember.ui.components.speedText
import io.github.hamidbahreini.remember.ui.screens.home.labelRes

/**
 * The app's settings (SPEC §3). For now only the speech speed (SPEC §5.5); task 1.16 adds the rest.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onSpeedChange: (DeckLanguage, Int) -> Unit,
    onPlaySample: (DeckLanguage, Int) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(innerPadding).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_speech_speed),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Text(
                text = stringResource(R.string.settings_speech_speed_help),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            for (language in SpeechSpeed.Adjustable) {
                SpeedRow(
                    language = language,
                    percent = state.speeds[language] ?: SpeechSpeed.defaultFor(language),
                    noVoice = state.noVoice == language,
                    onSpeedChange = { onSpeedChange(language, it) },
                    onPlaySample = { onPlaySample(language, it) },
                )
            }
            HorizontalDivider(modifier = Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                text = stringResource(R.string.settings_speech_slow_help, speedText(SpeechSpeed.Slow)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
}

/**
 * One language: its name and speed, a slider from 0.5× to 1.5× in steps of 0.1×, and "Play sample".
 * The value is saved when I let go of the slider; the sample is read at the value shown.
 */
@Composable
private fun SpeedRow(
    language: DeckLanguage,
    percent: Int,
    noVoice: Boolean,
    onSpeedChange: (Int) -> Unit,
    onPlaySample: (Int) -> Unit,
) {
    // While I drag, the slider follows my finger; the saved value only changes when I let go.
    var dragging by remember { mutableStateOf<Float?>(null) }
    val shown = dragging?.let { SpeechSpeed.snap(it * 100f) } ?: percent
    val languageName = stringResource(language.labelRes)
    val sliderLabel = stringResource(R.string.settings_speed_of, languageName)
    val shownText = speedText(shown)

    Column(modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(languageName, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(shownText, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // No tick marks: the default 0.85× lies between two steps, and a slider with ticks would move it.
            Slider(
                value = dragging ?: (percent / 100f),
                onValueChange = { dragging = it },
                onValueChangeFinished = {
                    dragging?.let { onSpeedChange(SpeechSpeed.snap(it * 100f)) }
                    dragging = null
                },
                valueRange = SpeechSpeed.Min / 100f..SpeechSpeed.Max / 100f,
                modifier = Modifier.weight(1f).semantics {
                    contentDescription = sliderLabel
                    stateDescription = shownText
                },
            )
            OutlinedButton(onClick = { onPlaySample(shown) }) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.settings_play_sample))
            }
        }
        if (noVoice) {
            Text(
                text = stringResource(R.string.settings_sample_failed, languageName),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}
