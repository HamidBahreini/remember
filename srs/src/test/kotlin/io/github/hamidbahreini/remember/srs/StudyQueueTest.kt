package io.github.hamidbahreini.remember.srs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

class StudyQueueTest {
    private val zone = ZoneId.of("UTC")
    private val calendar = StudyCalendar(zone, dayStartHour = 4)
    private val now: Instant = Instant.parse("2026-03-10T10:00:00Z") // the study day ends on 2026-03-11 at 04:00

    private fun minutes(n: Long) = Duration.ofMinutes(n)
    private fun hours(n: Long) = Duration.ofHours(n)

    private fun newCard(id: Long, note: Long = id) = StudyCard(id, note, CardSchedule.new(due = now.minus(hours(100 - id))))

    private fun card(id: Long, state: CardState, due: Instant, note: Long = id) =
        StudyCard(id, note, CardSchedule(state, if (state == CardState.Review) null else 0, 5.0, 5.0, due, now.minus(hours(48))))

    private fun build(
        cards: List<StudyCard>,
        options: StudyOptions = StudyOptions(),
        done: DoneToday = DoneToday(),
        at: Instant = now,
        subDecks: SubDecks = SubDecks.None,
    ) = StudyQueueBuilder(options, calendar).build(cards, done, at, subDecks)

    private fun List<StudyCard>.ids() = map { it.id }

    @Test
    fun `cards are shown in the order learning due now, reviews, new`() {
        val cards = listOf(
            newCard(1),
            card(2, CardState.Review, now.minus(hours(5))),
            card(3, CardState.Learning, now.minus(minutes(1))),
            card(4, CardState.Relearning, now.minus(minutes(3))),
        )
        var queue = build(cards)
        val order = mutableListOf<Long>()
        var remaining = cards
        while (true) {
            val next = queue.next(now) ?: break
            order += next.id
            remaining = remaining.filter { it.id != next.id }
            queue = build(remaining)
        }
        assertEquals(listOf(4L, 3L, 2L, 1L), order)
    }

    @Test
    fun `a review card due later today is due today, one due tomorrow is not`() {
        val queue = build(
            listOf(
                card(1, CardState.Review, now.plus(hours(8))), // tonight
                card(2, CardState.Review, now.plus(hours(17))), // 03:00, still this study day
                card(3, CardState.Review, now.plus(hours(19))), // 05:00, the next study day
            ),
        )
        assertEquals(listOf(1L, 2L), queue.reviews.ids())
    }

    @Test
    fun `a learning card that is not due yet waits behind reviews and new cards`() {
        val learningSoon = card(1, CardState.Learning, now.plus(minutes(10)))
        val queue = build(listOf(learningSoon, card(2, CardState.Review, now), newCard(3)))
        assertEquals(2L, queue.next(now)?.id)
        assertEquals(1L, queue.next(now.plus(minutes(10)))?.id) // once it is due, it comes first
    }

    @Test
    fun `when only learning cards are left, one due within 20 minutes is shown early`() {
        val soon = build(listOf(card(1, CardState.Learning, now.plus(minutes(20)))))
        assertEquals(1L, soon.next(now)?.id)

        val later = build(listOf(card(2, CardState.Learning, now.plus(minutes(21)))))
        assertNull(later.next(now))
        assertEquals(now.plus(minutes(21)), later.nextLearningDue())
    }

    @Test
    fun `suspended and buried cards are left out, and a buried card returns when its time is over`() {
        val suspended = newCard(1).copy(suspended = true)
        val buried = card(2, CardState.Review, now).copy(buriedUntil = calendar.nextDayStart(now))
        assertTrue(build(listOf(suspended, buried)).isEmpty)

        val tomorrow = calendar.nextDayStart(now).plus(hours(1))
        assertEquals(listOf(2L), build(listOf(suspended, buried), at = tomorrow).reviews.ids())
    }

    @Test
    fun `daily limits count what I already did today`() {
        val cards = (1L..10L).map { newCard(it) } + (11L..20L).map { card(it, CardState.Review, now.minus(hours(it))) }
        val options = StudyOptions(newPerDay = 5, reviewsPerDay = 6)

        val fresh = build(cards, options)
        assertEquals(5, fresh.newCards.size)
        assertEquals(6, fresh.reviews.size)

        val partlyDone = build(cards, options, DoneToday(newCards = 3, reviews = 6))
        assertEquals(2, partlyDone.newCards.size)
        assertEquals(0, partlyDone.reviews.size)

        val overDone = build(cards, options, DoneToday(newCards = 9, reviews = 9))
        assertTrue(overDone.newCards.isEmpty() && overDone.reviews.isEmpty())
    }

