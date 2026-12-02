package io.github.hamidbahreini.remember.screenshots

import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.repositories.GoalStatus
import io.github.hamidbahreini.remember.data.repositories.StatsSummary
import io.github.hamidbahreini.remember.data.stats.CardCounts
import io.github.hamidbahreini.remember.data.stats.DayStudy
import io.github.hamidbahreini.remember.data.stats.DeckRetention
import io.github.hamidbahreini.remember.data.stats.ForecastDay
import io.github.hamidbahreini.remember.data.stats.Retention
import io.github.hamidbahreini.remember.settings.DailyGoal
import io.github.hamidbahreini.remember.settings.GoalKind
import io.github.hamidbahreini.remember.ui.screens.stats.StatsScreen
import io.github.hamidbahreini.remember.ui.screens.stats.StatsUiState
import java.time.LocalDate
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A tall screen, so that the whole page is in one image. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h1700dp-420dpi")
class StatsScreenshotTest(private val variant: ScreenshotVariant) {
    private val today = LocalDate.of(2026, 12, 1)
    private val minutes = listOf(12, 0, 18, 22, 9, 14, 0, 16, 21, 25, 11, 19, 23, 8)
    private val days = minutes.mapIndexed { index, m -> DayStudy(today.minusDays(13L - index), answers = m * 7, millis = m * 60_000L) }
    private fun forecast(perDay: List<Int>) = perDay.mapIndexed { index, m ->
        ForecastDay(today.plusDays(index.toLong()), reviews = m * 5, newCards = if (index < 4) 15 else 0, seconds = m * 60L)
    }

    private val summary = StatsSummary(
        language = null, languages = listOf(DeckLanguage.French, DeckLanguage.English),
        goal = GoalStatus(DailyGoal(), met = false, cardsLeft = 23, answersToday = 56, millisToday = 8 * 60_000L, streak = 12),
        days = days, secondsPerAnswer = 8.4,
        retention = Retention(412, 367),
        retentionByDeck = listOf(
            DeckRetention(1, "English", 0, Retention(60, 57)), DeckRetention(2, "Français", 0, Retention(352, 310)),
            DeckRetention(3, "Grammaire", 1, Retention(200, 171)), DeckRetention(4, "01 être & avoir (présent)", 2, Retention(200, 171)),
        ),
        forecast = forecast(listOf(14, 18, 21, 24, 16, 12, 11, 9, 13, 8, 7, 9, 6, 5)), heavyDay = null,
        cards = CardCounts(new = 310, learning = 12, review = 248, suspended = 4),
    )

    private fun stats(name: String, state: StatsUiState) = captureScreen(name, variant) {
        StatsScreen(state = state, onChooseLanguage = {}, onBack = {})
    }

    @Test
    fun `statistics with a streak`() = stats("stats", StatsUiState(summary))

    @Test
    fun `heavy days ahead and a minutes goal that is met`() {
        val heavy = forecast(listOf(22, 31, 38, 42, 35, 27, 24, 20, 18, 16, 15, 13, 12, 10))
        stats(
            "stats_heavy",
            StatsUiState(
                summary.copy(
                    language = DeckLanguage.French,
                    goal = GoalStatus(DailyGoal(GoalKind.Minutes, minutes = 20, restDay = false), met = true, cardsLeft = 40, answersToday = 150, millisToday = 21 * 60_000L, streak = 1),
                    forecast = heavy, heavyDay = heavy[3],
                ),
            ),
        )
    }

    @Test
    fun `a new learner`() = stats(
        "stats_empty",
        StatsUiState(
            summary.copy(
                goal = GoalStatus(DailyGoal(), met = false, cardsLeft = 15, answersToday = 0, millisToday = 0, streak = 0),
                days = days.map { it.copy(answers = 0, millis = 0) }, secondsPerAnswer = null, retention = Retention(0, 0), retentionByDeck = emptyList(),
                forecast = forecast(listOf(8, 8, 9, 9, 3, 2, 2, 1, 1, 1, 1, 0, 0, 0)), cards = CardCounts(new = 58),
            ),
        ),
    )

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun variants(): List<ScreenshotVariant> = ScreenshotVariant.all
    }
}
