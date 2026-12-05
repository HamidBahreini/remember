package io.github.hamidbahreini.remember.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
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
import androidx.compose.ui.unit.dp
import io.github.hamidbahreini.remember.ui.components.embedded
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.media.tts.VoiceStatus
import io.github.hamidbahreini.remember.settings.AppLanguage
import io.github.hamidbahreini.remember.settings.LearnerProfile
import io.github.hamidbahreini.remember.settings.ThemeChoice
import io.github.hamidbahreini.remember.settings.Voices
import io.github.hamidbahreini.remember.ui.components.inOwnDirection
import io.github.hamidbahreini.remember.ui.components.localizedNumber
import io.github.hamidbahreini.remember.ui.screens.home.labelRes

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
    )
}

@Composable
private fun SubTitle(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
}

@Composable
private fun Choice(selected: Boolean, title: String, onClick: () -> Unit, note: String? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick).padding(start = 4.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing?.invoke()
    }
}

@Composable
internal fun SwitchLine(title: String, help: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    // The whole line is the switch: tapping the text works too, and a screen reader reads them as one.
    Row(
        modifier = Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** The language of the app's own screens, and light or dark. */
@Composable
internal fun AppearanceSection(language: AppLanguage, theme: ThemeChoice, onLanguage: (AppLanguage) -> Unit, onTheme: (ThemeChoice) -> Unit) {
    SectionTitle(stringResource(R.string.settings_appearance))
    SubTitle(stringResource(R.string.language_label))
    for (choice in AppLanguage.entries) Choice(selected = choice == language, title = stringResource(choice.labelRes), onClick = { onLanguage(choice) })
    SubTitle(stringResource(R.string.settings_theme))
    for (choice in ThemeChoice.entries) {
        val label = when (choice) {
            ThemeChoice.System -> R.string.settings_theme_system
            ThemeChoice.Light -> R.string.settings_theme_light
            ThemeChoice.Dark -> R.string.settings_theme_dark
        }
        Choice(selected = choice == theme, title = stringResource(label), onClick = { onTheme(choice) })
    }
}

/** Autoplay, and the hour at which a study day starts. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudySection(
    autoplay: Boolean,
    dayStartHour: Int,
    learnAheadMinutes: Int,
    onAutoplay: (Boolean) -> Unit,
    onDayStart: (Int) -> Unit,
    onLearnAhead: (Int) -> Unit,
) {
    SectionTitle(stringResource(R.string.settings_study))
    SwitchLine(stringResource(R.string.settings_autoplay), stringResource(R.string.settings_autoplay_help), autoplay, onAutoplay)
    Row(modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(stringResource(R.string.settings_day_start), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.settings_day_start_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val earlier = stringResource(R.string.settings_day_earlier)
        val later = stringResource(R.string.settings_day_later)
        OutlinedButton(onClick = { onDayStart(dayStartHour - 1) }, enabled = dayStartHour > 0, modifier = Modifier.semantics { contentDescription = earlier }) { Text("−") }
        Text(
            text = stringResource(R.string.settings_day_start_value, localizedNumber(dayStartHour)),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        OutlinedButton(onClick = { onDayStart(dayStartHour + 1) }, enabled = dayStartHour < 23, modifier = Modifier.semantics { contentDescription = later }) { Text("+") }
    }
    // Learn ahead: how early the next learning card may come when nothing else is left (0 = when it is due).
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp)) {
        Text(stringResource(R.string.settings_learn_ahead), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.settings_learn_ahead_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    FlowRow(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (minutes in AppSettings.LearnAheadChoices) {
            FilterChip(
                selected = learnAheadMinutes == minutes,
                onClick = { onLearnAhead(minutes) },
                label = {
                    Text(
                        if (minutes == 0) stringResource(R.string.settings_learn_ahead_off)
                        else stringResource(R.string.settings_learn_ahead_minutes, localizedNumber(minutes)),
                    )
                },
            )
        }
    }
}

internal val voiceLabels = mapOf(
    "fr_FR" to R.string.voice_fr_FR, "fr_CA" to R.string.voice_fr_CA, "en_US" to R.string.voice_en_US, "en_GB" to R.string.voice_en_GB,
)

/**
 * The voice of each language: French from France (the default, the accent of the TEF exam) or from Canada,
 * English from the United States or the United Kingdom. Each voice says whether the phone has it and can be
 * tried; if one is missing, the steps to install it are shown.
 */
@Composable
internal fun VoicesSection(
    voices: Map<DeckLanguage, String>,
    status: Map<String, VoiceStatus>,
    offeredBy: Map<String, String>,
    onVoice: (DeckLanguage, String) -> Unit,
    onPlay: (DeckLanguage, String) -> Unit,
    onOpenVoiceSettings: () -> Unit,
) {
    SectionTitle(stringResource(R.string.settings_voices))
    Text(stringResource(R.string.settings_voices_help), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
    for (language in Voices.Languages) {
        SubTitle(stringResource(language.labelRes))
        val chosen = voices[language] ?: Voices.defaultFor(language)
        for (locale in Voices.of(language)) {
            val name = stringResource(voiceLabels.getValue(locale))
            val engine = offeredBy[locale]
            val state = when (status[locale]) {
                VoiceStatus.Ready -> stringResource(R.string.voice_status_ready)
                // Which engine has the voice matters: it must be installed there, not in the phone's other engine.
                VoiceStatus.MissingData ->
                    if (engine != null) stringResource(R.string.voice_status_missing_data_in, embedded(engine)) else stringResource(R.string.voice_status_missing_data)
                VoiceStatus.NotSupported -> stringResource(R.string.voice_status_not_supported)
                null -> stringResource(R.string.voice_status_checking)
            }
            val note = if (locale == "fr_FR") stringResource(R.string.voice_fr_FR_note) + " " + state else state
            Choice(selected = locale == chosen, title = name, note = note, onClick = { onVoice(language, locale) }) {
                val description = stringResource(R.string.voice_play, name)
                IconButton(onClick = { onPlay(language, locale) }, enabled = status[locale] == VoiceStatus.Ready) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = description)
                }
            }
        }
        // The chosen voice is not on the phone yet: say what is read instead.
        val default = Voices.defaultFor(language)
        if (chosen != default && status[chosen] != null && status[chosen] != VoiceStatus.Ready) {
            Text(
                text = stringResource(R.string.voice_fallback, stringResource(language.labelRes), stringResource(voiceLabels.getValue(default))),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(start = 52.dp, end = 16.dp),
            )
        }
    }
    if (status.values.any { it != VoiceStatus.Ready }) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(12.dp)).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.voice_install_title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.voice_install_steps), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = onOpenVoiceSettings) { Text(stringResource(R.string.voice_open_settings)) }
        }
    }
}

