package io.github.hamidbahreini.remember.ui.screens.review

import io.github.hamidbahreini.remember.media.sound.AttemptFiles
import io.github.hamidbahreini.remember.media.sound.VoiceRecorder
import io.github.hamidbahreini.remember.data.entities.CardFlag
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.repositories.DeckRepository
import io.github.hamidbahreini.remember.data.repositories.StatsRepository
import io.github.hamidbahreini.remember.data.repositories.StudyRepository
import io.github.hamidbahreini.remember.data.repositories.UndoableAnswer
import io.github.hamidbahreini.remember.media.tts.TtsEngine
import io.github.hamidbahreini.remember.media.tts.VoiceStatus
import io.github.hamidbahreini.remember.review.CardAudioPlayer
import io.github.hamidbahreini.remember.review.Interval
import io.github.hamidbahreini.remember.review.template.CardFaces
import io.github.hamidbahreini.remember.review.template.PlayItem
import io.github.hamidbahreini.remember.review.template.PlayTap
import io.github.hamidbahreini.remember.review.template.RenderedSide
import io.github.hamidbahreini.remember.srs.Rating
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import io.github.hamidbahreini.remember.settings.AppSettings
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The card on screen. [intervals] says when each rating would bring it back. */
data class ReviewCard(
    val cardId: Long,
    val noteId: Long,
    val css: String,
    val templateOrd: Int,
    val front: RenderedSide,
    val back: RenderedSide,
    val showingBack: Boolean,
    val intervals: Map<Rating, Interval>,
    val flag: CardFlag? = null,
) {
    val side: RenderedSide get() = if (showingBack) back else front

    /** What "play again" plays on the answer side, and the model for "Record and compare". */
    val answerAudio: List<PlayItem> get() = back.playItems.ifEmpty { front.playItems }
}

/** My spoken attempt at the card on screen ("Record and compare", SPEC §5.3). */
sealed interface Attempt {
    data object None : Attempt
    data class Recording(val seconds: Int) : Attempt

    /** An attempt for this card exists: it can be played after the model audio. */
    data object Ready : Attempt
}

/** Why an attempt could not be recorded. */
enum class AttemptProblem { MicrophoneDenied, NothingRecorded }

sealed interface ReviewStage {
    data object Loading : ReviewStage
    data class Studying(val card: ReviewCard) : ReviewStage

    /**
     * Only cards in their learning steps are left, and the next one may not come yet ("learn ahead" in Settings).
     * The screen counts down [secondsLeft] and goes on by itself while it is visible.
     */
    data class Waiting(val secondsLeft: Long) : ReviewStage

    /** Nothing is left for today. */
    data object Done : ReviewStage
}

/**
 * @property newLeft, learningLeft, reviewsLeft today's remaining cards, the card on screen included
 * @property voice whether the phone can read the deck's language aloud; null while that is being checked
 */
data class ReviewUiState(
    val deckTitle: String = "",
    val language: DeckLanguage = DeckLanguage.Other,
    val stage: ReviewStage = ReviewStage.Loading,
    val newLeft: Int = 0,
    val learningLeft: Int = 0,
    val reviewsLeft: Int = 0,
    val canUndo: Boolean = false,
    val voice: VoiceStatus? = null,
    val attempt: Attempt = Attempt.None,
    val attemptProblem: AttemptProblem? = null,
)

