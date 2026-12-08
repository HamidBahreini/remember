package io.github.hamidbahreini.remember.ui.screens.review

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import io.github.hamidbahreini.remember.ui.components.minutesAndSeconds
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarDuration
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.data.entities.CardFlag
import io.github.hamidbahreini.remember.ui.components.FlagDot
import io.github.hamidbahreini.remember.ui.components.color
import io.github.hamidbahreini.remember.ui.components.label
import io.github.hamidbahreini.remember.review.Interval
import io.github.hamidbahreini.remember.review.template.CardPage
import io.github.hamidbahreini.remember.review.template.PlayTap
import io.github.hamidbahreini.remember.ui.components.CardView
import io.github.hamidbahreini.remember.ui.components.VoiceWarning
import io.github.hamidbahreini.remember.ui.components.cardColors
import io.github.hamidbahreini.remember.ui.components.currentLocale
import io.github.hamidbahreini.remember.ui.components.inOwnDirection
import io.github.hamidbahreini.remember.ui.components.localizedNumber
import io.github.hamidbahreini.remember.ui.screens.home.CountColors
import io.github.hamidbahreini.remember.srs.Rating
import java.io.File

/**
 * Studying a deck (SPEC §5.3): the front of a card, "Show answer", then the back with four rating
 * buttons that say when each answer brings the card back.
 *
 * @param cardArea draws the card. The app uses [CardView]; host screenshot tests pass a stand-in,
 *   because they can't render card content.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(
    state: ReviewUiState,
    mediaDirectory: File,
    onShowAnswer: () -> Unit,
    onAnswer: (Rating) -> Unit,
    onUndo: () -> Unit,
    onReplay: () -> Unit,
    onReplaySlowly: () -> Unit,
    onBury: () -> Unit,
    onSuspend: () -> Unit,
    onEditNote: (noteId: Long) -> Unit,
    onFlag: (CardFlag?) -> Unit,
    onStartAttempt: () -> Unit,
    onStopAttempt: () -> Unit,
    onReplayBoth: () -> Unit,
    onAttemptProblemShown: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onPlay: (PlayTap) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onAskAi: (noteId: Long) -> Unit = {},
    cardArea: @Composable (page: String, modifier: Modifier) -> Unit = { page, cardModifier ->
        CardView(page = page, mediaDirectory = mediaDirectory, onPlay = onPlay, modifier = cardModifier)
    },
) {
    val card = (state.stage as? ReviewStage.Studying)?.card
    val snackbar = remember { SnackbarHostState() }
    val problem = state.attemptProblem?.let {
        stringResource(if (it == AttemptProblem.MicrophoneDenied) R.string.editor_media_mic_denied else R.string.editor_media_recording_failed)
    }
    val settingsLabel = stringResource(R.string.editor_media_open_settings)
    LaunchedEffect(state.attemptProblem) {
        val shown = state.attemptProblem ?: return@LaunchedEffect
        if (shown == AttemptProblem.MicrophoneDenied) {
            val result = snackbar.showSnackbar(problem!!, actionLabel = settingsLabel, duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) onOpenAppSettings()
        } else {
            snackbar.showSnackbar(problem!!)
        }
        onAttemptProblemShown()
    }
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(state.deckTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = LocalTextStyle.current.inOwnDirection) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    TextButton(onClick = onUndo, enabled = state.canUndo) { Text(stringResource(R.string.review_undo)) }
                    if (card != null) {
                        IconButton(onClick = onReplay) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = stringResource(R.string.review_replay))
                        }
                        SlowReplayButton(onReplaySlowly)
                        CardMenu(card.flag, onEditNote = { onEditNote(card.noteId) }, onAskAi = { onAskAi(card.noteId) }, onBury = onBury, onSuspend = onSuspend, onFlag = onFlag)
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            RemainingCounts(state, card?.flag)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            VoiceWarning(state.voice, state.language, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            when (val stage = state.stage) {
                ReviewStage.Loading -> Box(Modifier.weight(1f))
                is ReviewStage.Studying -> {
                    cardArea(
                        CardPage.build(stage.card.side.html, stage.card.css, cardColors(), stage.card.templateOrd),
                        Modifier.weight(1f).fillMaxWidth(),
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    if (stage.card.showingBack) {
                        if (stage.card.answerAudio.isNotEmpty()) CompareRow(state.attempt, onStartAttempt, onStopAttempt, onReplayBoth)
                        RatingButtons(stage.card.intervals, onAnswer)
                    } else {
                        Button(
                            onClick = onShowAnswer,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).heightIn(min = 56.dp),
                        ) { Text(stringResource(R.string.review_show_answer), style = MaterialTheme.typography.titleMedium) }
                    }
                }
                is ReviewStage.Waiting -> EndOfQueue(
                    title = stringResource(R.string.review_wait_title),
                    body = stringResource(R.string.review_wait_help),
                    onBack = onBack,
                    modifier = Modifier.weight(1f),
                    countdown = stringResource(R.string.review_wait_next, minutesAndSeconds(stage.secondsLeft.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())),
                )
                ReviewStage.Done -> EndOfQueue(
                    title = stringResource(R.string.review_done_title),
                    body = stringResource(R.string.review_done_body),
                    onBack = onBack,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/**
 * "Record and compare", on the answer side of a card with audio (SPEC §5.3): I record myself saying the answer;
 * when I stop, the model audio plays and then my recording. "Replay both" plays the two again.
 */