/** What I say about myself, for the AI features that come later (SPEC §2). */
@Composable
internal fun ProfileSection(profile: LearnerProfile, onChange: (LearnerProfile) -> Unit) {
    SectionTitle(stringResource(R.string.settings_profile))
    Text(stringResource(R.string.settings_profile_help), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
    // The text lives here while I type; it is stored with every change.
    var native by remember { mutableStateOf(profile.nativeLanguage) }
    OutlinedTextField(
        value = native,
        onValueChange = {
            native = it
            onChange(profile.copy(nativeLanguage = it))
        },
        label = { Text(stringResource(R.string.profile_native_language)) },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.inOwnDirection,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp),
    )
    SwitchLine(stringResource(R.string.profile_also_persian), stringResource(R.string.profile_also_persian_help), profile.alsoExplainInPersian) {
        onChange(profile.copy(alsoExplainInPersian = it))
    }
    LevelChips(stringResource(R.string.profile_french_level), profile.frenchLevel) { onChange(profile.copy(frenchLevel = it)) }
    LevelChips(stringResource(R.string.profile_english_level), profile.englishLevel) { onChange(profile.copy(englishLevel = it)) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LevelChips(title: String, level: String, onChange: (String) -> Unit) {
    SubTitle(title)
    FlowRow(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // Tapping the chosen level again clears it: "not set".
        for (choice in LearnerProfile.Levels) FilterChip(selected = level == choice, onClick = { onChange(if (level == choice) "" else choice) }, label = { Text(choice) })
    }
}
