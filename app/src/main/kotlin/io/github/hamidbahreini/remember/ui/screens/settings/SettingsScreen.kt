package io.github.hamidbahreini.remember.ui.screens.settings

import android.content.Context
import android.text.BidiFormatter
import android.text.TextDirectionHeuristics
import android.text.format.Formatter
import android.view.View
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.settings.AppLanguage
import io.github.hamidbahreini.remember.settings.DailyGoal
import io.github.hamidbahreini.remember.settings.LearnerProfile
import io.github.hamidbahreini.remember.settings.ThemeChoice
import io.github.hamidbahreini.remember.settings.GoalKind
import io.github.hamidbahreini.remember.settings.SpeechSpeed
import io.github.hamidbahreini.remember.ui.components.localizedNumber
import io.github.hamidbahreini.remember.ui.components.speedText
import io.github.hamidbahreini.remember.ui.screens.home.labelRes

/** What the Settings screen can do; its view model does it. Nothing by default (for screenshot tests). */
interface SettingsActions {
    fun setSpeed(language: DeckLanguage, percent: Int) {}
    fun playSample(language: DeckLanguage, percent: Int) {}
    fun setGoal(goal: DailyGoal) {}
    fun setTheme(theme: ThemeChoice) {}
    fun setAutoplay(on: Boolean) {}
    fun setDayStartHour(hour: Int) {}
    fun setLearnAheadMinutes(minutes: Int) {}
    fun setVoice(language: DeckLanguage, locale: String) {}
    fun playVoiceSample(language: DeckLanguage, locale: String) {}
    fun setProfile(profile: LearnerProfile) {}
    fun removeUnusedMedia() {}
    fun removedShown() {}
}

/**
 * The app's settings (SPEC §3): language and theme, the daily goal, studying (autoplay, the start of the
 * study day), voices and speech speed, pictures and recordings, the way to Settings → AI, and my profile.
 *
 * @param language the language of the app's screens; Android keeps it, not the app's settings file
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    language: AppLanguage,
    actions: SettingsActions,
    onLanguageChange: (AppLanguage) -> Unit,
    onOpenVoiceSettings: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenAi: () -> Unit = {},
    initiallyAskingToRemove: Boolean = false,
) {
    var askToRemove by remember { mutableStateOf(initiallyAskingToRemove) }
    val snackbar = remember { SnackbarHostState() }
    val removed = state.removedFiles?.let { pluralStringResource(R.plurals.settings_media_removed, it, localizedNumber(it)) }
    LaunchedEffect(removed) {
        if (removed != null) {
            snackbar.showSnackbar(removed)
            actions.removedShown()
        }
    }
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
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
            AppearanceSection(language, state.theme, onLanguageChange, actions::setTheme)
            HorizontalDivider(modifier = Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
            GoalSection(state.goal, actions::setGoal)
            HorizontalDivider(modifier = Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
            StudySection(state.autoplay, state.dayStartHour, state.learnAheadMinutes, actions::setAutoplay, actions::setDayStartHour, actions::setLearnAheadMinutes)
            HorizontalDivider(modifier = Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
            VoicesSection(state.voices, state.voiceStatus, state.voiceOfferedBy, actions::setVoice, actions::playVoiceSample, onOpenVoiceSettings)
            HorizontalDivider(modifier = Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
            SectionTitle(stringResource(R.string.settings_speech_speed))
            Text(
                text = stringResource(R.string.settings_speech_speed_help),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            for (spoken in SpeechSpeed.Adjustable) {
                SpeedRow(
                    language = spoken,
                    percent = state.speeds[spoken] ?: SpeechSpeed.defaultFor(spoken),
                    noVoice = state.noVoice == spoken,
                    onSpeedChange = { actions.setSpeed(spoken, it) },
                    onPlaySample = { actions.playSample(spoken, it) },
                )
            }
            HorizontalDivider(modifier = Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                text = stringResource(R.string.settings_speech_slow_help, speedText(SpeechSpeed.Slow)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            MediaSection(state, onRemove = { askToRemove = true })
            HorizontalDivider(modifier = Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
            AiEntry(onOpenAi)
            HorizontalDivider(modifier = Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
            if (state.loaded) ProfileSection(state.profile, actions::setProfile)
        }
    }

    val usage = state.media
    if (askToRemove && usage != null && usage.unusedFiles > 0) {
        AlertDialog(
            onDismissRequest = { askToRemove = false },
            title = { Text(pluralStringResource(R.plurals.settings_media_remove_title, usage.unusedFiles, localizedNumber(usage.unusedFiles))) },
            text = { Text(pluralStringResource(R.plurals.settings_media_remove_body, usage.unusedFiles, localizedNumber(usage.unusedFiles))) },
            confirmButton = {
                TextButton(onClick = { askToRemove = false; actions.removeUnusedMedia() }) {
                    Text(stringResource(R.string.settings_media_remove_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { askToRemove = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

/**
 * The daily goal (SPEC §5.6): finishing today's cards (the default), or a number of minutes; and whether one
 * missed day in seven is forgiven by the streak.
 */
