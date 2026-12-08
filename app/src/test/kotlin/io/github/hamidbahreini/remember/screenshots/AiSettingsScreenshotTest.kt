package io.github.hamidbahreini.remember.screenshots

import io.github.hamidbahreini.remember.ai.AiProblem
import io.github.hamidbahreini.remember.ai.ConnectionResult
import io.github.hamidbahreini.remember.ai.PriceTable
import io.github.hamidbahreini.remember.data.entities.AiFeature
import io.github.hamidbahreini.remember.settings.AiFeatureSettings
import io.github.hamidbahreini.remember.settings.ThinkingLevel
import io.github.hamidbahreini.remember.ui.screens.ai.AiSettingsActions
import io.github.hamidbahreini.remember.ui.screens.ai.AiSettingsDialog
import io.github.hamidbahreini.remember.ui.screens.ai.AiSettingsScreen
import io.github.hamidbahreini.remember.ui.screens.ai.AiSettingsUiState
import io.github.hamidbahreini.remember.ui.screens.ai.ConnectionTest
import java.time.Instant
import java.util.TimeZone
import org.junit.Before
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

    @Before
    fun zone() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC")) // the daily limit's reset is shown in the phone's time zone
    }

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
        secondModel = "gemini-3.5-flash-lite",
        prices = PriceTable(PriceTable.Default.prices.map { if (it.model == "gemini-3.5-flash-lite") it.copy(inputPerMillion = 0.35) else it }),
        usage = SampleUsage.paid,
    )

    @Test
    fun `no key yet, with the defaults`() = screen("ai_settings", fresh)

    @Test
    fun `a paid key with my own choices`() = screen("ai_settings_paid", paid)

    @Test
    fun `the free-tier notice, once a key is saved`() = screen("ai_settings_free_notice", fresh.copy(keyHint = "WXYZ", usage = SampleUsage.free))

    @Test
    fun `typing a key`() = screen("ai_settings_key", fresh.copy(freeTierNoticeSeen = true), AiSettingsDialog.Key)

    @Test
    fun `the connection works`() = screen(
        "ai_settings_test_ok",
        paid.copy(
            test = ConnectionTest.Finished(
                listOf(ConnectionResult.Connected("gemini-3.8-flash"), ConnectionResult.Connected("gemini-3.5-flash-lite")),
                Instant.parse("2026-12-07T15:00:00Z"),
            ),
        ),
    )

    @Test
    fun `the connection works with the default model and no second one`() = screen(
        "ai_settings_test_one",
        fresh.copy(
            keyHint = "WXYZ",
            freeTierNoticeSeen = true,
            test = ConnectionTest.Finished(listOf(ConnectionResult.Connected("gemini-3.5-flash-lite")), Instant.parse("2026-12-07T15:00:00Z")),
        ),
    )

    @Test
    fun `the free daily limit is used up`() = screen(
        "ai_settings_test_limit",
        fresh.copy(
            keyHint = "WXYZ",
            freeTierNoticeSeen = true,
            features = mapOf(
                AiFeature.AskAi to AiFeatureSettings("gemini-3.8-flash", ThinkingLevel.Low),
                AiFeature.CheckSentence to AiFeatureSettings("gemini-3.8-flash", ThinkingLevel.Medium),
            ),
            secondModel = "gemini-3.5-flash-lite",
            test = ConnectionTest.Finished(
                listOf(
                    ConnectionResult.Failed(AiProblem.DailyLimit, "gemini-3.8-flash", "You have exceeded your daily quota."),
                    ConnectionResult.Connected("gemini-3.5-flash-lite"),
                ),
                Instant.parse("2026-12-07T15:00:00Z"),
            ),
        ),
    )

    @Test
    fun `editing a price`() = screen("ai_settings_price", paid, AiSettingsDialog.Price(1))

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun variants(): List<ScreenshotVariant> = ScreenshotVariant.all
    }
}