@Composable
private fun CompareRow(attempt: Attempt, onStart: () -> Unit, onStop: () -> Unit, onReplayBoth: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (attempt is Attempt.Recording) {
            Box(Modifier.size(12.dp).background(MaterialTheme.colorScheme.error, CircleShape))
            Text(
                text = stringResource(R.string.editor_media_recording, minutesAndSeconds(attempt.seconds)),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Button(onClick = onStop) { Text(stringResource(R.string.editor_media_stop)) }
        } else {
            OutlinedButton(onClick = onStart) {
                Box(Modifier.size(10.dp).background(MaterialTheme.colorScheme.error, CircleShape))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(if (attempt == Attempt.Ready) R.string.editor_media_record_again else R.string.review_compare_record), maxLines = 1)
            }
            if (attempt == Attempt.Ready) {
                OutlinedButton(onClick = onReplayBoth) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.review_compare_replay), maxLines = 1)
                }
            }
        }
    }
}

/** Today's remaining cards, in the same three colours as on the Home screen. */
@Composable
private fun RemainingCounts(state: ReviewUiState, flag: CardFlag?) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Remaining(state.newLeft, R.string.count_new, CountColors.new)
        Remaining(state.learningLeft, R.string.count_learning, CountColors.learning)
        Remaining(state.reviewsLeft, R.string.count_review, CountColors.review)
        // The card's flag, at the end of the line (the deck name above needs the room).
        if (flag != null) {
            Spacer(Modifier.weight(1f))
            val description = stringResource(R.string.browse_flag_description, stringResource(flag.label))
            FlagDot(flag.color, Modifier.semantics { contentDescription = description })
        }
    }
}

@Composable
private fun Remaining(count: Int, label: Int, color: Color) {
    val text = stringResource(R.string.review_remaining, stringResource(label), localizedNumber(count))
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = if (count == 0) MaterialTheme.colorScheme.outline else color,
        modifier = Modifier.clearAndSetSemantics { contentDescription = text },
    )
}

/** 🐢: the card's audio again at 0.6× (SpeechSpeed.Slow). */
@Composable
private fun SlowReplayButton(onClick: () -> Unit) {
    val description = stringResource(R.string.review_replay_slowly)
    IconButton(onClick = onClick, modifier = Modifier.semantics { contentDescription = description }) {
        Text("🐢", style = MaterialTheme.typography.titleLarge, modifier = Modifier.clearAndSetSemantics { })
    }
}

