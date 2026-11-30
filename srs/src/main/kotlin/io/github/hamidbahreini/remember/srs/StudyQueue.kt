package io.github.hamidbahreini.remember.srs

import java.time.Duration
import java.time.Instant
import kotlin.random.Random

/** How many cards I have already studied in the current study day. */
data class DoneToday(val newCards: Int = 0, val reviews: Int = 0)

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
     * Order: learning cards that are due → reviews → new cards. When only learning cards are left
     * and the next one is due within [LearnAhead], it is shown early instead of making me wait.
     */
    fun next(now: Instant): StudyCard? =
        learning.firstOrNull { it.schedule.due <= now }
            ?: reviews.firstOrNull()
            ?: newCards.firstOrNull()
            ?: learning.firstOrNull { it.schedule.due <= now.plus(LearnAhead) }

    /** When the next learning card becomes due; used to say "come back in X minutes". Null if there is none. */
    fun nextLearningDue(): Instant? = learning.firstOrNull()?.schedule?.due

    companion object {
        /** A learning card may be shown up to this much early when nothing else is left (as in Anki). */
        val LearnAhead: Duration = Duration.ofMinutes(20)
    }
}

/** Builds the [StudyQueue] for a set of cards, usually all cards of the deck being studied. */
class StudyQueueBuilder(private val options: StudyOptions, private val calendar: StudyCalendar) {

    fun build(cards: Collection<StudyCard>, doneToday: DoneToday, now: Instant): StudyQueue {
        val dayEnd = calendar.nextDayStart(now)
        val available = cards.filter { !it.suspended && !it.isBuried(now) }
        val byDue = compareBy<StudyCard>({ it.schedule.due }, { it.id })

        val learning = available
            .filter { (it.schedule.state == CardState.Learning || it.schedule.state == CardState.Relearning) && it.schedule.due < dayEnd }
            .sortedWith(byDue)

        // With "bury siblings", a note shows at most one of its cards per day.
        val notesInQueue = learning.mapTo(mutableSetOf()) { it.noteId }
        fun List<StudyCard>.oneCardPerNote(limit: Int): List<StudyCard> {
            val picked = ArrayList<StudyCard>()
            for (card in this) {
                if (picked.size >= limit) break
                if (options.burySiblings && !notesInQueue.add(card.noteId)) continue
                picked += card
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
        val newCards = when (options.newCardOrder) {
            NewCardOrder.Added -> inAddedOrder
            // The same order all day, a different one each day.
            NewCardOrder.Random -> inAddedOrder.shuffled(Random(calendar.studyDate(now).toEpochDay()))
        }.oneCardPerNote((options.newPerDay - doneToday.newCards).coerceAtLeast(0))

        return StudyQueue(learning, reviews, newCards)
    }
}
