package io.github.hamidbahreini.remember.ai

import io.github.hamidbahreini.remember.data.dao.UsageDao
import io.github.hamidbahreini.remember.data.entities.AiFeature
import io.github.hamidbahreini.remember.data.entities.AiOutcome
import io.github.hamidbahreini.remember.data.entities.UsageRecordEntity
import io.github.hamidbahreini.remember.settings.AppSettings
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow

/** The calls of a group (a feature, a model, the month): how many, how many got no answer, their tokens and cost. */
data class UsageLine(
    val calls: Int = 0,
    val failed: Int = 0,
    val tokensIn: Long = 0,
    val tokensOut: Long = 0,
    val costMicroUsd: Long = 0,
)

/**
 * This month's AI use (SPEC §6.2), since [since], the first day of the month in Pacific time, like Google's billing.
 *
 * @property paidMicroUsd the estimated cost of the calls made with a key marked as paid: what the budget counts
 * @property unpriced models with calls this month that the price table has no price for: their calls count as $0
 */
data class MonthUsage(
    val since: LocalDate,
    val total: UsageLine,
    val byFeature: List<Pair<AiFeature, UsageLine>>,
    val byModel: List<Pair<String, UsageLine>>,
    val paidMicroUsd: Long,
    val unpriced: List<String>,
) {
    companion object {
        /**
         * The use of [records], each call priced with [prices] at its own day (so a price changed on a set date counts
         * from that date), or, for a model the table has no price for, at the cost estimated when it was made.
         */
        fun of(since: LocalDate, records: List<UsageRecordEntity>, prices: PriceTable): MonthUsage {
            val unpriced = mutableSetOf<String>()
            val costs = records.map { record ->
                prices.estimateMicroUsd(record.provider, record.model, record.at, record.tokensIn, record.tokensOut, record.tokensCached)
                    ?: record.estCostMicroUsd.also { if (it == 0L && record.tokensIn + record.tokensOut > 0) unpriced += record.model }
            }
            val priced = records.zip(costs)
            fun line(rows: List<Pair<UsageRecordEntity, Long>>) = UsageLine(
                calls = rows.size,
                failed = rows.count { it.first.outcome == AiOutcome.Failed },
                tokensIn = rows.sumOf { it.first.tokensIn },
                tokensOut = rows.sumOf { it.first.tokensOut },
                costMicroUsd = rows.sumOf { it.second },
            )
            return MonthUsage(
                since = since,
                total = line(priced),
                byFeature = AiFeature.entries.mapNotNull { feature ->
                    priced.filter { it.first.feature == feature }.takeIf { it.isNotEmpty() }?.let { feature to line(it) }
                },
                byModel = priced.groupBy { it.first.model }.map { (model, rows) -> model to line(rows) }
                    .sortedWith(compareByDescending<Pair<String, UsageLine>> { it.second.costMicroUsd }.thenByDescending { it.second.calls }.thenBy { it.first }),
                paidMicroUsd = priced.filter { it.first.paidTier }.sumOf { it.second },
                unpriced = unpriced.sorted(),
            )
        }
    }
}

/**
 * The monthly budget (SPEC §6.2): it counts only on the paid tier (on the free tier nothing is charged), and a budget
 * of 0 means none. At 80 % the chat warns; at 100 % a question is asked only after "Ask anyway".
 *
 * @property usd the budget in US dollars a month
 * @property spentMicroUsd this month's estimated cost of the calls made on the paid tier
 */
data class Budget(val paidTier: Boolean, val usd: Int, val spentMicroUsd: Long) {
    val applies: Boolean get() = paidTier && usd > 0

    /** How much of the budget is used, in percent (rounded down); 0 when there is none. */
    val percent: Int get() = if (usd <= 0) 0 else (spentMicroUsd * 100 / (usd * MicroUsdPerUsd)).toInt()

    val usedUp: Boolean get() = applies && spentMicroUsd >= usd * MicroUsdPerUsd

    /** 80 % or more is used, but not all of it. */
    val warning: Boolean get() = applies && !usedUp && percent >= WarningPercent

    companion object {
        const val WarningPercent = 80
        const val MicroUsdPerUsd = 1_000_000L
    }
}

/** This month's AI use and the budget, from the usage records (SPEC §6.2). */
@Singleton
class AiSpending @Inject constructor(private val usage: UsageDao, private val settings: AppSettings, private val clock: Clock) {

    /** This month's use, kept up to date. */
    fun month(): Flow<MonthUsage> = flow {
        val start = billingMonthStart(clock.instant())
        emitAll(combine(usage.observeSince(start.toInstant()), settings.aiPrices) { records, prices -> MonthUsage.of(start.toLocalDate(), records, prices) })
    }

    /** The budget and how much of it this month's use takes, kept up to date. */
    fun budget(): Flow<Budget> = combine(month(), settings.aiPaidTier, settings.aiMonthlyBudgetUsd) { month, paid, usd -> Budget(paid, usd, month.paidMicroUsd) }

    /** The budget now, for a question about to be asked. */
    suspend fun budgetNow(): Budget {
        val start = billingMonthStart(clock.instant())
        val month = MonthUsage.of(start.toLocalDate(), usage.since(start.toInstant()), settings.aiPrices.first())
        return Budget(settings.aiPaidTier.first(), settings.aiMonthlyBudgetUsd.first(), month.paidMicroUsd)
    }
}
