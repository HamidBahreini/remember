package io.github.hamidbahreini.remember.review

import java.time.Duration

/** A waiting time in the unit a person would use: 10 minutes, 3 hours, 4 days, 1.5 months, 2.1 years. */
data class Interval(val amount: Double, val unit: Unit) {
    enum class Unit { Minutes, Hours, Days, Months, Years }

    /** Whole numbers are shown without decimals, others with one. */
    val isWhole: Boolean get() = amount == Math.floor(amount)

    companion object {
        /** The label for a rating button: how long until the card comes back. */
        fun of(duration: Duration): Interval {
            val minutes = duration.seconds / 60.0
            val days = minutes / (24 * 60)
            return when {
                minutes < 1 -> Interval(1.0, Unit.Minutes) // "in a minute", never "0 minutes"
                minutes < 60 -> Interval(Math.round(minutes).toDouble(), Unit.Minutes)
                days < 1 -> Interval(Math.round(minutes / 60).toDouble(), Unit.Hours)
                days < 30.5 -> Interval(Math.round(days).toDouble(), Unit.Days)
                days < 365 -> Interval(Math.round(days / 30.44 * 10) / 10.0, Unit.Months)
                else -> Interval(Math.round(days / 365.25 * 10) / 10.0, Unit.Years)
            }
        }
    }
}
