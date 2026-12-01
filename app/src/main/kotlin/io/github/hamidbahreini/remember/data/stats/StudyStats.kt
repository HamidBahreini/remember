package io.github.hamidbahreini.remember.data.stats

import io.github.hamidbahreini.remember.srs.CardState
import io.github.hamidbahreini.remember.srs.Rating
import io.github.hamidbahreini.remember.srs.StudyCalendar
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** One answer from the review log, with the deck its card is in now (null if the card was deleted). */
data class Answer(val at: Instant, val millis: Long, val rating: Rating, val stateBefore: CardState, val deckId: Long?)

/** What I studied on one study day. */
data class DayStudy(val date: LocalDate, val answers: Int, val millis: Long) {
    val minutes: Double get() = millis / 60_000.0
}

/** Of [reviews] answers to cards I had learned before, [remembered] were not "Again". */
data class Retention(val reviews: Int, val remembered: Int) {
    /** In percent; null without any review. */
    val percent: Int? get() = if (reviews == 0) null else Math.round(remembered * 100.0 / reviews).toInt()
}

/** The retention of a deck with its sub-decks. [depth] 0 is a top-level deck. */
data class DeckRetention(val deckId: Long, val title: String, val depth: Int, val retention: Retention)

/** The expected work of one day: reviews that are scheduled, new cards, and the time both take. */
data class ForecastDay(val date: LocalDate, val reviews: Int, val newCards: Int, val seconds: Long) {
    val minutes: Double get() = seconds / 60.0
}

data class CardCounts(val new: Int = 0, val learning: Int = 0, val review: Int = 0, val suspended: Int = 0) {
    val total: Int get() = new + learning + review + suspended
}

/** A card as the statistics need it. */
data class StatsCard(val deckId: Long, val state: CardState, val due: Instant, val suspended: Boolean)

/**
 * A top-level deck for the forecast.
 *
 * @property newWaiting new cards that are not suspended, in the deck and its sub-decks
 * @property newPerDay the deck's daily limit of new cards
 * @property newLeftToday how many of them still come today
 * @property answersPerNewCard how often a new card is shown on its first day (its learning steps plus one)
 * @property laterReviews after how many days a card that I learn today comes back within the forecast, if I keep
 *   answering "Good" (asked from the scheduler, so it follows the deck's own settings)
 */
data class ForecastDeck(val newWaiting: Int, val newPerDay: Int, val newLeftToday: Int, val answersPerNewCard: Int, val laterReviews: List<Int>)

/** The numbers of the statistics screen, computed from the review log and the cards (SPEC §5.6). */
object StudyStats {
    const val ForecastDays = 14
    const val HistoryDays = 14
    const val RetentionDays = 30

    /** A day with more forecast work than this gets a hint to lower the new cards per day. */
    const val HeavyDaySeconds = 30 * 60L

    /** Used for the forecast until I have answered enough cards to measure my own pace. */
    const val DefaultSecondsPerAnswer = 10.0

    /** The last [count] study days, oldest first, also the days without study. */
    fun days(answers: List<Answer>, calendar: StudyCalendar, today: LocalDate, count: Int = HistoryDays): List<DayStudy> {
        val byDay = answers.groupBy { calendar.studyDate(it.at) }
        return (count - 1 downTo 0).map { back ->
            val date = today.minusDays(back.toLong())
            val day = byDay[date].orEmpty()
            DayStudy(date, day.size, day.sumOf { it.millis })
        }
    }

    /** The average time per answer in seconds; null without answers. */
    fun secondsPerAnswer(answers: List<Answer>): Double? =
        if (answers.isEmpty()) null else answers.sumOf { it.millis } / 1000.0 / answers.size

    /** True retention: of the cards I had learned before (state "review"), how many I still knew. */
    fun retention(answers: List<Answer>): Retention {
        val reviews = answers.filter { it.stateBefore == CardState.Review }
        return Retention(reviews.size, reviews.count { it.rating != Rating.Again })
    }

    fun cardCounts(cards: List<StatsCard>): CardCounts = CardCounts(
        new = cards.count { !it.suspended && it.state == CardState.New },
        learning = cards.count { !it.suspended && (it.state == CardState.Learning || it.state == CardState.Relearning) },
        review = cards.count { !it.suspended && it.state == CardState.Review },
        suspended = cards.count { it.suspended },
    )

    /**
     * The work of today and the next days.
     * - Today: what still waits ([leftToday] answers for reviews and learning cards), plus today's remaining new cards.
     * - Later days: the reviews that are scheduled for that day, the new cards of that day (while there are any),
     *   and the first reviews of the cards learned on the days before.
     */
    fun forecast(
        cards: List<StatsCard>,
        decks: List<ForecastDeck>,
        leftToday: Int,
        secondsPerAnswer: Double,
        calendar: StudyCalendar,
        now: Instant,
        days: Int = ForecastDays,
    ): List<ForecastDay> {
        val today = calendar.studyDate(now)
        val scheduled = IntArray(days)
        scheduled[0] = leftToday
        for (card in cards) {
            if (card.suspended || card.state == CardState.New) continue
            val day = ChronoUnit.DAYS.between(today, calendar.studyDate(card.due)).toInt()
            if (day in 1 until days) scheduled[day]++ // today and overdue cards are in leftToday already
        }
        val newCards = IntArray(days)
        val newAnswers = IntArray(days)
        val later = IntArray(days)
        for (deck in decks) {
            var waiting = deck.newWaiting
            for (day in 0 until days) {
                val learned = minOf(if (day == 0) deck.newLeftToday else deck.newPerDay, waiting).coerceAtLeast(0)
                waiting -= learned
                newCards[day] += learned
                newAnswers[day] += learned * deck.answersPerNewCard
                for (offset in deck.laterReviews) if (day + offset < days) later[day + offset] += learned
            }
        }
        return (0 until days).map { day ->
            val reviews = scheduled[day] + later[day]
            ForecastDay(today.plusDays(day.toLong()), reviews, newCards[day], Math.round((reviews + newAnswers[day]) * secondsPerAnswer))
        }
    }
}

/** The streak: study days in a row on which the daily goal was met. */
object Streak {
    /**
     * Counts back from [today]. A day that is still running never breaks the streak: if today's goal is not
     * met yet, counting starts yesterday. With [restDay], one missed day is forgiven, as long as the day
     * before it was a goal day and no other day was forgiven in the seven days after it.
     */
    fun count(met: Set<LocalDate>, today: LocalDate, restDay: Boolean): Int {
        var day = if (today in met) today else today.minusDays(1)
        var count = 0
        var forgiven: LocalDate? = null
        while (true) {
            if (day in met) {
                count++
            } else {
                val free = restDay && day.minusDays(1) in met && (forgiven == null || ChronoUnit.DAYS.between(day, forgiven) >= 7)
                if (!free) return count
                forgiven = day
            }
            day = day.minusDays(1)
        }
    }
}
