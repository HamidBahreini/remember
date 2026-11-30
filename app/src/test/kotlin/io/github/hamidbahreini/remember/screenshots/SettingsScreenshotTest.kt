package io.github.hamidbahreini.remember.screenshots

import io.github.hamidbahreini.remember.data.entities.DeckLanguage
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

    private fun settings(name: String, state: SettingsUiState) = captureScreen(name, variant) {
        SettingsScreen(state = state, onSpeedChange = { _, _ -> }, onPlaySample = { _, _ -> }, onBack = {})
    }

    @Test
    fun `speech speed with the defaults`() = settings("settings", SettingsUiState())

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
