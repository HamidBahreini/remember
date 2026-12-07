package io.github.hamidbahreini.remember.ai

import io.github.hamidbahreini.remember.data.entities.AiProvider
import io.github.hamidbahreini.remember.ui.screens.ai.editedPrice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/** The dated price table that costs are estimated with (SPEC §6.1). */
class PriceTableTest {
    private val table = PriceTable.Default
    private val flash = "gemini-3.8-flash"

    @Test
    fun `Gemini 3_8 Flash costs its introductory price through 2026 and twice as much from 2027`() {
        assertEquals(0.75, table.priceFor(AiProvider.Gemini, flash, LocalDate.of(2026, 12, 31))!!.inputPerMillion, 0.0)
        assertEquals(1.50, table.priceFor(AiProvider.Gemini, flash, LocalDate.of(2027, 1, 1))!!.inputPerMillion, 0.0)
        assertEquals(7.50, table.priceFor(AiProvider.Gemini, flash, LocalDate.of(2027, 6, 1))!!.outputPerMillion, 0.0)
        assertNull(table.priceFor(AiProvider.Gemini, "gemini-unknown", LocalDate.of(2026, 12, 7)))
        assertNull(table.priceFor(AiProvider.Claude, flash, LocalDate.of(2026, 12, 7)))
    }

    @Test
    fun `a call is priced on its day in Pacific time, with thinking as output and cached input cheaper`() {
        // 1,200 input tokens (200 from the cache) and 400 output tokens, thinking included.
        fun at(instant: String) = table.estimateMicroUsd(AiProvider.Gemini, flash, Instant.parse(instant), tokensIn = 1200, tokensOut = 400, tokensCached = 200)
        // 1000 × 0.75 + 200 × 0.075 + 400 × 3.75 = 750 + 15 + 1500 millionths of a dollar.
        assertEquals(2265L, at("2026-12-31T12:00:00Z"))
        // 2027-01-01 07:59 UTC is still December 31 in California.
        assertEquals(2265L, at("2027-01-01T07:59:00Z"))
        assertEquals(4530L, at("2027-01-01T08:00:00Z"))
        assertNull(table.estimateMicroUsd(AiProvider.Gemini, "gemini-unknown", Instant.parse("2026-12-07T10:00:00Z"), 10, 10))
    }

    @Test
    fun `a price without dates applies always, and one with an unreadable date never`() {
        val always = ModelPrice(model = "m", inputPerMillion = 1.0, outputPerMillion = 2.0)
        assertEquals(true, always.appliesOn(LocalDate.of(2000, 1, 1)))
        assertEquals(false, always.copy(from = "soon").appliesOn(LocalDate.of(2030, 1, 1)))
    }

    @Test
    fun `my edited table survives being saved, and anything else is not a table`() {
        val mine = PriceTable(table.prices.map { it.copy(outputPerMillion = it.outputPerMillion + 1) })
        assertEquals(mine, PriceTable.fromJson(mine.toJson()))
        assertNull(PriceTable.fromJson("not json"))
        assertNull(PriceTable.fromJson("""{"prices": [{"model": 3}]}"""))
    }

    @Test
    fun `the price dialog accepts numbers and dates, and refuses what it can't read`() {
        val price = table.prices.first()
        assertEquals(
            price.copy(inputPerMillion = 1.5, outputPerMillion = 7.5, cachedInputPerMillion = null, from = "2027-01-01", until = null),
            editedPrice(price, "1,5", " 7.5 ", "", "2027-01-01", ""),
        )
        assertNull(editedPrice(price, "", "7.5", "", "", ""))
        assertNull(editedPrice(price, "1", "-2", "", "", ""))
        assertNull(editedPrice(price, "1", "2", "", "31/12/2026", ""))
        assertNull(editedPrice(price, "1", "2", "", "2027-01-02", "2027-01-01")) // from after until
    }
}
