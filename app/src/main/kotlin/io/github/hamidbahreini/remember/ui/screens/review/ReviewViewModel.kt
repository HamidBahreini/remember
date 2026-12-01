package io.github.hamidbahreini.remember.ui.screens.review

import io.github.hamidbahreini.remember.data.entities.CardFlag
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.repositories.DeckRepository
import io.github.hamidbahreini.remember.data.repositories.StudyRepository
import io.github.hamidbahreini.remember.data.repositories.UndoableAnswer
import io.github.hamidbahreini.remember.media.tts.TtsEngine
import io.github.hamidbahreini.remember.media.tts.VoiceStatus
import io.github.hamidbahreini.remember.review.CardAudioPlayer
import io.github.hamidbahreini.remember.review.Interval
import io.github.hamidbahreini.remember.review.template.CardFaces
import io.github.hamidbahreini.remember.review.template.PlayTap
import io.github.hamidbahreini.remember.review.template.RenderedSide
import io.github.hamidbahreini.remember.srs.Rating
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
}

sealed interface ReviewStage {
    data object Loading : ReviewStage
    data class Studying(val card: ReviewCard) : ReviewStage

    /** Only cards in their learning steps are left, and the next one is not due yet. */
    data class Waiting(val minutes: Int) : ReviewStage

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
)

@HiltViewModel
class ReviewViewModel @Inject constructor(
    private val study: StudyRepository,
    private val decks: DeckRepository,
    private val player: CardAudioPlayer,
    private val tts: TtsEngine,
    private val clock: Clock,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val deckId: Long = checkNotNull(savedStateHandle["deckId"]) { "deckId is missing" }

    private val mutableState = MutableStateFlow(ReviewUiState())
    val state: StateFlow<ReviewUiState> = mutableState.asStateFlow()

    private var lastAnswer: UndoableAnswer? = null
    private var shownAt: Instant = clock.instant()
    private var waiting: Job? = null
    private var busy = false

    init {
        viewModelScope.launch {
            val deck = decks.deck(deckId) ?: return@launch
            mutableState.update { it.copy(deckTitle = deck.name.substringAfterLast("::"), language = deck.language) }
            showNext()
            mutableState.update { it.copy(voice = tts.status(deck.language.ttsLocale)) }
        }
    }

    fun showAnswer() {
        val studying = mutableState.value.stage as? ReviewStage.Studying ?: return
        if (studying.card.showingBack) return
        mutableState.update { it.copy(stage = ReviewStage.Studying(studying.card.copy(showingBack = true))) }
        player.play(studying.card.back.playItems)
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
        viewModelScope.launch { mutableState.update { it.copy(voice = tts.status(it.language.ttsLocale)) } }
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

    override fun onCleared() {
        player.stop()
    }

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

    private suspend fun showNext() {
        waiting?.cancel()
        val queue = study.queue(deckId)
        val now = clock.instant()
        val next = queue.next(now)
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
                val wait = Duration.between(now, queue.nextLearningDue() ?: now)
                waiting = viewModelScope.launch {
                    delay(wait.toMillis().coerceAtLeast(1_000))
                    showNext()
                }
                ReviewStage.Waiting(minutes = ((wait.seconds + 59) / 60).toInt().coerceAtLeast(1))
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
            )
        }
        if (stage is ReviewStage.Studying) player.play(stage.card.front.playItems) else player.stop()
    }

    private companion object {
        val MissingTemplate = RenderedSide("<span class=\"template-error\">This card's template no longer exists.</span>", emptyList(), emptyList())
    }
}
