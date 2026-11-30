package io.github.hamidbahreini.remember.srs

import java.time.Instant
import kotlin.random.Random

/**
 * Decides when a card is shown next. [Fsrs6Scheduler] is the implementation in use;
 * a newer FSRS version can be added later as another implementation.
 */
interface Scheduler {
    /**
     * Returns the card's schedule after I answer it with [rating] at [now].
     *
     * [fuzz] supplies the random number for interval fuzzing (a small random change to long
     * intervals, so cards learned together don't always come back on the same day).
     * Passing a [Random] with the same seed gives the same result again.
     */
    fun review(card: CardSchedule, rating: Rating, now: Instant, fuzz: Random = Random.Default): CardSchedule

    /** The estimated chance, from 0 to 1, that I still remember the card at [now]. 0 for a new card. */
    fun retrievability(card: CardSchedule, now: Instant): Double
}
