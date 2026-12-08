package io.github.hamidbahreini.remember.screenshots

import io.github.hamidbahreini.remember.ai.Budget
import io.github.hamidbahreini.remember.ui.screens.ai.AiUsageScreen
import io.github.hamidbahreini.remember.ui.screens.ai.AiUsageUiState
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Settings → AI → Usage (SPEC §6.2). A tall screen, so that the whole page is in one image. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h1300dp-420dpi")
class AiUsageScreenshotTest(private val variant: ScreenshotVariant) {

    private fun screen(name: String, state: AiUsageUiState) = captureScreen(name, variant) { AiUsageScreen(state = state, onBack = {}) }

    @Test
    fun `the paid tier at 82 percent of the budget, with a model that has no price`() =
        screen("ai_usage_paid", AiUsageUiState(SampleUsage.paid, Budget(paidTier = true, usd = 15, spentMicroUsd = 12_400_000)))

    @Test
    fun `the paid tier with the budget used up`() =
        screen("ai_usage_used_up", AiUsageUiState(SampleUsage.paid, Budget(paidTier = true, usd = 10, spentMicroUsd = 12_400_000)))

    @Test
    fun `the free tier`() = screen("ai_usage_free", AiUsageUiState(SampleUsage.free, Budget(paidTier = false, usd = 10, spentMicroUsd = 0)))

    @Test
    fun `no calls yet this month`() = screen("ai_usage_empty", AiUsageUiState(SampleUsage.none, Budget(paidTier = false, usd = 10, spentMicroUsd = 0)))

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun variants(): List<ScreenshotVariant> = ScreenshotVariant.all
    }
}
