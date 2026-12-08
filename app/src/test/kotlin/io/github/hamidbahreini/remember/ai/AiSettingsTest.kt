package io.github.hamidbahreini.remember.ai

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.hamidbahreini.remember.data.entities.AiFeature
import io.github.hamidbahreini.remember.settings.AiFeatureSettings
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.settings.DailyLimitMark
import io.github.hamidbahreini.remember.settings.ThinkingLevel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.time.Instant

/** The AI settings (SPEC §6.1): their defaults, and which of them backups carry. */
@RunWith(RobolectricTestRunner::class)
class AiSettingsTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private fun newSettings() = AppSettings(PreferenceDataStoreFactory.create { File(context.cacheDir, "settings-${System.nanoTime()}.preferences_pb") })

    @Test
    fun `the defaults are Gemini 3_8 Flash, low thinking for chat and medium for checking a sentence`() = runBlocking {
        val settings = newSettings()
        assertEquals(AiFeatureSettings("gemini-3.8-flash", ThinkingLevel.Low), settings.aiFeature(AiFeature.AskAi).first())
        assertEquals(AiFeatureSettings("gemini-3.8-flash", ThinkingLevel.Medium), settings.aiFeature(AiFeature.CheckSentence).first())
        assertEquals(10, settings.aiMonthlyBudgetUsd.first())
        assertEquals(PriceTable.Default, settings.aiPrices.first())
        assertFalse(settings.aiPricesChanged.first())
        assertFalse(settings.aiPaidTier.first())
        assertFalse(settings.aiFreeTierNoticeSeen.first())
        assertEquals("gemini-3.5-flash-lite", settings.aiSecondModel.first())
    }

    @Test
    fun `a blank second model means none`() = runBlocking {
        val settings = newSettings()
        settings.setAiSecondModel(" gemini-3.1-flash-lite ")
        assertEquals("gemini-3.1-flash-lite", settings.aiSecondModel.first())
        settings.setAiSecondModel("  ")
        assertNull(settings.aiSecondModel.first())
    }

    @Test
    fun `my choices are kept, and a blank model means the default one`() = runBlocking {
        val settings = newSettings()
        settings.setAiFeature(AiFeature.AskAi, AiFeatureSettings(" gemini-3.5-flash-lite ", ThinkingLevel.High))
        assertEquals(AiFeatureSettings("gemini-3.5-flash-lite", ThinkingLevel.High), settings.aiFeature(AiFeature.AskAi).first())
        settings.setAiFeature(AiFeature.AskAi, AiFeatureSettings("", ThinkingLevel.Medium))
        assertEquals(AiFeatureSettings("gemini-3.8-flash", ThinkingLevel.Medium), settings.aiFeature(AiFeature.AskAi).first())
        settings.setAiMonthlyBudgetUsd(25)
        assertEquals(25, settings.aiMonthlyBudgetUsd.first())
        val mine = PriceTable(PriceTable.Default.prices.drop(1))
        settings.setAiPrices(mine)
        assertEquals(mine to true, settings.aiPrices.first() to settings.aiPricesChanged.first())
        settings.setAiPrices(null)
        assertEquals(PriceTable.Default to false, settings.aiPrices.first() to settings.aiPricesChanged.first())
    }

    @Test
    fun `backups carry the models, budget and prices, but not the paid mark, the notice or a used-up limit, which go with the key`() = runBlocking {
        val settings = newSettings()
        settings.setAiFeature(AiFeature.CheckSentence, AiFeatureSettings("gemini-3.8-flash", ThinkingLevel.High))
        settings.setAiMonthlyBudgetUsd(20)
        settings.setAiSecondModel("")
        settings.setAiPrices(PriceTable(PriceTable.Default.prices.take(1)))
        settings.setAiPaidTier(true)
        settings.setAiFreeTierNoticeSeen()
        val limit = DailyLimitMark("gemini-3.8-flash", Instant.parse("2026-12-09T08:00:00Z"))
        settings.setAiDailyLimit(limit)

        val values = settings.backupValues()
        assertTrue(values.keys.containsAll(listOf("ai_model_check_sentence", "ai_thinking_check_sentence", "ai_second_model_gemini", "ai_budget_gemini_usd", "ai_prices")))
        assertFalse("ai_gemini_paid_tier" in values)
        assertFalse("ai_free_tier_notice_seen" in values)
        assertFalse(values.keys.any { it.startsWith("ai_daily_limit") })

        // Restoring a backup without AI settings: my choices go back to the defaults, the paid mark and notice stay.
        settings.restoreValues(emptyMap())
        assertEquals(ThinkingLevel.Medium, settings.aiFeature(AiFeature.CheckSentence).first().thinking)
        assertEquals(10, settings.aiMonthlyBudgetUsd.first())
        assertEquals("gemini-3.5-flash-lite", settings.aiSecondModel.first())
        assertTrue(settings.aiPaidTier.first())
        assertTrue(settings.aiFreeTierNoticeSeen.first())
        assertEquals(limit, settings.aiDailyLimit.first())
        settings.setAiDailyLimit(null)
        assertNull(settings.aiDailyLimit.first())
    }
}
