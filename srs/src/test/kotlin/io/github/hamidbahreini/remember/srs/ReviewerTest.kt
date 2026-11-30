package io.github.hamidbahreini.remember.srs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

class ReviewerTest {
    private val calendar = StudyCalendar(ZoneId.of("UTC"), dayStartHour = 4)
    private val now: Instant = Instant.parse("2026-03-10T10:00:00Z")
    private val tomorrow: Instant = Instant.parse("2026-03-11T04:00:00Z")
    private val scheduler = Fsrs6Scheduler() // fuzzing on, as in the app

    private fun reviewer(options: StudyOptions = StudyOptions()) = Reviewer(scheduler, options, calendar)

    private fun newCard(id: Long = 1, note: Long = 10) = StudyCard(id, note, CardSchedule.new(due = now))

    private fun reviewCard(id: Long = 1, note: Long = 10, lapses: Int = 0, reps: Int = 12) = StudyCard(
        id, note,
        CardSchedule(CardState.Review, null, stability = 60.0, difficulty = 6.0, due = now, lastReview = now.minus(Duration.ofDays(60))),
        reps = reps, lapses = lapses,
    )

    @Test
    fun `an answer updates the schedule and counts the repetition`() {
        val result = reviewer().answer(newCard(), Rating.Good, now)
        assertEquals(1, result.after.reps)
        assertEquals(0, result.after.lapses)
        assertEquals(CardState.Learning, result.after.schedule.state)
        assertEquals(now, result.after.schedule.lastReview)
        assertFalse(result.becameLeech)
    }

    @Test
    fun `the review record describes the answer`() {
        val learning = reviewer().answer(newCard(), Rating.Good, now).log
        assertEquals(ReviewRecord(1, Rating.Good, now, CardState.New, learning.stabilityAfter, learning.difficultyAfter, scheduledDays = 0), learning)

        val result = reviewer().answer(reviewCard(), Rating.Good, now)
        assertEquals(CardState.Review, result.log.stateBefore)
        assertEquals(result.after.schedule.stability, result.log.stabilityAfter)
        assertEquals(Duration.between(now, result.after.schedule.due).toDays().toInt(), result.log.scheduledDays)
        assertTrue(result.log.scheduledDays > 60)
    }

    @Test
    fun `the preview shows exactly the schedule that an answer then gives`() {
        val card = reviewCard()
        val preview = reviewer().preview(card, now)
        assertEquals(Rating.entries.toSet(), preview.keys)
        Rating.entries.forEach { rating ->
            assertEquals(preview[rating], reviewer().answer(card, rating, now).after.schedule, "rating $rating")
        }
    }

    @Test
    fun `forgetting a review card counts a lapse, forgetting a learning card does not`() {
        assertEquals(1, reviewer().answer(reviewCard(), Rating.Again, now).after.lapses)
        assertEquals(0, reviewer().answer(reviewCard(), Rating.Hard, now).after.lapses)

        val learning = reviewer().answer(newCard(), Rating.Again, now).after
        assertEquals(0, reviewer().answer(learning, Rating.Again, learning.schedule.due).after.lapses)
    }

    @Test
    fun `a card becomes a leech at the threshold and is reported again every half threshold`() {
        val options = StudyOptions(leechThreshold = 8)
        fun leechAfterLapse(lapsesBefore: Int) = reviewer(options).answer(reviewCard(lapses = lapsesBefore), Rating.Again, now).becameLeech

        assertFalse(leechAfterLapse(6)) // 7th lapse
        assertTrue(leechAfterLapse(7)) // 8th lapse
        assertFalse(leechAfterLapse(8))
        assertTrue(leechAfterLapse(11)) // 12th lapse
        assertFalse(reviewer(options).answer(reviewCard(lapses = 7), Rating.Good, now).becameLeech)
    }

    @Test
    fun `a leech is suspended only when that option is on`() {
        val card = reviewCard(lapses = 7)
        assertFalse(reviewer(StudyOptions(leechSuspend = false)).answer(card, Rating.Again, now).after.suspended)
        assertTrue(reviewer(StudyOptions(leechSuspend = true)).answer(card, Rating.Again, now).after.suspended)
    }

    @Test
    fun `answering a card hides its new and review siblings until tomorrow`() {
        val answered = reviewCard(id = 1, note = 10)
        val siblings = listOf(
            answered, // the card itself may be in the list
            newCard(id = 2, note = 10),
            reviewCard(id = 3, note = 10),
            reviewer().answer(newCard(id = 4, note = 10), Rating.Good, now).after, // in learning: not buried
            reviewCard(id = 5, note = 10).copy(suspended = true),
            reviewCard(id = 6, note = 99), // another note
        )
        val result = reviewer().answer(answered, Rating.Good, now, siblings)

        assertEquals(listOf(2L, 3L), result.buriedSiblings.map { it.id })
        assertEquals(tomorrow, result.buriedUntil)
        assertTrue(result.siblingsAfter.all { it.buriedUntil == tomorrow && it.isBuried(now) })
        assertNull(result.after.buriedUntil)
    }

    @Test
    fun `siblings are not hidden when the option is off`() {
        val result = reviewer(StudyOptions(burySiblings = false)).answer(reviewCard(id = 1), Rating.Good, now, listOf(newCard(id = 2)))
        assertTrue(result.buriedSiblings.isEmpty())
        assertNull(result.buriedUntil)
    }

    @Test
    fun `undo information restores the answered card and its siblings`() {
        val answered = reviewCard(id = 1)
        val sibling = newCard(id = 2)
        val result = reviewer().answer(answered, Rating.Again, now, listOf(sibling))
        assertEquals(listOf(answered, sibling), result.restoreOnUndo)
        assertEquals(answered, result.before)
    }

    @Test
    fun `the bury button hides a card until the next study day`() {
        val buried = reviewer().bury(reviewCard(), now)
        assertTrue(buried.isBuried(now))
        assertTrue(buried.isBuried(tomorrow.minusSeconds(1)))
        assertFalse(buried.isBuried(tomorrow))
    }
}