    @Test
    fun `learning cards are not limited`() {
        val cards = (1L..30L).map { card(it, CardState.Learning, now.minus(minutes(it))) }
        assertEquals(30, build(cards, StudyOptions(newPerDay = 0, reviewsPerDay = 0)).learning.size)
    }

    @Test
    fun `reviews come with the longest overdue first, new cards in the order they were added`() {
        val queue = build(
            listOf(
                card(1, CardState.Review, now.minus(hours(1))),
                card(2, CardState.Review, now.minus(hours(30))),
                newCard(4),
                newCard(3),
            ),
        )
        assertEquals(listOf(2L, 1L), queue.reviews.ids())
        assertEquals(listOf(3L, 4L), queue.newCards.ids())
    }

    @Test
    fun `random order of new cards stays the same during a day and changes the next day`() {
        val cards = (1L..40L).map { newCard(it) }
        val options = StudyOptions(newPerDay = 40, newCardOrder = NewCardOrder.Random)

        val morning = build(cards, options).newCards.ids()
        val evening = build(cards, options, at = now.plus(hours(9))).newCards.ids()
        val nextDay = build(cards, options, at = now.plus(hours(24))).newCards.ids()

        assertEquals(morning, evening)
        assertNotEquals((1L..40L).toList(), morning)
        assertNotEquals(morning, nextDay)
        assertEquals((1L..40L).toSet(), morning.toSet())
    }

    @Test
    fun `with bury siblings a note shows only one of its cards per day`() {
        val cards = listOf(
            card(1, CardState.Review, now.minus(hours(2)), note = 100),
            card(2, CardState.Review, now.minus(hours(1)), note = 100),
            newCard(3, note = 100),
            newCard(4, note = 200),
            newCard(5, note = 200),
            card(6, CardState.Learning, now, note = 300),
            newCard(7, note = 300),
        )
        val buried = build(cards)
        assertEquals(listOf(1L), buried.reviews.ids())
        assertEquals(listOf(4L), buried.newCards.ids())

        val notBuried = build(cards, StudyOptions(burySiblings = false))
        assertEquals(listOf(1L, 2L), notBuried.reviews.ids())
        assertEquals(listOf(3L, 4L, 5L, 7L), notBuried.newCards.ids())
    }

    @Test
    fun `a skipped sibling does not use up the daily limit`() {
        val cards = listOf(newCard(1, note = 100), newCard(2, note = 100), newCard(3, note = 200))
        assertEquals(listOf(1L, 3L), build(cards, StudyOptions(newPerDay = 2)).newCards.ids())
    }

    // ---------- mixing new cards from sub-decks

    /** Cards 1–4 are in sub-deck 1 (added first), cards 5–8 in sub-deck 2. */
    private val twoSubDecks = (1L..8L).map { newCard(it) }
    private val inGroups = SubDecks(groupOf = (1L..8L).associateWith { if (it <= 4) 1 else 2 })

    @Test
    fun `new cards from sub-decks take turns, each sub-deck in its own order`() {
        assertEquals(listOf(1L, 5L, 2L, 6L, 3L, 7L, 4L, 8L), build(twoSubDecks, subDecks = inGroups).newCards.ids())
        // The daily limit counts all of them together.
        assertEquals(listOf(1L, 5L, 2L), build(twoSubDecks, StudyOptions(newPerDay = 5), DoneToday(newCards = 2), subDecks = inGroups).newCards.ids())
    }

    @Test
    fun `without mixing new cards come in the order they were added, and reviews never take turns`() {
        assertEquals((1L..8L).toList(), build(twoSubDecks, StudyOptions(mixSubDecks = false), subDecks = inGroups).newCards.ids())

        val reviews = listOf(card(1, CardState.Review, now.minus(hours(3))), card(2, CardState.Review, now.minus(hours(2))), card(5, CardState.Review, now.minus(hours(1))))
        assertEquals(listOf(1L, 2L, 5L), build(reviews, subDecks = inGroups).reviews.ids())
    }

