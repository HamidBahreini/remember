package io.github.hamidbahreini.remember.srs

import java.time.Duration
import java.time.Instant
import kotlin.math.E
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

/**
 * The FSRS-6 spaced-repetition scheduler.
 *
 * This is a Kotlin port of py-fsrs 6.3.3 (https://github.com/open-spaced-repetition/py-fsrs),
 * Copyright (c) 2022 Open Spaced Repetition, MIT License; see THIRD_PARTY_NOTICES.md.
 *
 * The arithmetic follows the reference line by line, including the order of the operations and
 * the way numbers are rounded, so that both give the same results. `Fsrs6ParityTest` checks this
 * against values produced by py-fsrs. Keep that in mind before "simplifying" a formula here.
 */
class Fsrs6Scheduler(val config: Fsrs6Config = Fsrs6Config()) : Scheduler {

    private val w: DoubleArray = config.parameters.toDoubleArray()
    private val decay: Double = -w[20]
    private val factor: Double = 0.9.pow(1 / decay) - 1

    override fun retrievability(card: CardSchedule, now: Instant): Double {
        val lastReview = card.lastReview ?: return 0.0
        val stability = card.stability ?: return 0.0
        val elapsedDays = max(0L, wholeDaysBetween(lastReview, now))
        return (1 + factor * elapsedDays / stability).pow(decay)
    }

    override fun review(card: CardSchedule, rating: Rating, now: Instant, fuzz: Random): CardSchedule {
        val daysSinceLastReview: Long? = card.lastReview?.let { wholeDaysBetween(it, now) }
        val sameDay = daysSinceLastReview != null && daysSinceLastReview < 1

        val stability: Double
        val difficulty: Double
        val next: Next

        when (card.state) {
            CardState.New, CardState.Learning -> {
                if (card.stability == null || card.difficulty == null) {
                    stability = initialStability(rating)
                    difficulty = initialDifficulty(rating, clamp = true)
                } else {
                    stability =
                        if (sameDay) shortTermStability(card.stability, rating)
                        else nextStability(card.difficulty, card.stability, retrievability(card, now), rating)
                    difficulty = nextDifficulty(card.difficulty, rating)
                }
                next = afterStep(CardState.Learning, config.learningSteps, card.step ?: 0, rating, stability)
            }

            CardState.Review -> {
                val oldStability = checkNotNull(card.stability) { "A review card must have a stability" }
                val oldDifficulty = checkNotNull(card.difficulty) { "A review card must have a difficulty" }
                stability =
                    if (sameDay) shortTermStability(oldStability, rating)
                    else nextStability(oldDifficulty, oldStability, retrievability(card, now), rating)
                difficulty = nextDifficulty(oldDifficulty, rating)
                next =
                    if (rating == Rating.Again && config.relearningSteps.isNotEmpty()) {
                        Next(CardState.Relearning, 0, config.relearningSteps[0])
                    } else {
                        graduate(stability)
                    }
            }

            CardState.Relearning -> {
                val oldStability = checkNotNull(card.stability) { "A relearning card must have a stability" }
                val oldDifficulty = checkNotNull(card.difficulty) { "A relearning card must have a difficulty" }
                val step = checkNotNull(card.step) { "A relearning card must have a step" }
                stability =
                    if (sameDay) shortTermStability(oldStability, rating)
                    else nextStability(oldDifficulty, oldStability, retrievability(card, now), rating)
                difficulty = nextDifficulty(oldDifficulty, rating)
                next = afterStep(CardState.Relearning, config.relearningSteps, step, rating, stability)
            }
        }

        var interval = next.interval
        if (config.enableFuzzing && next.state == CardState.Review) {
            val days = interval.toDays().toInt()
            // Like the reference, a random number is only drawn when the interval is long enough to fuzz.
            if (days >= MinDaysToFuzz) interval = Duration.ofDays(fuzzedIntervalDays(days, fuzz.nextDouble()).toLong())
        }

        return CardSchedule(
            state = next.state,
            step = next.step,
            stability = stability,
            difficulty = difficulty,
            due = now.plus(interval),
            lastReview = now,
        )
    }

    /** What happens to the card next: its state, its step and how long until it is due. */
    private class Next(val state: CardState, val step: Int?, val interval: Duration)

    /** The card leaves the (re)learning steps and becomes a review card, due in whole days. */
    private fun graduate(stability: Double): Next =
        Next(CardState.Review, null, Duration.ofDays(nextIntervalDays(stability).toLong()))

    /** The outcome for a card in the learning or relearning [steps]. [stayIn] is the state it keeps while in steps. */
    private fun afterStep(stayIn: CardState, steps: List<Duration>, step: Int, rating: Rating, stability: Double): Next {
        // The second condition covers a card that was scheduled with more steps than there are now.
        if (steps.isEmpty() || (step >= steps.size && rating != Rating.Again)) return graduate(stability)
        return when (rating) {
            Rating.Again -> Next(stayIn, 0, steps[0])
            Rating.Hard -> {
                // The step stays the same.
                val interval = when {
                    step == 0 && steps.size == 1 -> ofMicros(Math.rint(steps[0].toMicros() * 1.5).toLong())
                    step == 0 && steps.size >= 2 -> ofMicros(Math.rint((steps[0].toMicros() + steps[1].toMicros()) / 2.0).toLong())
                    else -> steps[step]
                }
                Next(stayIn, step, interval)
            }
            Rating.Good ->
                if (step + 1 == steps.size) graduate(stability) // that was the last step
                else Next(stayIn, step + 1, steps[step + 1])
            Rating.Easy -> graduate(stability)
        }
    }

