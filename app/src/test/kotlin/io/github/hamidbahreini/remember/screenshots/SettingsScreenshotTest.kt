package io.github.hamidbahreini.remember.screenshots

import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.media.MediaUsage
import io.github.hamidbahreini.remember.settings.DailyGoal
import io.github.hamidbahreini.remember.settings.GoalKind
import io.github.hamidbahreini.remember.ui.screens.settings.SettingsScreen
import io.github.hamidbahreini.remember.ui.screens.settings.SettingsUiState
import org.junit.Test
import org.junit.runner.RunWith
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel7)
class SettingsScreenshotTest(private val variant: ScreenshotVariant) {

    private fun settings(name: String, state: SettingsUiState, asking: Boolean = false) = captureScreen(name, variant) {
        SettingsScreen(
            state = state, onSpeedChange = { _, _ -> }, onPlaySample = { _, _ -> }, onGoalChange = {}, onRemoveUnusedMedia = {}, onRemovedShown = {}, onBack = {},
            initiallyAskingToRemove = asking,
        )
    }

    private val media = MediaUsage(files = 42, bytes = 3_400_000, unusedFiles = 3, unusedBytes = 260_000)

    @Test
    fun `speech speed with the defaults`() = settings("settings", SettingsUiState(media = media))

    @Test
    fun `a minutes goal without a rest day`() =
        settings("settings_goal_minutes", SettingsUiState(media = media, goal = DailyGoal(GoalKind.Minutes, minutes = 25, restDay = false)))

    @Test
    fun `asking before removing unused files`() = settings("settings_remove_media", SettingsUiState(media = media), asking = true)

    @Test
    fun `a sample that could not be played`() = settings(
        "settings_no_voice",
        SettingsUiState(speeds = mapOf(DeckLanguage.French to 50, DeckLanguage.English to 120), noVoice = DeckLanguage.French),
    )

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun variants(): List<ScreenshotVariant> = ScreenshotVariant.all
    }
}