@Composable
private fun CardMenu(flag: CardFlag?, onEditNote: () -> Unit, onAskAi: () -> Unit, onBury: () -> Unit, onSuspend: () -> Unit, onFlag: (CardFlag?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    // "Flag…" turns the menu into the list of colours.
    var choosingFlag by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true; choosingFlag = false }) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more_options))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (choosingFlag) {
                for (choice in CardFlag.entries + listOf(null)) {
                    DropdownMenuItem(
                        text = { Text(stringResource(choice?.label ?: R.string.browse_flag_none)) },
                        leadingIcon = { if (choice != null) FlagDot(choice.color) else Spacer(Modifier.size(12.dp)) },
                        trailingIcon = { if (choice == flag) Icon(Icons.Filled.Check, contentDescription = null) },
                        onClick = { open = false; onFlag(choice) },
                    )
                }
            } else {
                DropdownMenuItem(text = { Text(stringResource(R.string.review_edit_note)) }, onClick = { open = false; onEditNote() })
                DropdownMenuItem(text = { Text(stringResource(R.string.ask_ai_about_card)) }, onClick = { open = false; onAskAi() })
                DropdownMenuItem(text = { Text(stringResource(R.string.browse_flag)) }, onClick = { choosingFlag = true })
                DropdownMenuItem(text = { Text(stringResource(R.string.review_bury)) }, onClick = { open = false; onBury() })
                DropdownMenuItem(text = { Text(stringResource(R.string.review_suspend)) }, onClick = { open = false; onSuspend() })
            }
        }
    }
}

/** Again, Hard, Good, Easy: each with the time until the card comes back. */
@Composable
private fun RatingButtons(intervals: Map<Rating, Interval>, onAnswer: (Rating) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val scheme = MaterialTheme.colorScheme
        RatingButton(Rating.Again, R.string.rating_again, intervals, scheme.errorContainer, scheme.onErrorContainer, onAnswer)
        RatingButton(Rating.Hard, R.string.rating_hard, intervals, scheme.surfaceContainerHighest, scheme.onSurface, onAnswer)
        RatingButton(Rating.Good, R.string.rating_good, intervals, scheme.primaryContainer, scheme.onPrimaryContainer, onAnswer)
        RatingButton(Rating.Easy, R.string.rating_easy, intervals, scheme.tertiaryContainer, scheme.onTertiaryContainer, onAnswer)
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.RatingButton(
    rating: Rating,
    label: Int,
    intervals: Map<Rating, Interval>,
    container: Color,
    content: Color,
    onAnswer: (Rating) -> Unit,
) {
    Button(
        onClick = { onAnswer(rating) },
        colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = content),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
        modifier = Modifier.weight(1f).heightIn(min = 60.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(intervals[rating]?.let { intervalText(it) }.orEmpty(), style = MaterialTheme.typography.labelMedium, maxLines = 1)
            Text(stringResource(label), style = MaterialTheme.typography.titleSmall, maxLines = 1)
        }
    }
}

/** "10 min", "4 d", "1.5 mo": short, so four of them fit next to each other. */
@Composable
fun intervalText(interval: Interval): String {
    val amount = if (interval.isWhole) localizedNumber(interval.amount.toInt()) else String.format(currentLocale, "%.1f", interval.amount)
    return stringResource(
        when (interval.unit) {
            Interval.Unit.Minutes -> R.string.interval_minutes
            Interval.Unit.Hours -> R.string.interval_hours
            Interval.Unit.Days -> R.string.interval_days
            Interval.Unit.Months -> R.string.interval_months
            Interval.Unit.Years -> R.string.interval_years
        },
        amount,
    )
}

@Composable
private fun EndOfQueue(title: String, body: String, onBack: () -> Unit, modifier: Modifier = Modifier, countdown: String? = null) {
    Column(
        modifier = modifier.fillMaxWidth().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        if (countdown != null) Text(countdown, style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.primary)
        Text(body, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = onBack) { Text(stringResource(R.string.review_back_to_decks)) }
    }
}
