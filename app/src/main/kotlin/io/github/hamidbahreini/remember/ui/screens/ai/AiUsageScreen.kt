package io.github.hamidbahreini.remember.ui.screens.ai

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.ai.Budget
import io.github.hamidbahreini.remember.ai.MonthUsage
import io.github.hamidbahreini.remember.ai.UsageLine
import io.github.hamidbahreini.remember.data.entities.AiFeature
import io.github.hamidbahreini.remember.ui.components.Dates
import io.github.hamidbahreini.remember.ui.components.currentLocale
import io.github.hamidbahreini.remember.ui.components.localizedCount
import io.github.hamidbahreini.remember.ui.components.localizedNumber
import io.github.hamidbahreini.remember.ui.components.usdMicroText
import io.github.hamidbahreini.remember.ui.components.usdText
import io.github.hamidbahreini.remember.ui.screens.settings.SectionTitle

/** Settings → AI → Usage: what the screen shows. [usage] and [budget] are null until known. */
data class AiUsageUiState(val usage: MonthUsage? = null, val budget: Budget? = null)

/**
 * Settings → AI → Usage (SPEC §6.2): this month's AI calls, tokens and estimated cost, by feature and by model, and on
 * the paid tier how much of the budget they take. The month and each call's price follow Google's billing (Pacific
 * time).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiUsageScreen(state: AiUsageUiState, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.ai_usage_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            val usage = state.usage
            val budget = state.budget
            if (usage != null && budget != null) {
                Note(stringResource(R.string.ai_usage_since, Dates.gregorian(usage.since, currentLocale)))
                SectionTitle(stringResource(R.string.ai_usage_this_month))
                if (usage.total.calls == 0) {
                    Note(stringResource(R.string.ai_usage_none))
                } else {
                    Totals(usage, budget)
                    for (model in usage.unpriced) {
                        Note(stringResource(R.string.ai_usage_unpriced, "\u2066$model\u2069"), MaterialTheme.colorScheme.error)
                    }
                    Divider()
                    SectionTitle(stringResource(R.string.ai_usage_by_feature))
                    for ((feature, line) in usage.byFeature) UsageRow(featureName(feature), line)
                    Divider()
                    SectionTitle(stringResource(R.string.ai_usage_by_model))
                    // Model names are English: isolated, so they keep their order in Persian.
                    for ((model, line) in usage.byModel) UsageRow("\u2066$model\u2069", line)
                }
            }
        }
    }
}

/** The month's cost: against the budget on the paid tier, else what it would cost there; then the number of calls. */
@Composable
private fun Totals(usage: MonthUsage, budget: Budget) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        val spent = usdMicroText(budget.spentMicroUsd)
        when {
            budget.applies -> {
                Text(stringResource(R.string.ai_usage_budget_line, spent, usdText(budget.usd.toDouble())), style = MaterialTheme.typography.titleLarge)
                val alarm = budget.usedUp || budget.warning
                LinearProgressIndicator(
                    progress = { (budget.percent / 100f).coerceIn(0f, 1f) },
                    color = if (alarm) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                )
                Text(
                    if (budget.usedUp) stringResource(R.string.ai_usage_budget_used_up) else stringResource(R.string.ai_usage_budget_percent, localizedNumber(budget.percent)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (alarm) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            budget.paidTier -> Text(stringResource(R.string.ai_usage_paid_no_budget, spent), style = MaterialTheme.typography.titleMedium)
            else -> {
                Text(stringResource(R.string.ai_usage_free_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.ai_usage_free_estimate, usdMicroText(usage.total.costMicroUsd)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(callsText(usage.total), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
    }
}

/** One feature or model: its calls and tokens, and its estimated cost at the end of the line. */
@Composable
private fun UsageRow(name: String, line: UsageLine) {
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            Text(callsText(line), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                stringResource(R.string.ai_usage_tokens, localizedCount(line.tokensIn), localizedCount(line.tokensOut)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(costText(line.costMicroUsd), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp))
    }
}

/** "12 calls", or "12 calls, 3 without an answer". */
@Composable
private fun callsText(line: UsageLine): String {
    val calls = pluralStringResource(R.plurals.ai_usage_calls, line.calls, localizedCount(line.calls.toLong()))
    return if (line.failed == 0) calls else stringResource(R.string.ai_usage_calls_failed, calls, localizedCount(line.failed.toLong()))
}

/** An estimated cost: "$0.00" for nothing, "under $0.001" for less than that, else "≈ $0.042". */
@Composable
private fun costText(microUsd: Long): String = when {
    microUsd == 0L -> usdText(0.0)
    microUsd < 1_000 -> stringResource(R.string.ask_ai_cost_below, usdText(0.001))
    else -> stringResource(R.string.ask_ai_cost, usdMicroText(microUsd))
}

@Composable
private fun featureName(feature: AiFeature): String = stringResource(
    when (feature) {
        AiFeature.AskAi -> R.string.ai_feature_ask_ai
        AiFeature.CheckSentence -> R.string.ai_feature_check_sentence
        AiFeature.ThreadSummary -> R.string.ai_feature_thread_summary
        AiFeature.TestConnection -> R.string.ai_test_connection
    },
)

@Composable
private fun Note(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = color, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
}

@Composable
private fun Divider() = HorizontalDivider(modifier = Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
