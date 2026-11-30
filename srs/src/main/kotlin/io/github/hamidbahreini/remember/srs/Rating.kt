package io.github.hamidbahreini.remember.srs

/** The answer I give when reviewing a card. The numbers match FSRS and are stored in the review log. */
enum class Rating(val value: Int) {
    Again(1),
    Hard(2),
    Good(3),
    Easy(4);

    companion object {
        /** Returns the rating for a stored [value], or throws if the value is not 1–4. */
        fun fromValue(value: Int): Rating =
            entries.firstOrNull { it.value == value }
                ?: throw IllegalArgumentException("Unknown rating value: $value")
    }
}
