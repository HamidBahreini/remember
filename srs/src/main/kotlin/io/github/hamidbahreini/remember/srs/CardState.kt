package io.github.hamidbahreini.remember.srs

/** Where a card is in its life. [id] is the stable number stored in the database. */
enum class CardState(val id: Int) {
    /** Never reviewed. */
    New(0),

    /** Being learned for the first time, in short steps (minutes). */
    Learning(1),

    /** Learned. Shown again after days, months or years. */
    Review(2),

    /** Forgotten in a review; being relearned in short steps. */
    Relearning(3);

    companion object {
        fun fromId(id: Int): CardState =
            entries.firstOrNull { it.id == id } ?: throw IllegalArgumentException("Unknown card state id: $id")
    }
}
