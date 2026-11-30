package io.github.hamidbahreini.remember.srs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import kotlin.random.Random

/** Behaviour of the scheduler in plain cases. Exact numbers are checked against py-fsrs in [Fsrs6ParityTest]. */
class Fsrs6SchedulerTest {

    private val now: Instant = Instant.parse("2026-01-10T08:00:00Z")
    private val scheduler = Fsrs6Scheduler(Fsrs6Config(enableFuzzing = false))
    private val newCard = CardSchedule.new(due = now)

    private fun CardSchedule.intervalDays(): Long = Duration.between(lastReview, due).toDays()

    /** A card that has been in review for a while: a long interval, last seen [daysAgo] days ago. */
    private fun reviewCard(stability: Double = 100.0, daysAgo: Long = 100): CardSchedule =
        CardSchedule(CardState.Review, step = null, stability = stability, difficulty = 5.0, due = now, lastReview = now.minus(Duration.ofDays(daysAgo)))

    @Test
    fun `a new card answered Again stays on the first learning step, due in 1 minute`() {
        val card = scheduler.review(newCard, Rating.Again, now)
        assertEquals(CardState.Learning, card.state)
        assertEquals(0, card.step)
        assertEquals(now.plus(Duration.ofMinutes(1)), card.due)
    }

    @Test
    fun `a new card answered Hard is due halfway between the first two steps`() {
        val card = scheduler.review(newCard, Rating.Hard, now)
        assertEquals(CardState.Learning, card.state)
        assertEquals(0, card.step)
        assertEquals(now.plus(Duration.ofSeconds(330)), card.due) // (1 min + 10 min) / 2
    }

    @Test
    fun `a new card answered Good moves to the second learning step, due in 10 minutes`() {
        val card = scheduler.review(newCard, Rating.Good, now)
        assertEquals(CardState.Learning, card.state)
        assertEquals(1, card.step)
        assertEquals(now.plus(Duration.ofMinutes(10)), card.due)
        assertEquals(now, card.lastReview)
    }

    @Test
    fun `a new card answered Easy becomes a review card due in whole days`() {
        val card = scheduler.review(newCard, Rating.Easy, now)
        assertEquals(CardState.Review, card.state)
        assertNull(card.step)
        assertEquals(now.plus(Duration.ofDays(8)), card.due) // the default first stability for Easy is 8.3 days
    }

    @Test
    fun `Good on the last learning step makes the card a review card`() {
        val afterFirstGood = scheduler.review(newCard, Rating.Good, now)
        val afterSecondGood = scheduler.review(afterFirstGood, Rating.Good, afterFirstGood.due)
        assertEquals(CardState.Review, afterSecondGood.state)
        assertNull(afterSecondGood.step)
        assertTrue(afterSecondGood.intervalDays() >= 1)
    }

    @Test
    fun `a forgotten review card is relearned and then returns to review`() {
        val forgotten = scheduler.review(reviewCard(), Rating.Again, now)
        assertEquals(CardState.Relearning, forgotten.state)
        assertEquals(0, forgotten.step)
        assertEquals(now.plus(Duration.ofMinutes(10)), forgotten.due)
        assertTrue(forgotten.stability!! < 100.0) { "forgetting must lower the stability" }

        val relearned = scheduler.review(forgotten, Rating.Good, forgotten.due)
        assertEquals(CardState.Review, relearned.state)
        assertNull(relearned.step)
    }

    @Test
    fun `without relearning steps a forgotten card stays a review card`() {
        val noRelearning = Fsrs6Scheduler(Fsrs6Config(relearningSteps = emptyList(), enableFuzzing = false))
        val card = noRelearning.review(reviewCard(), Rating.Again, now)
        assertEquals(CardState.Review, card.state)
        assertNull(card.step)
        assertTrue(card.intervalDays() >= 1)
    }

    @Test
    fun `without learning steps a new card becomes a review card at once`() {
        val noLearning = Fsrs6Scheduler(Fsrs6Config(learningSteps = emptyList(), enableFuzzing = false))
        Rating.entries.forEach { rating ->
            assertEquals(CardState.Review, noLearning.review(newCard, rating, now).state, "rating $rating")
        }
    }

