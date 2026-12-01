package io.github.hamidbahreini.remember.data

import io.github.hamidbahreini.remember.data.stats.Answer
import io.github.hamidbahreini.remember.data.stats.ForecastDeck
import io.github.hamidbahreini.remember.data.stats.Retention
import io.github.hamidbahreini.remember.data.stats.StatsCard
import io.github.hamidbahreini.remember.data.stats.Streak
import io.github.hamidbahreini.remember.data.stats.StudyStats
import io.github.hamidbahreini.remember.srs.CardState
import io.github.hamidbahreini.remember.srs.Rating
import io.github.hamidbahreini.remember.srs.StudyCalendar
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The numbers of the statistics screen and the streak rule, without a database. */
class StudyStatsTest {
    private val calendar = StudyCalendar(ZoneOffset.UTC, dayStartHour = 4)
    private val now = Instant.parse("2026-03-10T10:00:00Z")
    private val today = LocalDate.parse("2026-03-10")

    private fun day(back: Long) = today.minusDays(back)
    private fun days(vararg back: Long) = back.map(::day).toSet()

    @Test
    fun `the streak counts goal days in a row, and today can still be done`() {
        assertEquals(0, Streak.count(emptySet(), today, restDay = true))
        assertEquals(3, Streak.count(days(0, 1, 2), today, restDay = false))
        // Today's goal is not met yet: the streak up to yesterday stands.
        assertEquals(2, Streak.count(days(1, 2), today, restDay = false))
        // Without the rest day, one missed day ends it.
        assertEquals(1, Streak.count(days(0, 2, 3), today, restDay = false))
    }

    @Test
    fun `one missed day in seven doesn't break the streak, a second one does`() {
        // Missed three days ago.
        assertEquals(5, Streak.count(days(0, 1, 2, 4, 5), today, restDay = true))
        // Yesterday missed, today not done yet: still alive.
        assertEquals(2, Streak.count(days(2, 3), today, restDay = true))
        // Two missed days in a row end it.
        assertEquals(2, Streak.count(days(0, 1, 4, 5), today, restDay = true))
        // Two missed days within seven days: only the newer one is forgiven.
        assertEquals(4, Streak.count(days(0, 1, 3, 4, 6, 7), today, restDay = true))
        // Missed days a week apart are both forgiven.
        assertEquals(12, Streak.count(days(0, 1, 2, 4, 5, 6, 7, 8, 9, 11, 12, 13), today, restDay = true))
    }

    private fun answer(at: Instant, seconds: Int = 6, rating: Rating = Rating.Good, before: CardState = CardState.Review, deck: Long? = 1) =
        Answer(at, seconds * 1000L, rating, before, deck)

    @Test
    fun `minutes per day follow the study day, which starts at four`() {
        val answers = listOf(
            answer(now, seconds = 30), answer(now.plusSeconds(60), seconds = 90),
            answer(Instant.parse("2026-03-10T03:30:00Z"), seconds = 60), // before 4:00: still yesterday's study day
            answer(Instant.parse("2026-03-07T12:00:00Z"), seconds = 12),
        )
        val days = StudyStats.days(answers, calendar, today, count = 4)
        assertEquals(listOf(day(3), day(2), day(1), day(0)), days.map { it.date })
        assertEquals(listOf(1, 0, 1, 2), days.map { it.answers })
        assertEquals(listOf(12_000L, 0L, 60_000L, 120_000L), days.map { it.millis })
        assertEquals(48.0, StudyStats.secondsPerAnswer(answers)!!, 0.001)
        assertNull(StudyStats.secondsPerAnswer(emptyList()))
    }

    @Test
    fun `true retention counts only cards I had learned before`() {
        val answers = listOf(
            answer(now), answer(now), answer(now, rating = Rating.Hard), answer(now, rating = Rating.Again),
            answer(now, rating = Rating.Again, before = CardState.Learning), answer(now, before = CardState.New),
        )
        assertEquals(Retention(reviews = 4, remembered = 3), StudyStats.retention(answers))
        assertEquals(75, StudyStats.retention(answers).percent)
        assertNull(StudyStats.retention(emptyList()).percent)
    }

    @Test
    fun `the forecast adds scheduled reviews, new cards and the first reviews of what I learn`() {
        fun card(state: CardState, dueInDays: Long, suspended: Boolean = false) = StatsCard(1, state, now.plus(Duration.ofDays(dueInDays)), suspended)
        val cards = listOf(
            card(CardState.Review, -2), card(CardState.Review, 0), // today and overdue: counted in "left today"
            card(CardState.Review, 1), card(CardState.Review, 1), card(CardState.Review, 3), card(CardState.Review, 20),
            card(CardState.Review, 2, suspended = true), card(CardState.New, 0),
        )
        // 7 new cards wait; 3 a day, 2 of today's are still to come; each is shown 3 times and comes back after 2 days.
        val deck = ForecastDeck(newWaiting = 7, newPerDay = 3, newLeftToday = 2, answersPerNewCard = 3, laterReviews = listOf(2))
        val forecast = StudyStats.forecast(cards, listOf(deck), leftToday = 2, secondsPerAnswer = 10.0, calendar = calendar, now = now, days = 6)

        assertEquals((0L..5L).map { today.plusDays(it) }, forecast.map { it.date })
        assertEquals(listOf(2, 3, 2, 0, 0, 0), forecast.map { it.newCards })
        //                     today: 2 left | 2 due | learned today come back | 1 due + day 1's | day 2's
        assertEquals(listOf(2, 2, 2, 1 + 3, 2, 0), forecast.map { it.reviews })
        assertEquals(listOf((2 + 6) * 10L, (2 + 9) * 10L, (2 + 6) * 10L, 40L, 20L, 0L), forecast.map { it.seconds })
    }
}
