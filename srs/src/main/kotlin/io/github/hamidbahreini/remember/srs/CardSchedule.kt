package io.github.hamidbahreini.remember.srs

import java.time.Instant

/**
 * Everything the scheduler knows about one card.
 *
 * @property step index of the current (re)learning step; null while the card is in [CardState.Review]
 * @property stability how long the memory lasts, in days (FSRS "S"); null until the first review
 * @property difficulty how hard the card is for me, from 1 to 10 (FSRS "D"); null until the first review
 * @property due when the card should be shown next
 * @property lastReview when the card was last answered; null for a new card
 */
data class CardSchedule(
    val state: CardState,
    val step: Int?,
    val stability: Double?,
    val difficulty: Double?,
    val due: Instant,
    val lastReview: Instant?,
) {
    companion object {
        /** A card that has never been reviewed. */
        fun new(due: Instant): CardSchedule =
            CardSchedule(state = CardState.New, step = 0, stability = null, difficulty = null, due = due, lastReview = null)
    }
}
