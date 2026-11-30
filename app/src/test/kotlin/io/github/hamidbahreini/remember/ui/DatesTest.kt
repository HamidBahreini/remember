package io.github.hamidbahreini.remember.ui

import io.github.hamidbahreini.remember.ui.components.Dates
import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DatesTest {
    private val persian = Locale.forLanguageTag("fa")

    @Test
    fun `a date is written out in the Gregorian calendar in both languages`() {
        val examDay = LocalDate.of(2027, 6, 15)
        assertEquals("June 15, 2027", Dates.gregorian(examDay, Locale.ENGLISH))
        assertEquals("۱۵ ژوئن ۲۰۲۷", Dates.gregorian(examDay, persian))
    }

    @Test
    fun `the Jalali date is the same day in the Persian calendar`() {
        assertEquals("۲۵ خرداد ۱۴۰۶", Dates.jalali(LocalDate.of(2027, 6, 15)))
        assertEquals("۱ فروردین ۱۴۰۶", Dates.jalali(LocalDate.of(2027, 3, 21))) // Nowruz
        assertEquals("۲۹ اسفند ۱۴۰۵", Dates.jalali(LocalDate.of(2027, 3, 20)))
        assertEquals("۸ آذر ۱۴۰۵", Dates.jalali(LocalDate.of(2026, 11, 29)))
    }

    @Test
    fun `only the Persian interface adds the Jalali date`() {
        assertTrue(Dates.showsJalali(persian))
        assertFalse(Dates.showsJalali(Locale.ENGLISH))
    }
}
