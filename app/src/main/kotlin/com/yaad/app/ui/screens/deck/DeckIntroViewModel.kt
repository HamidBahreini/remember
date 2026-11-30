package com.yaad.app.ui.screens.deck

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yaad.app.data.entities.DeckLanguage
import com.yaad.app.data.repositories.DeckCounts
import com.yaad.app.data.repositories.DeckRepository
import com.yaad.app.data.repositories.StudyRepository
import com.yaad.app.media.tts.TtsEngine
import com.yaad.app.media.tts.VoiceStatus
import com.yaad.app.review.CardAudioPlayer
import com.yaad.app.review.template.DeckIntro
import com.yaad.app.review.template.PlayTap
import com.yaad.app.review.template.RenderedSide
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * @property intro the deck's introduction, ready to show; null while it is loading
 * @property counts today's cards of the deck
 */
data class DeckIntroUiState(
    val deckTitle: String = "",
    val language: DeckLanguage = DeckLanguage.Other,
    val intro: RenderedSide? = null,
    val counts: DeckCounts = DeckCounts(0, 0, 0, 0),
    val voice: VoiceStatus? = null,
)

/** The introduction of a deck, shown before studying. Lesson decks explain their topic here. */
@HiltViewModel
class DeckIntroViewModel @Inject constructor(
    private val decks: DeckRepository,
    private val study: StudyRepository,
    private val player: CardAudioPlayer,
    private val tts: TtsEngine,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val deckId: Long = checkNotNull(savedStateHandle["deckId"]) { "deckId is missing" }

    private val mutableState = MutableStateFlow(DeckIntroUiState())
    val state: StateFlow<DeckIntroUiState> = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            val deck = decks.deck(deckId) ?: return@launch
            mutableState.value = DeckIntroUiState(
                deckTitle = deck.name.substringAfterLast("::"),
                language = deck.language,
                intro = DeckIntro.render(deck.description),
            )
            refresh()
        }
    }

    /** Counts and voice can change while I am away (after studying, after installing a voice). */
    fun refresh() {
        viewModelScope.launch {
            val counts = study.deckCounts()[deckId] ?: return@launch
            mutableState.update { it.copy(counts = counts) }
            mutableState.update { it.copy(voice = tts.status(it.language.ttsLocale)) }
        }
    }

    fun play(tap: PlayTap) = player.play(listOf(tap.item), slow = tap.slow)

    override fun onCleared() {
        player.stop()
    }
}