    @Test
    fun `the sub-deck that introduced fewer new cards today comes first, so the turns go on after every answer`() {
        // Sub-deck 1 introduced 3 cards today and sub-deck 2 one: sub-deck 2 catches up first.
        val counted = SubDecks(inGroups.groupOf, newToday = mapOf(1 to 3, 2 to 1))
        assertEquals(listOf(5L, 6L, 1L, 7L), build(twoSubDecks, StudyOptions(newPerDay = 8), DoneToday(newCards = 4), subDecks = counted).newCards.ids())

        // Answering one card at a time, with the queue built again after each answer, gives the same turns.
        var cards = twoSubDecks
        val newToday = mutableMapOf(1 to 0, 2 to 0)
        val order = mutableListOf<Long>()
        repeat(6) {
            val next = build(cards, done = DoneToday(newCards = order.size), subDecks = SubDecks(inGroups.groupOf, newToday.toMap())).next(now)!!
            order += next.id
            newToday.merge(inGroups.groupOf.getValue(next.id), 1, Int::plus)
            cards = cards.filter { it.id != next.id }
        }
        assertEquals(listOf(1L, 5L, 2L, 6L, 3L, 7L), order)
    }

    @Test
    fun `when a sub-deck has no new cards left, the others fill the day`() {
        val cards = listOf(newCard(1)) + (5L..8L).map { newCard(it) }
        assertEquals(listOf(1L, 5L, 6L, 7L), build(cards, StudyOptions(newPerDay = 4), subDecks = inGroups).newCards.ids())
    }

    @Test
    fun `the cards in the deck itself are a group of their own, listed before the sub-decks`() {
        val cards = (1L..6L).map { newCard(it) }
        val groups = SubDecks(groupOf = mapOf(3L to 1, 4L to 1, 5L to 2, 6L to 2)) // 1 and 2 are in the deck itself
        assertEquals(listOf(1L, 3L, 5L, 2L, 4L, 6L), build(cards, subDecks = groups).newCards.ids())
    }

    @Test
    fun `a sibling that is skipped does not cost its sub-deck a turn`() {
        // In sub-deck 1, cards 1 and 2 belong to the same note.
        val cards = listOf(newCard(1, note = 100), newCard(2, note = 100), newCard(3), newCard(5), newCard(6))
        assertEquals(listOf(1L, 5L, 3L, 6L), build(cards, subDecks = inGroups).newCards.ids())
    }

    @Test
    fun `in random order each sub-deck is shuffled, and the sub-decks still take turns`() {
        val cards = (1L..40L).map { newCard(it) }
        val groups = SubDecks(groupOf = (1L..40L).associateWith { if (it <= 20) 1 else 2 })
        val order = build(cards, StudyOptions(newPerDay = 40, newCardOrder = NewCardOrder.Random), subDecks = groups).newCards.ids()
        assertEquals((1L..40L).toSet(), order.toSet())
        assertEquals((1..20).flatMap { listOf(1, 2) }, order.map { groups.groupOf.getValue(it) })
        assertNotEquals((1L..20L).toList(), order.filter { it <= 20 })
    }

    // ---------- learn ahead

    @Test
    fun `a learning card that is not due never comes before a review or a new card, whatever the learn-ahead limit`() {
        // "Hard" on a new card: back in 6 minutes. A review and a new card still wait.
        val cards = listOf(card(1, CardState.Learning, now.plus(minutes(6))), card(2, CardState.Review, now.minus(hours(3))), newCard(3))
        for (limit in listOf(0L, 5L, 10L, 20L)) {
            val order = mutableListOf<Long>()
            var remaining = cards
            while (true) {
                val next = build(remaining).next(now, minutes(limit)) ?: break
                order += next.id
                remaining = remaining.filter { it.id != next.id }
            }
            val expected = if (limit >= 6) listOf(2L, 3L, 1L) else listOf(2L, 3L)
            assertEquals(expected, order, "learn ahead $limit minutes")
        }
    }

    @Test
    fun `with learn ahead 0 a learning card comes only when it is due`() {
        val queue = build(listOf(card(1, CardState.Learning, now.plus(minutes(6)))))
        assertNull(queue.next(now, Duration.ZERO))
        assertNull(queue.next(now.plus(minutes(5)), Duration.ZERO))
        assertEquals(1L, queue.next(now.plus(minutes(6)), Duration.ZERO)?.id)
        assertEquals(now.plus(minutes(6)), queue.nextLearningDue())
        // With a limit it may come that much early.
        assertEquals(1L, queue.next(now.plus(minutes(1)), minutes(5))?.id)
        assertNull(queue.next(now, minutes(5)))
    }
}
