package io.github.hamidbahreini.remember.ui.screens.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.repositories.GoalStatus
import io.github.hamidbahreini.remember.data.repositories.StatsSummary
import io.github.hamidbahreini.remember.data.stats.StudyStats
import io.github.hamidbahreini.remember.settings.GoalKind
import io.github.hamidbahreini.remember.ui.components.currentLocale
import io.github.hamidbahreini.remember.ui.components.inOwnDirection
import io.github.hamidbahreini.remember.ui.components.localizedNumber
import io.github.hamidbahreini.remember.ui.screens.home.labelRes
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DecimalStyle
import kotlin.math.roundToInt

/**
 * Statistics (SPEC §5.6): today against my goal and my streak, the minutes I studied per day, the work of
 * the next 14 days, true retention per deck, and my cards by state.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(state: StatsUiState, onChooseLanguage: (DeckLanguage?) -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.stats_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { innerPadding ->
        val summary = state.summary ?: return@Scaffold // still counting
        Column(
            modifier = Modifier.fillMaxSize().padding(innerPadding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TodayCard(summary.goal)
            if (summary.languages.size > 1) LanguageChips(summary, onChooseLanguage)
            History(summary)
            Forecast(summary)
            RetentionSection(summary)
            CardsSection(summary)
        }
    }
}

/** "12 min", or "under 1 min" for a little, in the digits of the app language. */
@Composable
internal fun minutesText(minutes: Double): String = when {
    minutes <= 0.0 -> stringResource(R.string.stats_minutes, localizedNumber(0))
    minutes < 1.0 -> stringResource(R.string.stats_under_a_minute)
    else -> stringResource(R.string.stats_minutes, localizedNumber(minutes.roundToInt()))
}

/** Today's goal as one line: met, or what is left. */
@Composable
internal fun goalText(goal: GoalStatus): String = when {
    goal.met -> stringResource(R.string.goal_met)
    goal.goal.kind == GoalKind.Minutes ->
        stringResource(R.string.goal_minutes_progress, localizedNumber((goal.millisToday / 60_000).toInt()), localizedNumber(goal.goal.minutes))
    goal.cardsLeft == 0 -> stringResource(R.string.goal_nothing_yet)
    else -> pluralStringResource(R.plurals.goal_cards_left, goal.cardsLeft, localizedNumber(goal.cardsLeft))
}

@Composable
internal fun streakText(goal: GoalStatus): String =
    if (goal.streak == 0) stringResource(R.string.streak_none) else pluralStringResource(R.plurals.streak_days, goal.streak, localizedNumber(goal.streak))

@Composable
private fun dayText(date: LocalDate): String =
    DateTimeFormatter.ofPattern("EEE d MMM", currentLocale).withDecimalStyle(DecimalStyle.of(currentLocale)).format(date)