    private fun clampDifficulty(difficulty: Double): Double = min(max(difficulty, MinDifficulty), MaxDifficulty)

    private fun clampStability(stability: Double): Double = max(stability, Fsrs6Parameters.StabilityMin)

    private fun initialStability(rating: Rating): Double = clampStability(w[rating.value - 1])

    private fun initialDifficulty(rating: Rating, clamp: Boolean): Double {
        val initialDifficulty = w[4] - E.pow(w[5] * (rating.value - 1)) + 1
        return if (clamp) clampDifficulty(initialDifficulty) else initialDifficulty
    }

    /** Days until the chance of remembering drops to the desired retention. At least 1, at most the maximum. */
    private fun nextIntervalDays(stability: Double): Int {
        val nextInterval = (stability / factor) * (config.desiredRetention.pow(1 / decay) - 1)
        val rounded = roundHalfEven(nextInterval) // intervals are full days
        return min(max(rounded, 1), config.maximumIntervalDays)
    }

    /** New stability after a review on the same day as the previous one. */
    private fun shortTermStability(stability: Double, rating: Rating): Double {
        var increase = E.pow(w[17] * (rating.value - 3 + w[18])) * stability.pow(-w[19])
        if (rating != Rating.Again) increase = max(increase, 1.0)
        return clampStability(stability * increase)
    }

    private fun nextDifficulty(difficulty: Double, rating: Rating): Double {
        val arg1 = initialDifficulty(Rating.Easy, clamp = false)
        val deltaDifficulty = -(w[6] * (rating.value - 3))
        val arg2 = difficulty + (10.0 - difficulty) * deltaDifficulty / 9.0 // linear damping
        val nextDifficulty = w[7] * arg1 + (1 - w[7]) * arg2 // mean reversion
        return clampDifficulty(nextDifficulty)
    }

    private fun nextStability(difficulty: Double, stability: Double, retrievability: Double, rating: Rating): Double {
        val nextStability =
            if (rating == Rating.Again) nextForgetStability(difficulty, stability, retrievability)
            else nextRecallStability(difficulty, stability, retrievability, rating)
        return clampStability(nextStability)
    }

    private fun nextForgetStability(difficulty: Double, stability: Double, retrievability: Double): Double {
        val longTerm = w[11] *
            difficulty.pow(-w[12]) *
            ((stability + 1).pow(w[13]) - 1) *
            E.pow((1 - retrievability) * w[14])
        val shortTerm = stability / E.pow(w[17] * w[18])
        return min(longTerm, shortTerm)
    }

    private fun nextRecallStability(difficulty: Double, stability: Double, retrievability: Double, rating: Rating): Double {
        val hardPenalty = if (rating == Rating.Hard) w[15] else 1.0
        val easyBonus = if (rating == Rating.Easy) w[16] else 1.0
        return stability * (
            1 +
                E.pow(w[8]) *
                (11 - difficulty) *
                stability.pow(-w[9]) *
                (E.pow((1 - retrievability) * w[10]) - 1) *
                hardPenalty *
                easyBonus
            )
    }

    /**
     * Returns [intervalDays] with a small random change, for the random number [randomValue] (0 ≤ value < 1).
     * Intervals shorter than 2.5 days are not changed.
     */
    internal fun fuzzedIntervalDays(intervalDays: Int, randomValue: Double): Int {
        if (intervalDays < MinDaysToFuzz) return intervalDays

        var delta = 1.0
        for (range in FuzzRanges) {
            delta += range.factor * max(min(intervalDays.toDouble(), range.end) - range.start, 0.0)
        }
        var minInterval = roundHalfEven(intervalDays - delta)
        var maxInterval = roundHalfEven(intervalDays + delta)
        // Keep both ends in a valid range.
        minInterval = max(2, minInterval)
        maxInterval = min(maxInterval, config.maximumIntervalDays)
        minInterval = min(minInterval, maxInterval)

        // Flooring gives each whole day from minInterval to maxInterval the same chance.
        val fuzzed = randomValue * (maxInterval - minInterval + 1) + minInterval
        return min(floor(fuzzed).toInt(), config.maximumIntervalDays)
    }

    private class FuzzRange(val start: Double, val end: Double, val factor: Double)

    private companion object {
        const val MinDifficulty = 1.0
        const val MaxDifficulty = 10.0
        const val MinDaysToFuzz = 2.5

        val FuzzRanges = listOf(
            FuzzRange(start = 2.5, end = 7.0, factor = 0.15),
            FuzzRange(start = 7.0, end = 20.0, factor = 0.1),
            FuzzRange(start = 20.0, end = Double.POSITIVE_INFINITY, factor = 0.05),
        )

        const val SecondsPerDay = 86_400L

        /** Whole days from [from] to [to], rounded down (also for negative spans), like Python's `timedelta.days`. */
        fun wholeDaysBetween(from: Instant, to: Instant): Long =
            Math.floorDiv(Duration.between(from, to).seconds, SecondsPerDay)

        /** Rounds to the nearest whole number; exact halves go to the even neighbour, like Python's `round()`. */
        fun roundHalfEven(value: Double): Int = Math.rint(value).toInt()

        // The reference works in microseconds, so step arithmetic does too.
        fun Duration.toMicros(): Long = seconds * 1_000_000 + nano / 1_000

        fun ofMicros(micros: Long): Duration = Duration.ofSeconds(Math.floorDiv(micros, 1_000_000L), Math.floorMod(micros, 1_000_000L) * 1_000)
    }
}
