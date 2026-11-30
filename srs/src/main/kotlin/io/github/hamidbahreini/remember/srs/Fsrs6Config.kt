package io.github.hamidbahreini.remember.srs

import java.time.Duration

/**
 * Settings of the FSRS-6 scheduler. They come from the deck's options.
 *
 * @property parameters the 21 FSRS-6 model weights
 * @property desiredRetention the share of reviews I want to get right (0–1); higher means more reviews
 * @property learningSteps waiting times for a new card before it becomes a review card
 * @property relearningSteps waiting times for a forgotten card before it becomes a review card again
 * @property maximumIntervalDays the longest allowed time between two reviews
 * @property enableFuzzing whether long intervals get a small random change
 */
data class Fsrs6Config(
    val parameters: List<Double> = Fsrs6Parameters.Default,
    val desiredRetention: Double = 0.9,
    val learningSteps: List<Duration> = listOf(Duration.ofMinutes(1), Duration.ofMinutes(10)),
    val relearningSteps: List<Duration> = listOf(Duration.ofMinutes(10)),
    val maximumIntervalDays: Int = 36500,
    val enableFuzzing: Boolean = true,
) {
    init {
        Fsrs6Parameters.validate(parameters)
        require(desiredRetention > 0.0 && desiredRetention < 1.0) { "desiredRetention must be between 0 and 1, got $desiredRetention" }
        require(maximumIntervalDays >= 1) { "maximumIntervalDays must be at least 1, got $maximumIntervalDays" }
        require((learningSteps + relearningSteps).none { it.isNegative || it.isZero }) { "Steps must be longer than zero" }
    }
}

/** The FSRS-6 model weights: default values and allowed ranges, as in py-fsrs 6.3.3. */
object Fsrs6Parameters {
    const val Count = 21

    val Default: List<Double> = listOf(
        0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194, 0.001, 1.8722, 0.1666, 0.796,
        1.4835, 0.0614, 0.2629, 1.6483, 0.6014, 1.8729, 0.5425, 0.0912, 0.0658, 0.1542,
    )

    internal const val StabilityMin = 0.001
    private const val InitialStabilityMax = 100.0

    val LowerBounds: List<Double> = listOf(
        StabilityMin, StabilityMin, StabilityMin, StabilityMin, 1.0, 0.001, 0.001, 0.001, 0.0, 0.0, 0.001,
        0.001, 0.001, 0.001, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.1,
    )

    val UpperBounds: List<Double> = listOf(
        InitialStabilityMax, InitialStabilityMax, InitialStabilityMax, InitialStabilityMax, 10.0, 4.0, 4.0, 0.75, 4.5, 0.8, 3.5,
        5.0, 0.25, 0.9, 4.0, 1.0, 6.0, 2.0, 2.0, 0.8, 0.8,
    )

    /** Throws [IllegalArgumentException] if [parameters] has the wrong size or a value outside its range. */
    fun validate(parameters: List<Double>) {
        require(parameters.size == Count) { "Expected $Count parameters, got ${parameters.size}." }
        val problems = parameters.indices
            .filter { parameters[it].isNaN() || parameters[it] < LowerBounds[it] || parameters[it] > UpperBounds[it] }
            .map { "parameters[$it] = ${parameters[it]} is out of bounds: (${LowerBounds[it]}, ${UpperBounds[it]})" }
        require(problems.isEmpty()) { "One or more parameters are out of bounds:\n" + problems.joinToString("\n") }
    }
}
