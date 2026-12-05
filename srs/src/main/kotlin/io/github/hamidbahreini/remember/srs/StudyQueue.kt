package io.github.hamidbahreini.remember.srs

import java.time.Duration
import java.time.Instant
import java.util.TreeMap
import kotlin.random.Random

/** How many cards I have already studied in the current study day. */
data class DoneToday(val newCards: Int = 0, val reviews: Int = 0)

/**
 * The groups whose new cards take turns when a deck with sub-decks is studied ([StudyOptions.mixSubDecks]):
 * group 0 holds the cards in the deck itself, then each direct sub-deck is a group, with everything below it.
 *
 * @property groupOf the group of each card, by card id: 0 for the deck itself, then 1, 2, … for its sub-decks in
 *   the order they are listed. A card that is not in the map is in group 0.
 * @property newToday how many new cards each group has introduced today; a group that is not in the map has none
 */
data class SubDecks(val groupOf: Map<Long, Int>, val newToday: Map<Int, Int> = emptyMap()) {
    companion object {
        /** A deck without sub-decks, or a count that doesn't depend on the turns: all cards are one group. */
        val None = SubDecks(emptyMap())
    }
}

/**
 * The cards to study today, in three groups.
 *
 * @property learning cards in learning or relearning steps that are due today, earliest first
 * @property reviews review cards due today, within the daily limit
 * @property newCards new cards to introduce today, within the daily limit
 */
class StudyQueue(
    val learning: List<StudyCard>,
    val reviews: List<StudyCard>,
    val newCards: List<StudyCard>,
) {
    val isEmpty: Boolean get() = learning.isEmpty() && reviews.isEmpty() && newCards.isEmpty()

    /**
     * The card to show at [now], or null if there is nothing to show right now.
     *
     * Order: learning cards that are due → reviews → new cards. A learning card that is not due yet never comes
     * before any of those. Only when nothing else is left may the next one be shown up to [learnAhead] early
     * ("learn ahead"; zero = only when it is due).
     */
    fun next(now: Instant, learnAhead: Duration = LearnAhead): StudyCard? =
        learning.firstOrNull { it.schedule.due <= now }
            ?: reviews.firstOrNull()
            ?: newCards.firstOrNull()
            ?: learning.firstOrNull { it.schedule.due <= now.plus(learnAhead) }

    /** When the next learning card becomes due; used to say when to come back. Null if there is none. */
    fun nextLearningDue(): Instant? = learning.firstOrNull()?.schedule?.due

    companion object {
        /** Anki's learn-ahead limit, the default of [next]. The app passes its own setting. */
        val LearnAhead: Duration = Duration.ofMinutes(20)
    }
}

/** Builds the [StudyQueue] for a set of cards, usually all cards of the deck being studied. */
class StudyQueueBuilder(private val options: StudyOptions, private val calendar: StudyCalendar) {

    /** [subDecks] says which cards take turns; it only matters with [StudyOptions.mixSubDecks]. */
    fun build(cards: Collection<StudyCard>, doneToday: DoneToday, now: Instant, subDecks: SubDecks = SubDecks.None): StudyQueue {
        val dayEnd = calendar.nextDayStart(now)
        val available = cards.filter { !it.suspended && !it.isBuried(now) }
        val byDue = compareBy<StudyCard>({ it.schedule.due }, { it.id })

        val learning = available
            .filter { (it.schedule.state == CardState.Learning || it.schedule.state == CardState.Relearning) && it.schedule.due < dayEnd }
            .sortedWith(byDue)

        // With "bury siblings", a note shows at most one of its cards per day.
        val notesInQueue = learning.mapTo(mutableSetOf()) { it.noteId }
        // Whether a card may come today. If it may, its note is in the queue from now on.
        fun mayCome(card: StudyCard): Boolean = !options.burySiblings || notesInQueue.add(card.noteId)
        fun List<StudyCard>.oneCardPerNote(limit: Int): List<StudyCard> {
            val picked = ArrayList<StudyCard>()
            for (card in this) {
                if (picked.size >= limit) break
                if (mayCome(card)) picked += card
            }
            return picked
        }

        // New cards of the sub-decks take turns. The next one always comes from the group that has introduced the
        // fewest new cards today (on a tie, the one listed first), so the share stays even when the queue is built
        // again after every answer, or when I study twice in a day. Inside a group the order stays as it is.
        fun List<StudyCard>.takingTurns(limit: Int): List<StudyCard> {
            val groups = groupBy { subDecks.groupOf[it.id] ?: 0 }.mapValuesTo(TreeMap()) { it.value.iterator() }
            val shown = groups.keys.associateWithTo(HashMap()) { subDecks.newToday[it] ?: 0 }
            val picked = ArrayList<StudyCard>()
            while (picked.size < limit && groups.isNotEmpty()) {
                val group = groups.keys.minBy { shown.getValue(it) } // in key order, so a tie goes to the first group
                val card = groups.getValue(group).asSequence().firstOrNull(::mayCome)
                if (card == null) {
                    groups.remove(group) // nothing left there
                } else {
                    picked += card
                    shown[group] = shown.getValue(group) + 1
                }
            }
            return picked
        }

        // A review card is due on a day, not at a minute: everything due before the day ends is due today.
        val reviews = available
            .filter { it.schedule.state == CardState.Review && it.schedule.due < dayEnd }
            .sortedWith(byDue)
            .oneCardPerNote((options.reviewsPerDay - doneToday.reviews).coerceAtLeast(0))

        // For a new card, "due" is when it was added.
        val inAddedOrder = available.filter { it.schedule.state == CardState.New }.sortedWith(byDue)
        val inOrder = when (options.newCardOrder) {
            NewCardOrder.Added -> inAddedOrder
            // The same order all day, a different one each day.
            NewCardOrder.Random -> inAddedOrder.shuffled(Random(calendar.studyDate(now).toEpochDay()))
        }
        val newLimit = (options.newPerDay - doneToday.newCards).coerceAtLeast(0)
        val newCards = if (options.mixSubDecks) inOrder.takingTurns(newLimit) else inOrder.oneCardPerNote(newLimit)

        return StudyQueue(learning, reviews, newCards)
    }
}
