package io.github.hamidbahreini.remember.srs

import java.time.Instant

/**
 * A card as the study logic sees it: its schedule plus the few facts needed to build the queue.
 *
 * @property noteId cards made from the same note ("siblings") share this id
 * @property reps how many times the card has been answered
 * @property lapses how many times the card was forgotten (answered Again) as a review card
 * @property buriedUntil the card is hidden until this moment (usually the start of the next study day)
 */
data class StudyCard(
    val id: Long,
    val noteId: Long,
    val schedule: CardSchedule,
    val reps: Int = 0,
    val lapses: Int = 0,
    val suspended: Boolean = false,
    val buriedUntil: Instant? = null,
) {
    fun isBuried(now: Instant): Boolean = buriedUntil != null && now < buriedUntil
}

/** In which order new cards are introduced. */
enum class NewCardOrder { Added, Random }

/**
 * The study settings of a deck (a subset of its options).
 *
 * @property mixSubDecks when a deck with sub-decks is studied, its new cards take turns between the sub-decks
 *   (see [SubDecks]); otherwise they come in [newCardOrder] across the whole deck
 */
data class StudyOptions(
    val newPerDay: Int = 15,
    val reviewsPerDay: Int = 200,
    val newCardOrder: NewCardOrder = NewCardOrder.Added,
    val mixSubDecks: Boolean = true,
    val burySiblings: Boolean = true,
    val leechThreshold: Int = 8,
    val leechSuspend: Boolean = false,
) {
    init {
        require(newPerDay >= 0 && reviewsPerDay >= 0) { "Daily limits can't be negative" }
        require(leechThreshold >= 1) { "leechThreshold must be at least 1" }
    }
}
