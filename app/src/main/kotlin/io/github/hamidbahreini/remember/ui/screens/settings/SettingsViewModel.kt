package io.github.hamidbahreini.remember.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.review.CardAudioPlayer
import io.github.hamidbahreini.remember.settings.AppSettings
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
 */
data class SettingsUiState(
    val speeds: Map<DeckLanguage, Int> = SpeechSpeed.Adjustable.associateWith(SpeechSpeed::defaultFor),
    val noVoice: DeckLanguage? = null,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: AppSettings,
    private val player: CardAudioPlayer,
) : ViewModel() {
    private val noVoice = MutableStateFlow<DeckLanguage?>(null)

    val state: StateFlow<SettingsUiState> = combine(
        combine(SpeechSpeed.Adjustable.map { language -> settings.speechSpeed(language) }) { values ->
            SpeechSpeed.Adjustable.zip(values.toList()).toMap()
        },
        noVoice,
    ) { speeds, missing -> SettingsUiState(speeds, missing) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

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
