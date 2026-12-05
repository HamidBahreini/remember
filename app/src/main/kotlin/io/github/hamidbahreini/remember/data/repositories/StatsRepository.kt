package io.github.hamidbahreini.remember.data.repositories

import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.CardEntity
import io.github.hamidbahreini.remember.data.entities.DeckConfigEntity
import io.github.hamidbahreini.remember.data.entities.DeckEntity
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.stats.Answer
import io.github.hamidbahreini.remember.data.stats.CardCounts
import io.github.hamidbahreini.remember.data.stats.DayStudy
import io.github.hamidbahreini.remember.data.stats.DeckRetention
import io.github.hamidbahreini.remember.data.stats.ForecastDay
import io.github.hamidbahreini.remember.data.stats.ForecastDeck
import io.github.hamidbahreini.remember.data.stats.Retention
import io.github.hamidbahreini.remember.data.stats.StatsCard
import io.github.hamidbahreini.remember.data.stats.Streak
import io.github.hamidbahreini.remember.data.stats.StudyStats
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.settings.DailyGoal
import io.github.hamidbahreini.remember.settings.GoalKind
import io.github.hamidbahreini.remember.srs.CardState
import io.github.hamidbahreini.remember.srs.Fsrs6Scheduler
import io.github.hamidbahreini.remember.srs.Rating
import io.github.hamidbahreini.remember.srs.Reviewer
import io.github.hamidbahreini.remember.srs.StudyCalendar
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

/**
 * Today against my daily goal.
 *
 * @property met true once the goal was met today (it stays true for the day)
 * @property cardsLeft what still stands between me and "today's cards" in all decks: today's new cards that I haven't
 *   seen yet and the reviews due today. Cards in their short learning steps (minutes) don't count.
 * @property streak study days in a row on which the goal was met
 */
data class GoalStatus(val goal: DailyGoal, val met: Boolean, val cardsLeft: Int, val answersToday: Int, val millisToday: Long, val streak: Int)

/**
 * The statistics screen (SPEC §5.6). Everything but [goal] is for [language] only, if one is chosen.
 *
 * @property secondsPerAnswer my average time per card over the last 30 days; null without answers
 * @property heavyDay the day of the forecast with the most work, if that is more than 30 minutes and new cards
 *   are part of the forecast (then fewer new cards a day would help)
 * @property languages the languages that have decks, for the choice at the top
 */
data class StatsSummary(
    val language: DeckLanguage?,
    val languages: List<DeckLanguage>,
    val goal: GoalStatus,
    val days: List<DayStudy>,
    val secondsPerAnswer: Double?,
    val retention: Retention,
    val retentionByDeck: List<DeckRetention>,
    val forecast: List<ForecastDay>,
    val heavyDay: ForecastDay?,
    val cards: CardCounts,
)

