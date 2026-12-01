package io.github.hamidbahreini.remember.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.media.ImageImport
import io.github.hamidbahreini.remember.media.MediaLibrary
import io.github.hamidbahreini.remember.media.MediaUsage
import io.github.hamidbahreini.remember.review.CardAudioPlayer
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.settings.DailyGoal
import io.github.hamidbahreini.remember.settings.SpeechSpeed
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * @property speeds the speech speed of each adjustable language, in percent
 * @property noVoice a language whose sample could not be played because the phone has no voice for it
 * @property media how much space pictures and recordings take; null until counted
 * @property removedFiles how many unused files were just removed (for a short message)
 */
data class SettingsUiState(
    val speeds: Map<DeckLanguage, Int> = SpeechSpeed.Adjustable.associateWith(SpeechSpeed::defaultFor),
    val noVoice: DeckLanguage? = null,
    val media: MediaUsage? = null,
    val imageMaxSide: Int = ImageImport.DefaultMaxSide,
    val removedFiles: Int? = null,
    val goal: DailyGoal = DailyGoal(),
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: AppSettings,
    private val player: CardAudioPlayer,
    private val library: MediaLibrary,
) : ViewModel() {
    private val noVoice = MutableStateFlow<DeckLanguage?>(null)
    private val media = MutableStateFlow<MediaUsage?>(null)
    private val removedFiles = MutableStateFlow<Int?>(null)

    val state: StateFlow<SettingsUiState> = combine(
        combine(SpeechSpeed.Adjustable.map { language -> settings.speechSpeed(language) }) { values ->
            SpeechSpeed.Adjustable.zip(values.toList()).toMap()
        },
        noVoice,
        media,
        settings.imageMaxSide,
        removedFiles,
    ) { speeds, missing, usage, maxSide, removed -> SettingsUiState(speeds, missing, usage, maxSide, removed) }
        .combine(settings.dailyGoal) { state, goal -> state.copy(goal = goal) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    init {
        viewModelScope.launch { media.value = library.usage() }
    }

    /** Removes the pictures and recordings that nothing uses (the screen asks first). */
    fun removeUnusedMedia() {
        viewModelScope.launch {
            removedFiles.value = library.deleteUnused()
            media.value = library.usage()
        }
    }

    fun removedShown() {
        removedFiles.value = null
    }

    fun setGoal(goal: DailyGoal) {
        viewModelScope.launch { settings.setDailyGoal(goal) }
    }

    fun setSpeed(language: DeckLanguage, percent: Int) {
        viewModelScope.launch { settings.setSpeechSpeed(language, percent) }
    }

    /** Reads a sample sentence at [percent], the value the slider shows right now. */
    fun playSample(language: DeckLanguage, percent: Int) {
        noVoice.value = null
        player.playSample(Samples.getValue(language), language.ttsLocale, percent) { spoken ->
            if (!spoken) noVoice.value = language
        }
    }

    override fun onCleared() = player.stop()

    companion object {
        // In the language itself: these are what I listen to, not app text to translate.
        internal val Samples = mapOf(
            DeckLanguage.French to "Bonjour\u00A0! Je suis étudiant, et j'ai trente ans. Nous avons deux enfants.",
            DeckLanguage.English to "Hello! Could you say that again a little more slowly, please?",
        )
    }
}