@Composable
private fun GoalSection(goal: DailyGoal, onChange: (DailyGoal) -> Unit) {
    SectionTitle(stringResource(R.string.settings_goal))
    @Composable
    fun choice(kind: GoalKind, title: Int, help: String) {
        Row(
            modifier = Modifier.fillMaxWidth().selectable(selected = goal.kind == kind, onClick = { onChange(goal.copy(kind = kind)) }).padding(start = 4.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = goal.kind == kind, onClick = { onChange(goal.copy(kind = kind)) })
            Column {
                Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
                Text(help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    choice(GoalKind.Cards, R.string.settings_goal_cards, stringResource(R.string.settings_goal_cards_help))
    choice(GoalKind.Minutes, R.string.settings_goal_minutes, stringResource(R.string.settings_goal_minutes_value, localizedNumber(goal.minutes)))
    if (goal.kind == GoalKind.Minutes) {
        Row(modifier = Modifier.padding(start = 52.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val less = stringResource(R.string.settings_goal_less)
            val more = stringResource(R.string.settings_goal_more)
            OutlinedButton(
                onClick = { onChange(goal.copy(minutes = goal.minutes - DailyGoal.StepMinutes)) },
                enabled = goal.minutes > DailyGoal.MinMinutes,
                modifier = Modifier.semantics { contentDescription = less },
            ) { Text("−") }
            OutlinedButton(
                onClick = { onChange(goal.copy(minutes = goal.minutes + DailyGoal.StepMinutes)) },
                enabled = goal.minutes < DailyGoal.MaxMinutes,
                modifier = Modifier.semantics { contentDescription = more },
            ) { Text("+") }
        }
    }
    SwitchLine(stringResource(R.string.settings_goal_rest), stringResource(R.string.settings_goal_rest_help), goal.restDay) { onChange(goal.copy(restDay = it)) }
}

/** Pictures and recordings: how they are stored, how much space they take, and removing unused files. */
@Composable
private fun MediaSection(state: SettingsUiState, onRemove: () -> Unit) {
    val context = LocalContext.current
    Text(
        text = stringResource(R.string.settings_media),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
    )
    Text(
        text = stringResource(R.string.settings_media_help, localizedNumber(state.imageMaxSide)),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
    val usage = state.media ?: return
    if (usage.files == 0) {
        Text(
            text = stringResource(R.string.settings_media_none),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
        )
        return
    }
    Text(
        text = pluralStringResource(R.plurals.settings_media_usage, usage.files, localizedNumber(usage.files), fileSize(context, usage.bytes)) +
            " " + if (usage.unusedFiles == 0) {
                stringResource(R.string.settings_media_all_used)
            } else {
                pluralStringResource(R.plurals.settings_media_unused, usage.unusedFiles, localizedNumber(usage.unusedFiles), fileSize(context, usage.unusedBytes))
            },
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
    )
    OutlinedButton(
        onClick = onRemove,
        enabled = usage.unusedFiles > 0,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
    ) { Text(stringResource(R.string.settings_media_remove)) }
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
    val slider = rememberSliderState(percent / 100f, 0, SpeechSpeed.Min / 100f..SpeechSpeed.Max / 100f)
    // The saved value places the slider (also on its step after I let go), but never under my finger.
    LaunchedEffect(percent, dragging == null) {
        if (dragging == null) slider.value = percent / 100f
    }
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
                state = slider,
                onValueChange = {
                    slider.value = it
                    dragging = it
                },
                onValueChangeFinished = {
                    dragging?.let { onSpeedChange(SpeechSpeed.snap(it * 100f)) }
                    dragging = null
                },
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

/**
 * "3.4 MB": the number and the unit on one line, and always in that order, also inside a Persian sentence
 * (the size is a left-to-right piece of its own).
 */
private fun fileSize(context: Context, bytes: Long): String {
    val size = Formatter.formatShortFileSize(context, bytes).replace(' ', '\u00A0')
    val rtl = context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
    return BidiFormatter.getInstance(rtl).unicodeWrap(size, TextDirectionHeuristics.LTR)
}

/** The way to Settings → AI (SPEC §6.1). */
@Composable
private fun AiEntry(onOpen: () -> Unit) {
    SectionTitle(stringResource(R.string.settings_ai))
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.settings_ai_entry), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
    }
}
