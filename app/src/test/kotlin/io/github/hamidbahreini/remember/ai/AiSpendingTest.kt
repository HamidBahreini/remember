package io.github.hamidbahreini.remember.ai

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.AiFeature
import io.github.hamidbahreini.remember.data.entities.AiOutcome
import io.github.hamidbahreini.remember.data.entities.AiProvider
import io.github.hamidbahreini.remember.data.entities.UsageRecordEntity
import io.github.hamidbahreini.remember.data.testDatabase
import io.github.hamidbahreini.remember.settings.AppSettings
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** This month's AI use and the monthly budget (SPEC §6.2). */
@RunWith(RobolectricTestRunner::class)
class AiSpendingTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val database: RememberDatabase = testDatabase()
    private val settings = AppSettings(PreferenceDataStoreFactory.create { File(context.cacheDir, "settings-${System.nanoTime()}.preferences_pb") })

    /** Mid-December 2026. */
    private val clock = Clock.fixed(Instant.parse("2026-12-15T12:00:00Z"), ZoneOffset.UTC)
    private val spending = AiSpending(database.usageDao(), settings, clock)

    @After
    fun close() = database.close()

    private fun record(
        at: String,
        model: String = "gemini-3.8-flash",
        feature: AiFeature = AiFeature.AskAi,
        tokensIn: Long = 1_000_000,
        tokensOut: Long = 0,
        cost: Long = 0,
        paid: Boolean = false,
        outcome: AiOutcome = AiOutcome.Complete,
    ) = UsageRecordEntity(
        provider = AiProvider.Gemini,
        model = model,
        feature = feature,
        tokensIn = tokensIn,
        tokensOut = tokensOut,
        estCostMicroUsd = cost,
        paidTier = paid,
        outcome = outcome,
        at = Instant.parse(at),
    )

    @Test
    fun `the month starts at midnight Pacific time, like Google's billing`() = runBlocking {
        val usage = database.usageDao()
        usage.insert(record("2026-12-01T07:59:59Z")) // still November 30 in California
        usage.insert(record("2026-12-01T08:00:00Z"))
        val month = spending.month().first()
        assertEquals(LocalDate.parse("2026-12-01"), month.since)
        assertEquals(1, month.total.calls)
    }

    @Test
    fun `each call is priced at its own day, with the prices as they are now`() {
        val month = MonthUsage.of(
            LocalDate.parse("2026-12-01"),
            listOf(
                record("2026-12-31T20:00:00Z", cost = 1), // the cost stored then doesn't count when the table has a price
                record("2027-01-01T20:00:00Z"),
            ),
            PriceTable.Default,
        )
        // 1M input tokens of gemini-3.8-flash: $0.75 until December 31, 2026, $1.50 from January 1, 2027.
        assertEquals(2_250_000L, month.total.costMicroUsd)
    }

    @Test
    fun `features and models are counted apart, with the calls that got no answer`() {
        val month = MonthUsage.of(
            LocalDate.parse("2026-12-01"),
            listOf(
                record("2026-12-02T10:00:00Z", tokensIn = 1_000, tokensOut = 2_000),
                record("2026-12-02T11:00:00Z", tokensIn = 0, outcome = AiOutcome.Failed),
                record("2026-12-03T10:00:00Z", model = "gemini-3.5-flash-lite", feature = AiFeature.CheckSentence, tokensIn = 3_000, tokensOut = 4_000),
                record("2026-12-03T11:00:00Z", feature = AiFeature.TestConnection, tokensIn = 10, tokensOut = 1),
            ),
            PriceTable.Default,
        )
        assertEquals(UsageLine(calls = 4, failed = 1, tokensIn = 4_010, tokensOut = 6_001, costMicroUsd = 8_250 + 10_900 + 11), month.total)
        assertEquals(listOf(AiFeature.AskAi, AiFeature.CheckSentence, AiFeature.TestConnection), month.byFeature.map { it.first })
        assertEquals(UsageLine(calls = 2, failed = 1, tokensIn = 1_000, tokensOut = 2_000, costMicroUsd = 8_250), month.byFeature.first().second)
        // The most expensive model first.
        assertEquals(listOf("gemini-3.5-flash-lite", "gemini-3.8-flash"), month.byModel.map { it.first })
        assertEquals(UsageLine(calls = 3, failed = 1, tokensIn = 1_010, tokensOut = 2_001, costMicroUsd = 8_261), month.byModel.last().second)
        assertTrue(month.unpriced.isEmpty())
    }

    @Test
    fun `a model the table has no price for keeps the cost estimated when it was asked, or is named as unpriced`() {
        val month = MonthUsage.of(
            LocalDate.parse("2026-12-01"),
            listOf(
                record("2026-12-02T10:00:00Z", model = "gemini-4-hydrogen"),
                record("2026-12-02T11:00:00Z", model = "gemini-3.8-flash-001", cost = 1_234), // priced as the model asked for
                record("2026-12-02T12:00:00Z", model = "gemini-9", tokensIn = 0, outcome = AiOutcome.Failed), // nothing to price
            ),
            PriceTable.Default,
        )
        assertEquals(1_234L, month.total.costMicroUsd)
        assertEquals(listOf("gemini-4-hydrogen"), month.unpriced)
    }

    @Test
    fun `only calls made on the paid tier count against the budget`() = runBlocking {
        val usage = database.usageDao()
        usage.insert(record("2026-12-02T10:00:00Z", paid = true)) // $0.75
        usage.insert(record("2026-12-03T10:00:00Z", paid = false)) // $0.75, not charged
        settings.setAiPaidTier(true)
        settings.setAiMonthlyBudgetUsd(1)

        val month = spending.month().first()
        assertEquals(1_500_000L, month.total.costMicroUsd)
        assertEquals(750_000L, month.paidMicroUsd)
        val budget = spending.budget().first()
        assertEquals(Budget(paidTier = true, usd = 1, spentMicroUsd = 750_000), budget)
        assertEquals(budget, spending.budgetNow())
        assertEquals(75, budget.percent)
        assertFalse(budget.warning)
    }

    @Test
    fun `the budget warns from 80 percent and is used up at 100, only on the paid tier, and 0 means none`() {
        fun budget(spent: Long, paid: Boolean = true, usd: Int = 10) = Budget(paid, usd, spent)
        assertFalse(budget(7_999_999).warning)
        assertEquals(79, budget(7_999_999).percent)
        assertTrue(budget(8_000_000).warning)
        assertFalse(budget(8_000_000).usedUp)
        assertTrue(budget(9_999_999).warning)
        assertTrue(budget(10_000_000).usedUp)
        assertFalse("used up is no longer a warning", budget(10_000_000).warning)
        assertFalse(budget(20_000_000, paid = false).usedUp)
        assertFalse(budget(20_000_000, paid = false).warning)
        assertFalse(budget(5, usd = 0).applies)
        assertFalse(budget(5, usd = 0).usedUp)
    }
}
