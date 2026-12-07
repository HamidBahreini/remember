package io.github.hamidbahreini.remember.screenshots

import io.github.hamidbahreini.remember.ai.PriceTable
import io.github.hamidbahreini.remember.data.entities.AiFeature
import io.github.hamidbahreini.remember.settings.AiFeatureSettings
import io.github.hamidbahreini.remember.settings.ThinkingLevel
import io.github.hamidbahreini.remember.ui.screens.ai.AiSettingsActions
import io.github.hamidbahreini.remember.ui.screens.ai.AiSettingsDialog
import io.github.hamidbahreini.remember.ui.screens.ai.AiSettingsScreen
import io.github.hamidbahreini.remember.ui.screens.ai.AiSettingsUiState
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Settings → AI (SPEC §6.1). A tall screen, so that the whole page is in one image. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h1900dp-420dpi")
class AiSettingsScreenshotTest(private val variant: ScreenshotVariant) {

    private fun screen(name: String, state: AiSettingsUiState, dialog: AiSettingsDialog? = null) = captureScreen(name, variant) {
        AiSettingsScreen(state = state, actions = object : AiSettingsActions {}, onBack = {}, initialDialog = dialog)
    }

    private val fresh = AiSettingsUiState(loaded = true, freeTierNoticeSeen = false)
    private val paid = fresh.copy(
        keyHint = "WXYZ", paidTier = true, freeTierNoticeSeen = true, budgetUsd = 15, pricesChanged = true,
        features = mapOf(
            AiFeature.AskAi to AiFeatureSettings("gemini-3.8-flash", ThinkingLevel.Low),
            AiFeature.CheckSentence to AiFeatureSettings("gemini-3.8-flash", ThinkingLevel.High),
        ),
        prices = PriceTable(PriceTable.Default.prices.map { if (it.model == "gemini-3.5-flash-lite") it.copy(inputPerMillion = 0.35) else it }),
    )

    @Test
    fun `no key yet, with the defaults`() = screen("ai_settings", fresh)

    @Test
    fun `a paid key with my own choices`() = screen("ai_settings_paid", paid)

    @Test
    fun `the free-tier notice, once a key is saved`() = screen("ai_settings_free_notice", fresh.copy(keyHint = "WXYZ"))

    @Test
    fun `typing a key`() = screen("ai_settings_key", fresh.copy(freeTierNoticeSeen = true), AiSettingsDialog.Key)

    @Test
    fun `editing a price`() = screen("ai_settings_price", paid, AiSettingsDialog.Price(1))

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun variants(): List<ScreenshotVariant> = ScreenshotVariant.all
    }
}
