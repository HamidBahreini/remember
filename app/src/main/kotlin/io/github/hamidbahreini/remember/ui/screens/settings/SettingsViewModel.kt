package io.github.hamidbahreini.remember.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.media.ImageImport
import io.github.hamidbahreini.remember.media.MediaLibrary
import io.github.hamidbahreini.remember.media.MediaUsage
import io.github.hamidbahreini.remember.review.CardAudioPlayer
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.media.tts.TtsEngine
import io.github.hamidbahreini.remember.media.tts.VoiceStatus
import io.github.hamidbahreini.remember.settings.DailyGoal
import io.github.hamidbahreini.remember.settings.LearnerProfile
import io.github.hamidbahreini.remember.settings.ThemeChoice
import io.github.hamidbahreini.remember.settings.Voices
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
    val theme: ThemeChoice = ThemeChoice.System,
    val autoplay: Boolean = true,
    val dayStartHour: Int = AppSettings.DefaultDayStartHour,
    val learnAheadMinutes: Int = AppSettings.DefaultLearnAheadMinutes,
    val profile: LearnerProfile = LearnerProfile(),
    /** The voice chosen for each language with a choice, for example French → "fr_CA". */
    val voices: Map<DeckLanguage, String> = Voices.Languages.associateWith(Voices::defaultFor),
    /** Whether the phone can read each voice; a voice is missing from the map until that is known. */
    val voiceStatus: Map<String, VoiceStatus> = emptyMap(),
    /** For a voice that is not downloaded yet: the name of the speech engine that offers it. */
    val voiceOfferedBy: Map<String, String> = emptyMap(),
    /** False until the stored settings have been read. */
    val loaded: Boolean = false,
)

private data class General(val goal: DailyGoal, val theme: ThemeChoice, val autoplay: Boolean, val dayStartHour: Int, val profile: LearnerProfile)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: AppSettings,
    private val player: CardAudioPlayer,
    private val library: MediaLibrary,
    private val tts: TtsEngine,
) : ViewModel(), SettingsActions {
    private val voiceStatus = MutableStateFlow<Map<String, VoiceStatus>>(emptyMap())
    private val voiceOfferedBy = MutableStateFlow<Map<String, String>>(emptyMap())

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
        .combine(
            combine(settings.dailyGoal, settings.theme, settings.autoplay, settings.dayStartHour, settings.profile, ::General),
        ) { state, general ->
            state.copy(goal = general.goal, theme = general.theme, autoplay = general.autoplay, dayStartHour = general.dayStartHour, profile = general.profile)
        }
        .combine(settings.learnAheadMinutes) { state, minutes -> state.copy(learnAheadMinutes = minutes) }
        .combine(combine(Voices.Languages.map { settings.voice(it) }) { chosen -> Voices.Languages.zip(chosen.toList()).toMap() }) { state, voices -> state.copy(voices = voices) }
        .combine(voiceOfferedBy) { state, engines -> state.copy(voiceOfferedBy = engines) }
        .combine(voiceStatus) { state, status -> state.copy(voiceStatus = status, loaded = true) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    init {
        viewModelScope.launch { media.value = library.usage() }
        recheckVoices()
    }

    /** Removes the pictures and recordings that nothing uses (the screen asks first). */
    override fun removeUnusedMedia() {
        viewModelScope.launch {
            removedFiles.value = library.deleteUnused()
            media.value = library.usage()
        }
    }

    override fun removedShown() {
        removedFiles.value = null
    }

    override fun setTheme(theme: ThemeChoice) {
        viewModelScope.launch { settings.setTheme(theme) }
    }

    override fun setAutoplay(on: Boolean) {
        viewModelScope.launch { settings.setAutoplay(on) }
    }

    override fun setLearnAheadMinutes(minutes: Int) {
        viewModelScope.launch { settings.setLearnAheadMinutes(minutes) }
    }

    override fun setDayStartHour(hour: Int) {
        viewModelScope.launch { settings.setDayStartHour(hour) }
    }

    override fun setProfile(profile: LearnerProfile) {
        viewModelScope.launch { settings.setProfile(profile) }
    }

    override fun setVoice(language: DeckLanguage, locale: String) {
        viewModelScope.launch { settings.setVoice(language, locale) }
    }

    /** Asks the phone again which voices it has: I may just have installed one in the phone's settings. */
    fun recheckVoices() {
        viewModelScope.launch {
            val status = Voices.Languages.flatMap(Voices::of).associateWith { tts.exactStatus(it) }
            voiceOfferedBy.value = status.filterValues { it == VoiceStatus.MissingData }.keys
                .mapNotNull { locale -> tts.offeredBy(locale)?.let { locale to it } }.toMap()
            voiceStatus.value = status
        }
    }

    /** Reads the sample sentence of [language] in exactly this voice, at the speed set for the language. */
    override fun playVoiceSample(language: DeckLanguage, locale: String) {
        noVoice.value = null
        val percent = state.value.speeds[language] ?: SpeechSpeed.defaultFor(language)
        player.playSample(Samples.getValue(language), locale, percent) { spoken -> if (!spoken) recheckVoices() }
    }

    override fun setGoal(goal: DailyGoal) {
        viewModelScope.launch { settings.setDailyGoal(goal) }
    }

    override fun setSpeed(language: DeckLanguage, percent: Int) {
        viewModelScope.launch { settings.setSpeechSpeed(language, percent) }
    }

    /** Reads a sample sentence at [percent], the value the slider shows right now. */
    override fun playSample(language: DeckLanguage, percent: Int) {
        noVoice.value = null
        viewModelScope.launch {
            // In the voice chosen for the language (or its default voice, if that one is not installed).
            player.playSample(Samples.getValue(language), player.voiceFor(language.ttsLocale), percent) { spoken ->
                if (!spoken) noVoice.value = language
            }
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