@Composable
private fun TodayCard(goal: GoalStatus) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.stats_today), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(goalText(goal), style = MaterialTheme.typography.titleLarge)
            Text(
                text = pluralStringResource(R.plurals.stats_cards_studied, goal.answersToday, localizedNumber(goal.answersToday)) + " · " + minutesText(goal.millisToday / 60_000.0),
                style = MaterialTheme.typography.bodyLarge,
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Text(streakText(goal), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text(
                text = stringResource(if (goal.goal.restDay) R.string.streak_help_rest else R.string.streak_help_strict),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LanguageChips(summary: StatsSummary, onChoose: (DeckLanguage?) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = summary.language == null, onClick = { onChoose(null) }, label = { Text(stringResource(R.string.stats_all_languages)) })
        for (language in summary.languages) {
            FilterChip(selected = summary.language == language, onClick = { onChoose(language) }, label = { Text(stringResource(language.labelRes)) })
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

/** The minutes I studied on each of the last 14 days. Tapping a day shows its numbers. */
@Composable
private fun History(summary: StatsSummary) {
    SectionTitle(stringResource(R.string.stats_history))
    var selected by remember(summary.days.size) { mutableIntStateOf(summary.days.lastIndex) }
    val day = summary.days.getOrNull(selected) ?: return
    val descriptions = summary.days.map { stringResource(R.string.stats_bar_description, dayText(it.date), minutesText(it.minutes)) }
    BarChart(
        values = summary.days.map { it.minutes }, selected = selected, onSelect = { selected = it }, descriptions = descriptions,
        firstLabel = dayText(summary.days.first().date), lastLabel = dayText(summary.days.last().date),
    )
    Text(
        text = stringResource(
            R.string.stats_day_detail, dayText(day.date), minutesText(day.minutes),
            pluralStringResource(R.plurals.stats_cards_studied, day.answers, localizedNumber(day.answers)),
        ),
        style = MaterialTheme.typography.bodyLarge,
    )
    val pace = summary.secondsPerAnswer
    Text(
        text = if (pace == null) stringResource(R.string.stats_no_pace)
        else stringResource(R.string.stats_pace, NumberFormat.getNumberInstance(currentLocale).apply { maximumFractionDigits = 1 }.format(pace)),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** The expected minutes of work for today and the next 13 days, with the 30-minute line when a day comes near it. */
@Composable
private fun Forecast(summary: StatsSummary) {
    SectionTitle(stringResource(R.string.stats_forecast))
    var selected by remember(summary.forecast.size) { mutableIntStateOf(0) }
    val day = summary.forecast.getOrNull(selected) ?: return
    val descriptions = summary.forecast.map { stringResource(R.string.stats_bar_description, dayText(it.date), minutesText(it.minutes)) }
    BarChart(
        values = summary.forecast.map { it.minutes }, selected = selected, onSelect = { selected = it }, descriptions = descriptions,
        firstLabel = dayText(summary.forecast.first().date), lastLabel = dayText(summary.forecast.last().date),
        limit = StudyStats.HeavyDaySeconds / 60.0, limitLabel = stringResource(R.string.stats_forecast_limit),
    )
    Text(
        text = stringResource(
            R.string.stats_forecast_detail, dayText(day.date), minutesText(day.minutes),
            pluralStringResource(R.plurals.stats_forecast_reviews, day.reviews, localizedNumber(day.reviews)),
            pluralStringResource(R.plurals.stats_forecast_new, day.newCards, localizedNumber(day.newCards)),
        ),
        style = MaterialTheme.typography.bodyLarge,
    )
    summary.heavyDay?.let { heavy ->
        Text(
            text = stringResource(R.string.stats_forecast_heavy, dayText(heavy.date), minutesText(heavy.minutes)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.tertiaryContainer, RoundedCornerShape(12.dp)).padding(12.dp),
        )
    }
    Text(stringResource(R.string.stats_forecast_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * One series as thin bars on a common baseline. The chosen bar is in the full colour, the others paler; values
 * are read below the chart as text. [limit] draws a dashed line with its label when the bars come near it.
 */
@Composable
private fun BarChart(
    values: List<Double>,
    selected: Int,
    onSelect: (Int) -> Unit,
    descriptions: List<String>,
    firstLabel: String,
    lastLabel: String,
    limit: Double? = null,
    limitLabel: String = "",
) {
    val highest = values.maxOrNull() ?: 0.0
    val showLimit = limit != null && highest >= limit * 0.6
    val top = maxOf(highest, if (showLimit) limit * 1.1 else 0.0, 1.0)
    val barColor = MaterialTheme.colorScheme.primary
    val lineColor = MaterialTheme.colorScheme.outline
    Column {
        if (showLimit) Text(limitLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(
            modifier = Modifier.fillMaxWidth().height(120.dp).drawBehind {
                // The baseline, and the limit as a dashed line.
                drawLine(lineColor, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
                if (showLimit) {
                    val y = size.height * (1f - (limit / top).toFloat())
                    drawLine(lineColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
                }
            },
            verticalAlignment = Alignment.Bottom,
        ) {
            values.forEachIndexed { index, value ->
                val description = descriptions[index]
                Box(
                    modifier = Modifier.weight(1f).fillMaxHeight().clickable { onSelect(index) }.semantics { contentDescription = description },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    // A day with a little study still shows a sliver; a day without shows nothing.
                    val fraction = if (value <= 0.0) 0f else (value / top).toFloat().coerceIn(0.02f, 1f)
                    Box(
                        Modifier.fillMaxWidth(0.6f).fillMaxHeight(fraction)
                            .background(barColor.copy(alpha = if (index == selected) 1f else 0.45f), RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)),
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(firstLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(lastLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun RetentionSection(summary: StatsSummary) {
    SectionTitle(stringResource(R.string.stats_retention))
    Text(stringResource(R.string.stats_retention_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val overall = summary.retention.percent
    if (overall == null) {
        Text(stringResource(R.string.stats_retention_none), style = MaterialTheme.typography.bodyLarge)
        return
    }
    @Composable
    fun line(name: String, depth: Int, percent: Int, reviews: Int, strong: Boolean = false) {
        Row(Modifier.fillMaxWidth().padding(start = (16 * depth).dp), verticalAlignment = Alignment.CenterVertically) {
            // The name keeps its own writing direction, but stays on the side where the line starts.
            Text(
                text = name,
                style = (if (strong) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge).inOwnDirection,
                textAlign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left,
                modifier = Modifier.weight(1f),
            )
            Text(pluralStringResource(R.plurals.stats_retention_value, reviews, localizedNumber(percent), localizedNumber(reviews)), style = MaterialTheme.typography.bodyLarge)
        }
    }
    line(stringResource(R.string.stats_retention_all), 0, overall, summary.retention.reviews, strong = true)
    for (deck in summary.retentionByDeck) line(deck.title, deck.depth, deck.retention.percent ?: 0, deck.retention.reviews)
}

@Composable
private fun CardsSection(summary: StatsSummary) {
    SectionTitle(stringResource(R.string.stats_cards))
    val counts = summary.cards
    for ((label, count) in listOf(
        R.string.count_new to counts.new, R.string.count_learning to counts.learning,
        R.string.count_review to counts.review, R.string.browse_state_suspended to counts.suspended,
    )) {
        Text(stringResource(R.string.stats_cards_line, stringResource(label), localizedNumber(count)), style = MaterialTheme.typography.bodyLarge)
    }
}
