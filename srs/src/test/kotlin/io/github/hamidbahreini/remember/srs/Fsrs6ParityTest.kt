package io.github.hamidbahreini.remember.srs

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import kotlin.math.abs
import kotlin.math.max

/**
 * Checks the Kotlin port against py-fsrs, the reference implementation.
 *
 * `fsrs6-golden.json` holds review sequences and their results as computed by py-fsrs.
 * It is produced by `tools/fsrs-golden/generate.py`, which also documents the file format.
 */
class Fsrs6ParityTest {

    private val golden: JsonObject =
        checkNotNull(javaClass.getResourceAsStream("/fsrs6-golden.json")) { "fsrs6-golden.json is missing" }
            .bufferedReader().use { Json.parseToJsonElement(it.readText()).jsonObject }

    @Test
    fun `default parameters are the same as in py-fsrs`() {
        val expected = golden.getValue("default_parameters").jsonArray.map { it.jsonPrimitive.double }
        assertEquals(expected, Fsrs6Parameters.Default)
    }

    @Test
    fun `review sequences give the same results as py-fsrs`() {
        var reviewCount = 0
        var largestRelativeError = 0.0

        golden.getValue("sequences").jsonArray.forEachIndexed { sequenceIndex, element ->
            val sequence = element.jsonObject
            val schedulers = listOfNotNull(sequence["config"], sequence["config2"]).map { schedulerFor(it.jsonObject) }
            val switchAt = sequence["switch_at"]?.jsonPrimitive?.int
            var card = CardSchedule.new(due = instantOfMicros(sequence.getValue("start_due").jsonPrimitive.long))

            sequence.getValue("reviews").jsonArray.forEachIndexed { reviewIndex, reviewElement ->
                val row = reviewElement.jsonArray
                val where = "sequence $sequenceIndex, review $reviewIndex"
                val scheduler = if (switchAt != null && reviewIndex >= switchAt) schedulers[1] else schedulers[0]
                val rating = Rating.fromValue(row[0].jsonPrimitive.int)
                val now = instantOfMicros(row[1].jsonPrimitive.long)

                assertEquals(row[2].jsonPrimitive.double, scheduler.retrievability(card, now), 1e-12, "retrievability before, $where")

                card = scheduler.review(card, rating, now)

                assertEquals(CardState.fromId(row[3].jsonPrimitive.int), card.state, "state, $where")
                assertEquals(row[4].jsonPrimitive.int.takeIf { it >= 0 }, card.step, "step, $where")
                assertEquals(instantOfMicros(row[7].jsonPrimitive.long), card.due, "due, $where")
                assertEquals(now, card.lastReview, "last review, $where")
                largestRelativeError = max(largestRelativeError, relativeError(row[5].jsonPrimitive.double, card.stability!!))
                largestRelativeError = max(largestRelativeError, relativeError(row[6].jsonPrimitive.double, card.difficulty!!))
                assertTrue(largestRelativeError <= Tolerance) {
                    "stability or difficulty differs, $where: expected S=${row[5]} D=${row[6]}, got S=${card.stability} D=${card.difficulty}"
                }
                reviewCount++
            }
        }

        println("Replayed $reviewCount reviews from py-fsrs ${golden.getValue("generator").jsonObject["py_fsrs"]}; largest relative error: $largestRelativeError")
        assertTrue(reviewCount > 5000) { "Only $reviewCount reviews were replayed; is the golden file complete?" }
    }

    @Test
    fun `fuzzed intervals are the same as in py-fsrs for fixed random values`() {
        val rows = golden.getValue("fuzz").jsonArray
        val schedulers = mutableMapOf<Int, Fsrs6Scheduler>()
        rows.forEach { element ->
            val row = element.jsonArray
            val intervalDays = row[0].jsonPrimitive.int
            val maximumInterval = row[1].jsonPrimitive.int
            val randomValue = row[2].jsonPrimitive.double
            val scheduler = schedulers.getOrPut(maximumInterval) { Fsrs6Scheduler(Fsrs6Config(maximumIntervalDays = maximumInterval)) }
            assertEquals(row[3].jsonPrimitive.int, scheduler.fuzzedIntervalDays(intervalDays, randomValue)) {
                "interval $intervalDays days, maximum $maximumInterval, random value $randomValue"
            }
        }
        assertTrue(rows.size > 2000)
    }

    private fun schedulerFor(config: JsonObject): Fsrs6Scheduler =
        Fsrs6Scheduler(
            Fsrs6Config(
                parameters = config["parameters"]?.jsonArray?.map { it.jsonPrimitive.double } ?: Fsrs6Parameters.Default,
                desiredRetention = config.getValue("desired_retention").jsonPrimitive.double,
                learningSteps = config.getValue("learning_steps").toSteps(),
                relearningSteps = config.getValue("relearning_steps").toSteps(),
                maximumIntervalDays = config.getValue("maximum_interval").jsonPrimitive.int,
                enableFuzzing = false,
            ),
        )

    private fun JsonElement.toSteps(): List<Duration> = jsonArray.map { Duration.ofSeconds(it.jsonPrimitive.long) }

    private fun instantOfMicros(micros: Long): Instant =
        Instant.ofEpochSecond(Math.floorDiv(micros, 1_000_000L), Math.floorMod(micros, 1_000_000L) * 1_000)

    private fun relativeError(expected: Double, actual: Double): Double =
        if (expected == actual) 0.0 else abs(expected - actual) / max(abs(expected), abs(actual))

    private companion object {
        /** Python and the JVM may round the last digit of a power differently; anything larger is a real difference. */
        const val Tolerance = 1e-9
    }
}