/** Statistics, the daily goal and the streak (SPEC §5.6). All of it is read from the review log and the cards. */
@Singleton
class StatsRepository @Inject constructor(
    private val database: RememberDatabase,
    private val study: StudyRepository,
    private val settings: AppSettings,
    private val calendars: StudyCalendarProvider,
    private val clock: Clock,
) {
    private val logs get() = database.reviewLogDao()

    /** Emits after everything that can change the numbers: an answer, a changed card or deck, the goal settings. */
    fun observeChanges(): Flow<Unit> =
        combine(study.observeStudyChanges(), logs.observeChanges(), settings.dailyGoal, settings.goalMetDays) { _, _, _, _ -> }

    /**
     * Where I stand today. If the goal is met now, the day is remembered as a goal day: a day counts by the goal
     * that was set on that day, also if I change the goal later.
     *
     * - "Today's cards": I answered at least one card today, every review due today at least once, and every one of
     *   today's new cards at least once. Cards still in their short learning steps (minutes, for example after "Hard"
     *   or "Again") don't hold the day back: they come back later today, but the goal and the streak don't wait.
     *   Changed on 2026-12-05; before, they had to be finished too.
     * - "Minutes": I studied at least that long today.
     */
    suspend fun goalStatus(): GoalStatus {
        val now = now()
        val calendar = calendars.calendar()
        val today = calendar.studyDate(now)
        val goal = settings.dailyGoal.first()
        val answers = logs.since(calendar.dayStart(now))
        val millis = answers.sumOf { it.durationMs }
        val counts = study.deckCounts()
        val cardsLeft = database.deckDao().all().filter { "::" !in it.name }.sumOf { deck ->
            counts[deck.id]?.let { it.newCards + it.reviews } ?: 0
        }
        val metNow = when (goal.kind) {
            GoalKind.Cards -> answers.isNotEmpty() && cardsLeft == 0
            GoalKind.Minutes -> millis >= goal.minutes * 60_000L
        }
        var metDays = settings.goalMetDays.first()
        if (metNow && today !in metDays) {
            settings.markGoalMet(today)
            metDays = metDays + today
        }
        return GoalStatus(goal, today in metDays, cardsLeft, answers.size, millis, Streak.count(metDays, today, goal.restDay))
    }

    suspend fun summary(language: DeckLanguage? = null): StatsSummary {
        val now = now()
        val calendar = calendars.calendar()
        val today = calendar.studyDate(now)
        val allDecks = database.deckDao().all()
        val decks = allDecks.filter { language == null || it.language == language }
        val deckIds = decks.map { it.id }.toSet()
        val allCards = database.cardDao().all()
        val cards = allCards.filter { it.deckId in deckIds }
        val deckOfCard = allCards.associate { it.id to it.deckId }

        val since = calendar.dayStart(now).minus((StudyStats.RetentionDays - 1).toLong(), ChronoUnit.DAYS)
        val answers = logs.since(since)
            .map { Answer(it.reviewedAt, it.durationMs, it.rating, it.stateBefore, it.cardId?.let(deckOfCard::get)) }
            // Answers to cards that were deleted since have no deck: they count for "all languages" only.
            .filter { language == null || it.deckId in deckIds }

        val retentionByDeck = decks.sortedBy { it.name.lowercase() }.mapNotNull { deck ->
            val family = decks.filter { it.id == deck.id || it.name.startsWith(deck.name + "::") }.map { it.id }.toSet()
            val retention = StudyStats.retention(answers.filter { it.deckId in family })
            if (retention.reviews == 0) null else DeckRetention(deck.id, deck.name.substringAfterLast("::"), deck.name.split("::").size - 1, retention)
        }

        val counts = study.deckCounts()
        val presets = database.deckConfigDao().all().associateBy { it.id }
        val topDecks = decks.filter { "::" !in it.name }
        val forecastDecks = topDecks.map { deck ->
            val family = allDecks.filter { it.id == deck.id || it.name.startsWith(deck.name + "::") }.map { it.id }.toSet()
            val preset = presets.getValue(deck.configId)
            ForecastDeck(
                newWaiting = allCards.count { it.deckId in family && !it.suspended && it.state == CardState.New },
                newPerDay = preset.newPerDay,
                newLeftToday = counts[deck.id]?.newCards ?: 0,
                answersPerNewCard = preset.learningSteps.size + 1,
                laterReviews = laterReviews(preset, calendar, now),
            )
        }
        val leftToday = topDecks.sumOf { deck -> counts[deck.id]?.let { it.learning + it.reviews } ?: 0 }
        val measured = StudyStats.secondsPerAnswer(answers)
        val pace = measured?.takeIf { answers.size >= MinAnswersForPace } ?: StudyStats.DefaultSecondsPerAnswer
        val forecast = StudyStats.forecast(cards.map { it.forStats() }, forecastDecks, leftToday, pace, calendar, now)
        val heaviest = forecast.maxByOrNull { it.seconds }

        return StatsSummary(
            language = language,
            languages = allDecks.map { it.language }.distinct().sortedBy { it.ordinal },
            goal = goalStatus(),
            days = StudyStats.days(answers, calendar, today),
            secondsPerAnswer = measured,
            retention = StudyStats.retention(answers),
            retentionByDeck = retentionByDeck,
            forecast = forecast,
            heavyDay = heaviest?.takeIf { it.seconds > StudyStats.HeavyDaySeconds && forecast.any { day -> day.newCards > 0 } },
            cards = StudyStats.cardCounts(cards.map { it.forStats() }),
        )
    }

    /**
     * After how many days a card that I learn now comes back, if I answer "Good" every time: the scheduler is
     * asked with the deck's own settings (without the random spread of intervals), so the forecast follows them.
     */
    private fun laterReviews(preset: DeckConfigEntity, calendar: StudyCalendar, now: Instant): List<Int> {
        val steady = preset.copy(fuzz = false)
        val reviewer = Reviewer(Fsrs6Scheduler(steady.toFsrsConfig()), steady.toStudyOptions(), calendar)
        val today = calendar.studyDate(now)
        var card = CardEntity(id = 1, noteId = 1, ord = 0, deckId = 0, due = now).toStudyCard()
        var time = now
        val days = ArrayList<Int>()
        repeat(MaxSimulatedAnswers) {
            card = reviewer.answer(card, Rating.Good, time).after
            time = card.schedule.due
            val day = ChronoUnit.DAYS.between(today, calendar.studyDate(time)).toInt()
            if (day >= StudyStats.ForecastDays) return days
            if (day >= 1) days += day
        }
        return days
    }

    private fun CardEntity.forStats() = StatsCard(deckId, state, due, suspended)

    private fun now(): Instant = clock.instant().truncatedTo(ChronoUnit.MILLIS)

    private companion object {
        /** With fewer answers than this in 30 days, the forecast uses a default pace instead of mine. */
        const val MinAnswersForPace = 20
        const val MaxSimulatedAnswers = 12
    }
}
