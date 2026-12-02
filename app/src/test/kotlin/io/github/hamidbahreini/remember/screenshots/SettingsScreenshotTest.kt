package io.github.hamidbahreini.remember.screenshots

import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.media.MediaUsage
import io.github.hamidbahreini.remember.media.tts.VoiceStatus
import io.github.hamidbahreini.remember.settings.DailyGoal
import io.github.hamidbahreini.remember.settings.GoalKind
import io.github.hamidbahreini.remember.settings.LearnerProfile
import io.github.hamidbahreini.remember.settings.ThemeChoice
import io.github.hamidbahreini.remember.ui.screens.settings.SettingsActions
import io.github.hamidbahreini.remember.ui.screens.settings.SettingsScreen
import io.github.hamidbahreini.remember.ui.screens.settings.SettingsUiState
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A tall screen, so that the whole page is in one image. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h2800dp-420dpi")
class SettingsScreenshotTest(private val variant: ScreenshotVariant) {

    private fun settings(name: String, state: SettingsUiState, asking: Boolean = false) = captureScreen(name, variant) {
        SettingsScreen(
            state = state, language = variant.language, actions = object : SettingsActions {}, onLanguageChange = {}, onOpenVoiceSettings = {}, onBack = {},
            initiallyAskingToRemove = asking,
        )
    }

    private val media = MediaUsage(files = 42, bytes = 3_400_000, unusedFiles = 3, unusedBytes = 260_000)
    private val allVoices = mapOf("fr_FR" to VoiceStatus.Ready, "fr_CA" to VoiceStatus.Ready, "en_US" to VoiceStatus.Ready, "en_GB" to VoiceStatus.Ready)
    private val defaults = SettingsUiState(media = media, voiceStatus = allVoices, loaded = true)

    @Test
    fun `the settings with their defaults`() = settings("settings", defaults)

    @Test
    fun `my choices - a minutes goal, Canadian French that is not installed yet, a profile`() = settings(
        "settings_choices",
        defaults.copy(
            goal = DailyGoal(GoalKind.Minutes, minutes = 25, restDay = false), theme = ThemeChoice.Dark, autoplay = false, dayStartHour = 3,
            voices = mapOf(DeckLanguage.French to "fr_CA", DeckLanguage.English to "en_GB"),
            voiceStatus = allVoices + mapOf("fr_CA" to VoiceStatus.MissingData, "en_GB" to VoiceStatus.NotSupported),
            voiceOfferedBy = mapOf("fr_CA" to "Speech Recognition and Synthesis from Google"),
            profile = LearnerProfile(nativeLanguage = "فارسی", alsoExplainInPersian = true, frenchLevel = "A1", englishLevel = "B2"),
            speeds = mapOf(DeckLanguage.French to 50, DeckLanguage.English to 120), noVoice = DeckLanguage.French,
        ),
    )

    @Test
    fun `asking before removing unused files`() = settings("settings_remove_media", defaults, asking = true)

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun variants(): List<ScreenshotVariant> = ScreenshotVariant.all
    }
}