    @Test
    fun `a better answer never gives a shorter review interval`() {
        val intervals = listOf(Rating.Hard, Rating.Good, Rating.Easy).map { scheduler.review(reviewCard(), it, now).intervalDays() }
        assertEquals(intervals.sorted(), intervals)
        assertTrue(intervals.first() < intervals.last())
    }

    @Test
    fun `a review interval is never longer than the maximum`() {
        val capped = Fsrs6Scheduler(Fsrs6Config(maximumIntervalDays = 30, enableFuzzing = false))
        assertEquals(30, capped.review(reviewCard(stability = 5000.0), Rating.Easy, now).intervalDays())
    }

    @Test
    fun `retrievability is 0 for a new card, 1 right after a review, and falls over time`() {
        assertEquals(0.0, scheduler.retrievability(newCard, now))
        val card = scheduler.review(newCard, Rating.Easy, now)
        assertEquals(1.0, scheduler.retrievability(card, now))
        val afterAWeek = scheduler.retrievability(card, now.plus(Duration.ofDays(7)))
        val afterAMonth = scheduler.retrievability(card, now.plus(Duration.ofDays(30)))
        assertTrue(afterAWeek < 1.0 && afterAMonth < afterAWeek && afterAMonth > 0.0)
    }

    @Test
    fun `retrievability on the due date is close to the desired retention`() {
        val card = scheduler.review(newCard, Rating.Easy, now)
        assertEquals(0.9, scheduler.retrievability(card, card.due), 0.02)
    }

    @Test
    fun `short intervals are not fuzzed`() {
        val fuzzing = Fsrs6Scheduler(Fsrs6Config(enableFuzzing = true))
        assertEquals(1, fuzzing.fuzzedIntervalDays(1, 0.99))
        assertEquals(2, fuzzing.fuzzedIntervalDays(2, 0.99))
        // Learning steps are minutes, not days, so they are never fuzzed either.
        assertEquals(now.plus(Duration.ofMinutes(10)), fuzzing.review(newCard, Rating.Good, now, Random(1)).due)
    }

    @Test
    fun `fuzzing changes a long interval a little, in both directions`() {
        val fuzzing = Fsrs6Scheduler(Fsrs6Config(enableFuzzing = true))
        val plain = scheduler.review(reviewCard(), Rating.Good, now).intervalDays()
        val fuzzed = (1..300).map { seed -> fuzzing.review(reviewCard(), Rating.Good, now, Random(seed)).intervalDays() }

        assertTrue(fuzzed.any { it < plain } && fuzzed.any { it > plain }) { "expected intervals on both sides of $plain" }
        val allowedChange = plain * 0.15 + 3
        assertTrue(fuzzed.all { it >= 2 && it >= plain - allowedChange && it <= plain + allowedChange }) {
            "fuzzed intervals ${fuzzed.min()}..${fuzzed.max()} are too far from $plain"
        }
    }

    @Test
    fun `fuzzing with the same seed gives the same due date`() {
        val fuzzing = Fsrs6Scheduler(Fsrs6Config(enableFuzzing = true))
        val first = fuzzing.review(reviewCard(), Rating.Good, now, Random(42))
        val second = fuzzing.review(reviewCard(), Rating.Good, now, Random(42))
        assertEquals(first, second)
    }

    @Test
    fun `parameters of the wrong size or out of range are rejected`() {
        assertThrows(IllegalArgumentException::class.java) { Fsrs6Config(parameters = Fsrs6Parameters.Default.dropLast(1)) }
        val tooLarge = Fsrs6Parameters.Default.toMutableList().also { it[4] = 11.0 }
        val error = assertThrows(IllegalArgumentException::class.java) { Fsrs6Config(parameters = tooLarge) }
        assertTrue(error.message!!.contains("parameters[4]"))
        assertThrows(IllegalArgumentException::class.java) { Fsrs6Config(desiredRetention = 1.0) }
        assertThrows(IllegalArgumentException::class.java) { Fsrs6Config(maximumIntervalDays = 0) }
        assertThrows(IllegalArgumentException::class.java) { Fsrs6Config(learningSteps = listOf(Duration.ZERO)) }
    }

    @Test
    fun `card state ids are stable and can be read back`() {
        assertEquals(listOf(0, 1, 2, 3), CardState.entries.map { it.id })
        CardState.entries.forEach { assertEquals(it, CardState.fromId(it.id)) }
        assertThrows(IllegalArgumentException::class.java) { CardState.fromId(9) }
    }
}
