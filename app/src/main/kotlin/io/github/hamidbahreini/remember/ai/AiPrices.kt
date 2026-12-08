package io.github.hamidbahreini.remember.ai

import io.github.hamidbahreini.remember.data.entities.AiProvider
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeParseException
import kotlin.math.roundToLong

/**
 * The price of a model for a span of days, in US dollars per million tokens (SPEC §6.1). Used only for estimates.
 *
 * @property from the first day this price applies (inclusive), or null for "always before [until]"
 * @property until the last day this price applies (inclusive), or null for "from [from] on"
 * @property cachedInputPerMillion the price of input tokens the provider read from its cache; null: the input price
 */
@Serializable
data class ModelPrice(
    val provider: String = AiProvider.Gemini.code,
    val model: String,
    val from: String? = null,
    val until: String? = null,
    val inputPerMillion: Double,
    val outputPerMillion: Double,
    val cachedInputPerMillion: Double? = null,
) {
    /** Whether this price applies on [day]. A date that can't be read makes the price apply to no day. */
    fun appliesOn(day: LocalDate): Boolean {
        val first = from?.let { parse(it) ?: return false }
        val last = until?.let { parse(it) ?: return false }
        return (first == null || !day.isBefore(first)) && (last == null || !day.isAfter(last))
    }

    private fun parse(text: String): LocalDate? = try {
        LocalDate.parse(text)
    } catch (_: DateTimeParseException) {
        null
    }
}

/**
 * The prices the app estimates costs with. I can edit them in Settings → AI, because providers change their prices;
 * each price carries the days it applies to, so a change on a set date (for example the end of an introductory
 * price) is in the table before it happens.
 */
@Serializable
data class PriceTable(val prices: List<ModelPrice>) {

    /** The price of [model] on [day], or null if the table has none. */
    fun priceFor(provider: AiProvider, model: String, day: LocalDate): ModelPrice? =
        prices.firstOrNull { it.provider == provider.code && it.model == model && it.appliesOn(day) }

    /**
     * The estimated cost of a call in millionths of a US dollar, at the price of the day it was made ([at], in
     * Google's billing time zone), or null if the table has no price for that model and day.
     *
     * @param tokensIn every input token, [tokensCached] included
     * @param tokensOut every output token, thinking included (providers bill thinking as output)
     */
    fun estimateMicroUsd(provider: AiProvider, model: String, at: Instant, tokensIn: Long, tokensOut: Long, tokensCached: Long = 0): Long? {
        val price = priceFor(provider, model, billingDay(at)) ?: return null
        val cached = tokensCached.coerceIn(0, tokensIn)
        // Dollars per million tokens × tokens = millionths of a dollar.
        val micro = (tokensIn - cached) * price.inputPerMillion + cached * (price.cachedInputPerMillion ?: price.inputPerMillion) + tokensOut * price.outputPerMillion
        return micro.roundToLong()
    }

    fun toJson(): String = JsonFormat.encodeToString(serializer(), this)

    companion object {
        /** Google counts days, and so its daily limits, in Pacific time. */
        val BillingZone: ZoneId = ZoneId.of("America/Los_Angeles")

        fun billingDay(at: Instant): LocalDate = at.atZone(BillingZone).toLocalDate()

        private val JsonFormat = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        /**
         * The prices on Google's pricing page, checked on 2026-12-07 (paid tier, standard, text). Gemini 3.8 Flash has
         * an introductory price until the end of 2026; from 2027-01-01 it costs twice as much.
         */
        val Default = PriceTable(
            listOf(
                ModelPrice(model = "gemini-3.8-flash", until = "2026-12-31", inputPerMillion = 0.75, outputPerMillion = 3.75, cachedInputPerMillion = 0.075),
                ModelPrice(model = "gemini-3.8-flash", from = "2027-01-01", inputPerMillion = 1.50, outputPerMillion = 7.50, cachedInputPerMillion = 0.15),
                ModelPrice(model = "gemini-3.5-flash-lite", inputPerMillion = 0.30, outputPerMillion = 2.50, cachedInputPerMillion = 0.03),
            ),
        )

        /** The table in [json], or null if it isn't one. */
        fun fromJson(json: String): PriceTable? = try {
            JsonFormat.decodeFromString(serializer(), json)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

/** The next midnight in Pacific time after [now]: when Gemini's daily limits start again. */
fun dailyLimitReset(now: Instant): ZonedDateTime =
    now.atZone(PriceTable.BillingZone).toLocalDate().plusDays(1).atStartOfDay(PriceTable.BillingZone)

/** The first moment of the month of [now] in Pacific time: Google's billing month, and the month the budget counts. */
fun billingMonthStart(now: Instant): ZonedDateTime =
    now.atZone(PriceTable.BillingZone).toLocalDate().withDayOfMonth(1).atStartOfDay(PriceTable.BillingZone)