@HiltViewModel
class ReviewViewModel @Inject constructor(
    private val study: StudyRepository,
    private val decks: DeckRepository,
    private val player: CardAudioPlayer,
    private val tts: TtsEngine,
    private val recorder: VoiceRecorder,
    private val attempts: AttemptFiles,
    private val stats: StatsRepository,
    private val settings: AppSettings,
    private val clock: Clock,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val deckId: Long = checkNotNull(savedStateHandle["deckId"]) { "deckId is missing" }

    private val mutableState = MutableStateFlow(ReviewUiState())
    val state: StateFlow<ReviewUiState> = mutableState.asStateFlow()

    private var lastAnswer: UndoableAnswer? = null
    private var shownAt: Instant = clock.instant()
    /** Counts down to the next learning card; runs only while the screen is visible. */
    private var countdown: Job? = null
    private var visible = true
    private var busy = false
    private var attemptTimer: Job? = null

    init {
        attempts.clear() // nothing is left over from a session that ended without notice
        viewModelScope.launch {
            val deck = decks.deck(deckId) ?: return@launch
            mutableState.update { it.copy(deckTitle = deck.name.substringAfterLast("::"), language = deck.language) }
            showNext()
            mutableState.update { it.copy(voice = tts.status(player.voiceFor(deck.language.ttsLocale))) }
        }
    }

    fun showAnswer() {
        val studying = mutableState.value.stage as? ReviewStage.Studying ?: return
        if (studying.card.showingBack) return
        mutableState.update { it.copy(stage = ReviewStage.Studying(studying.card.copy(showingBack = true))) }
        player.autoplay(studying.card.back.playItems)
    }

    fun answer(rating: Rating) = act { card ->
        // Time spent on the card, for the statistics. Long pauses (the phone left on the table) count as one minute.
        val spent = Duration.between(shownAt, clock.instant()).toMillis().coerceIn(0, 60_000)
        lastAnswer = study.answer(card.cardId, rating, spent).undo
    }

    /** Takes back the last answer and shows that card again. */
    fun undo() {
        val answer = lastAnswer ?: return
        viewModelScope.launch {
            study.undo(answer)
            lastAnswer = null
            showNext()
        }
    }

    /** Hides the card until tomorrow. */
    fun bury() = act { study.bury(it.cardId) }

    /** Flags the card on screen (null removes the flag). The card stays on screen. */
    fun setFlag(flag: CardFlag?) {
        val card = (mutableState.value.stage as? ReviewStage.Studying)?.card ?: return
        viewModelScope.launch {
            study.setFlag(card.cardId, flag?.number ?: 0)
            mutableState.update { state ->
                val shown = (state.stage as? ReviewStage.Studying)?.card
                if (shown?.cardId != card.cardId) state else state.copy(stage = ReviewStage.Studying(shown.copy(flag = flag)))
            }
        }
    }

    /** Sets the card aside until I bring it back myself. */
    fun suspendCard() = act { study.setSuspended(it.cardId, true) }

    /** Plays the audio of the side on screen again; on a back without audio, that of the front. [slow]: the 🐢 button. */
    fun replay(slow: Boolean = false) {
        val card = (mutableState.value.stage as? ReviewStage.Studying)?.card ?: return
        player.play(if (card.showingBack) card.back.playItems.ifEmpty { card.front.playItems } else card.front.playItems, slow)
    }

    /** A play button on the card was tapped. */
    fun play(tap: PlayTap) = player.play(listOf(tap.item), slow = tap.slow)

    /** Checks again whether a voice is installed, after I come back from the phone's settings. */
    fun recheckVoice() {
        viewModelScope.launch {
            val status = tts.status(player.voiceFor(mutableState.value.language.ttsLocale))
            mutableState.update { it.copy(voice = status) }
        }
    }

    /**
     * Draws the card on screen again from the database, for example after I edited its note.
     * The side shown stays the same, and nothing is read aloud.
     */
    fun refreshCard() {
        val card = (mutableState.value.stage as? ReviewStage.Studying)?.card ?: return
        viewModelScope.launch {
            val content = study.cardToShow(card.cardId) ?: return@launch showNext() // the card is gone
            val faces = CardFaces.render(content.noteType, content.note.fields, content.card.ord, content.deck.language.ttsLocale) ?: return@launch
            mutableState.update { state ->
                val shown = (state.stage as? ReviewStage.Studying)?.card
                if (shown?.cardId != card.cardId) state
                else state.copy(stage = ReviewStage.Studying(shown.copy(css = content.noteType.css, front = faces.front, back = faces.back, flag = CardFlag.of(content.card.flag))))
            }
        }
    }

    /**
     * Records me saying the answer; the screen has made sure the app may use the microphone. Only on the
     * answer side of a card with audio. A new attempt replaces the last one for this card once it is recorded.
     */
    fun startAttempt() {
        val card = (mutableState.value.stage as? ReviewStage.Studying)?.card ?: return
        if (!card.showingBack || card.answerAudio.isEmpty() || mutableState.value.attempt is Attempt.Recording) return
        player.stop() // the model audio must not end up in my recording
        try {
            recorder.start(attempts.recording(card.cardId))
        } catch (_: IOException) {
            mutableState.update { it.copy(attemptProblem = AttemptProblem.NothingRecorded) }
            return
        }
        mutableState.update { it.copy(attempt = Attempt.Recording(0)) }
        attemptTimer = viewModelScope.launch {
            while (true) {
                delay(1_000)
                val seconds = ((mutableState.value.attempt as? Attempt.Recording)?.seconds ?: return@launch) + 1
                mutableState.update { it.copy(attempt = Attempt.Recording(seconds)) }
                if (seconds >= MaxAttemptSeconds) {
                    stopAttempt()
                    return@launch
                }
            }
        }
    }

    /** Stops recording, then plays the model audio followed by my attempt. */
    fun stopAttempt() {
        val card = (mutableState.value.stage as? ReviewStage.Studying)?.card ?: return
        if (mutableState.value.attempt !is Attempt.Recording) return
        attemptTimer?.cancel()
        val recorded = recorder.stop() != null
        val new = attempts.recording(card.cardId)
        val latest = attempts.of(card.cardId)
        if (recorded) {
            latest.delete()
            new.renameTo(latest)
        } else {
            new.delete()
        }
        mutableState.update {
            it.copy(attempt = if (latest.isFile) Attempt.Ready else Attempt.None, attemptProblem = if (recorded) it.attemptProblem else AttemptProblem.NothingRecorded)
        }
        if (recorded) replayBoth()
    }

    /** The model audio, then my latest attempt at this card. */
    fun replayBoth() {
        val card = (mutableState.value.stage as? ReviewStage.Studying)?.card ?: return
        val mine = attempts.of(card.cardId).takeIf { it.isFile } ?: return
        player.play(card.answerAudio, then = mine)
    }

    fun attemptProblem(problem: AttemptProblem) = mutableState.update { it.copy(attemptProblem = problem) }

    fun attemptProblemShown() = mutableState.update { it.copy(attemptProblem = null) }

    private fun cancelRecording() {
        if (mutableState.value.attempt !is Attempt.Recording) return
        attemptTimer?.cancel()
        recorder.cancel()
    }

    override fun onCleared() {
        player.stop()
        cancelRecording()
        attempts.clear() // the session is over: attempts are never kept
    }

    /** Updates the seconds on the waiting screen every second, then shows the card when its time has come. */
    private fun startCountdown(comesAt: Instant): Job = viewModelScope.launch {
        while (true) {
            val left = secondsUntil(comesAt, clock.instant())
            if (left <= 0) break
            mutableState.update { if (it.stage is ReviewStage.Waiting) it.copy(stage = ReviewStage.Waiting(left)) else it }
            delay(1_000)
        }
        // This job is done: showNext must not cancel it, or it would stop itself before the card is shown.
        countdown = null
        showNext()
    }

    /** Whole seconds from [now] to [at], rounded up, so "0:00" is never shown before the card comes. */
    private fun secondsUntil(at: Instant, now: Instant): Long = (Duration.between(now, at).toMillis() + 999).coerceAtLeast(0) / 1000

    /** Runs [action] on the card on screen and then shows the next card. Taps during that time are ignored. */
    private fun act(action: suspend (ReviewCard) -> Unit) {
        val card = (mutableState.value.stage as? ReviewStage.Studying)?.card ?: return
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                action(card)
                showNext()
            } finally {
                busy = false
            }
        }
    }

    /**
     * The screen is visible again, or not any more. A countdown runs only while it is: when I leave and come back
     * later, a card that became due in the meantime is shown at once, and nothing plays while I'm away.
     */
    fun setVisible(visible: Boolean) {
        if (this.visible == visible) return
        this.visible = visible
        if (!visible) {
            countdown?.cancel()
            countdown = null
        } else if (mutableState.value.stage is ReviewStage.Waiting) {
            viewModelScope.launch { showNext() }
        }
    }

    private suspend fun showNext() {
        countdown?.cancel()
        countdown = null
        cancelRecording()
        val queue = study.queue(deckId)
        val now = clock.instant()
        val learnAhead = Duration.ofMinutes(settings.learnAheadMinutes.first().toLong())
        val next = queue.next(now, learnAhead)
        val content = next?.let { study.cardToShow(it.id) }
        val stage = when {
            content != null -> {
                val faces = CardFaces.render(content.noteType, content.note.fields, content.card.ord, content.deck.language.ttsLocale)
                    ?: CardFaces(MissingTemplate, MissingTemplate)
                val intervals = study.preview(content.card.id).mapValues { (_, schedule) -> Interval.of(Duration.between(now, schedule.due)) }
                ReviewStage.Studying(
                    ReviewCard(content.card.id, content.note.id, content.noteType.css, content.card.ord, faces.front, faces.back, showingBack = false, intervals, CardFlag.of(content.card.flag)),
                )
            }
            queue.learning.isNotEmpty() -> {
                // The next learning card may come when it is due, or as much earlier as "learn ahead" allows.
                val comesAt = (queue.nextLearningDue() ?: now).minus(learnAhead)
                if (visible) countdown = startCountdown(comesAt)
                ReviewStage.Waiting(secondsUntil(comesAt, now))
            }
            else -> ReviewStage.Done
        }
        shownAt = now
        // From here on the new card is on screen, so taps count again (they were ignored while the last one was stored).
        busy = false
        mutableState.update {
            it.copy(
                stage = stage, newLeft = queue.newCards.size, learningLeft = queue.learning.size, reviewsLeft = queue.reviews.size,
                canUndo = lastAnswer != null,
                // A card that comes back in the same session still has my last attempt.
                attempt = if (stage is ReviewStage.Studying && attempts.of(stage.card.cardId).isFile) Attempt.Ready else Attempt.None,
            )
        }
        if (stage is ReviewStage.Studying) player.autoplay(stage.card.front.playItems) else player.stop()
        // After every answer: if today's goal is met now, the day counts for the streak, also when I leave
        // the app from here without going back to the deck list.
        viewModelScope.launch { stats.goalStatus() }
    }

    private companion object {
        /** An attempt stops by itself after a minute. */
        const val MaxAttemptSeconds = 60

        val MissingTemplate = RenderedSide("<span class=\"template-error\">This card's template no longer exists.</span>", emptyList(), emptyList())
    }
}
