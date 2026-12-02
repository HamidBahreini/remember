package io.github.hamidbahreini.remember.ui.screens.deckoptions

import io.github.hamidbahreini.remember.data.entities.DeckConfigEntity
import io.github.hamidbahreini.remember.data.repositories.DeckRepository
import io.github.hamidbahreini.remember.srs.NewCardOrder
import java.math.BigDecimal
import java.time.Duration

/** The values of a preset that can be wrong, each with its own message on screen. */
enum class PresetField { Name, NewPerDay, ReviewsPerDay, Retention, LearningSteps, RelearningSteps, MaxInterval, LeechThreshold }

/**
 * A preset as I type it on the options screen: numbers are still text, so half-typed
 * values ("", "1o") can be shown and reported instead of being lost.
 */
data class PresetForm(
    val name: String,
    val newPerDay: String,
    val reviewsPerDay: String,
    val newCardOrder: NewCardOrder,
    val mixSubDecks: Boolean,
    val retentionPercent: String,
    val learningSteps: String,
    val relearningSteps: String,
    val maxIntervalDays: String,
    val burySiblings: Boolean,
    val leechThreshold: String,
    val leechSuspend: Boolean,
    val fuzz: Boolean,
) {
    /** Either the preset with these values, or the fields that can't be understood or are out of range. */
    sealed interface Result {
        data class Valid(val preset: DeckConfigEntity) : Result
        data class Invalid(val fields: Set<PresetField>) : Result
    }

    /** Reads the form into [base] (which keeps its id and its FSRS weights). */
    fun toPreset(base: DeckConfigEntity): Result {
        val wrong = LinkedHashSet<PresetField>()
        fun <T : Any> read(field: PresetField, value: T?, ok: (T) -> Boolean = { true }): T? =
            value?.takeIf(ok) ?: null.also { wrong += field }

        val cleanName = read(PresetField.Name, name.trim()) { it.isNotEmpty() }
        val new = read(PresetField.NewPerDay, wholeNumber(newPerDay)) { it in 0..DeckRepository.MaxCardsPerDay }
        val reviews = read(PresetField.ReviewsPerDay, wholeNumber(reviewsPerDay)) { it in 0..DeckRepository.MaxCardsPerDay }
        val retention = read(PresetField.Retention, percent(retentionPercent)) { it in DeckRepository.MinRetention..DeckRepository.MaxRetention }
        val learning = read(PresetField.LearningSteps, StepsFormat.parse(learningSteps))
        val relearning = read(PresetField.RelearningSteps, StepsFormat.parse(relearningSteps))
        val maxInterval = read(PresetField.MaxInterval, wholeNumber(maxIntervalDays)) { it in 1..DeckRepository.MaxIntervalDays }
        val leech = read(PresetField.LeechThreshold, wholeNumber(leechThreshold)) { it in 1..99 }
        if (wrong.isNotEmpty()) return Result.Invalid(wrong)
        return Result.Valid(
            base.copy(
                name = cleanName!!, newPerDay = new!!, reviewsPerDay = reviews!!, newCardOrder = newCardOrder, mixSubDecks = mixSubDecks,
                desiredRetention = retention!!, learningSteps = learning!!, relearningSteps = relearning!!, maxIntervalDays = maxInterval!!,
                burySiblings = burySiblings, leechThreshold = leech!!, leechSuspend = leechSuspend, fuzz = fuzz,
            ),
        )
    }

    companion object {
        fun from(preset: DeckConfigEntity) = PresetForm(
            name = preset.name,
            newPerDay = preset.newPerDay.toString(),
            reviewsPerDay = preset.reviewsPerDay.toString(),
            newCardOrder = preset.newCardOrder,
            mixSubDecks = preset.mixSubDecks,
            // 0.9 → "90", 0.925 → "92.5"
            retentionPercent = BigDecimal.valueOf(preset.desiredRetention).movePointRight(2).stripTrailingZeros().toPlainString(),
            learningSteps = StepsFormat.format(preset.learningSteps),
            relearningSteps = StepsFormat.format(preset.relearningSteps),
            maxIntervalDays = preset.maxIntervalDays.toString(),
            burySiblings = preset.burySiblings,
            leechThreshold = preset.leechThreshold.toString(),
            leechSuspend = preset.leechSuspend,
            fuzz = preset.fuzz,
        )

        /** A whole number typed with Latin or Persian digits ("15", "۱۵"); null if it is anything else. */
        internal fun wholeNumber(text: String): Int? = latinDigits(text.trim()).takeIf { it.matches(Regex("\\d{1,9}")) }?.toInt()

        /** "90" or "92.5" (also "۹۲٫۵") as 0.90 or 0.925. */
        private fun percent(text: String): Double? =
            latinDigits(text.trim()).replace('٫', '.').replace(',', '.').takeIf { it.matches(Regex("\\d{1,3}(\\.\\d{1,3})?")) }
                ?.let { BigDecimal(it).movePointLeft(2).toDouble() }

        internal fun latinDigits(text: String): String = buildString {
            for (c in text) append(if (Character.isDigit(c)) ('0' + Character.digit(c, 10)) else c)
        }
    }
}

/**
 * Learning steps as text: "1m 10m" is one minute, then ten minutes. Units: s, m, h, d.
 * A number without a unit counts as minutes.
 */
object StepsFormat {
    private val Step = Regex("(\\d{1,6})([smhd]?)")

    /** The steps in [text], or null if a part is not a step. An empty text means no steps. */
    fun parse(text: String): List<Duration>? {
        val parts = PresetForm.latinDigits(text).lowercase().split(Regex("[\\s,،]+")).filter { it.isNotEmpty() }
        return parts.map { part ->
            val match = Step.matchEntire(part) ?: return null
            val amount = match.groupValues[1].toLong()
            if (amount == 0L) return null
            when (match.groupValues[2]) {
                "s" -> Duration.ofSeconds(amount)
                "h" -> Duration.ofHours(amount)
                "d" -> Duration.ofDays(amount)
                else -> Duration.ofMinutes(amount)
            }
        }
    }

    fun format(steps: List<Duration>): String = steps.joinToString(" ") { step ->
        val seconds = step.seconds
        when {
            seconds % 86_400 == 0L -> "${seconds / 86_400}d"
            seconds % 3_600 == 0L -> "${seconds / 3_600}h"
            seconds % 60 == 0L -> "${seconds / 60}m"
            else -> "${seconds}s"
        }
    }
}
