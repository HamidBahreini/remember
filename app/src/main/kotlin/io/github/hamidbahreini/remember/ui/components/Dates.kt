package io.github.hamidbahreini.remember.ui.components

import android.icu.text.DateFormat
import android.icu.util.TimeZone
import android.icu.util.ULocale
import androidx.compose.runtime.Composable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatter
import java.time.format.DecimalStyle
import java.time.format.FormatStyle
import java.util.Date
import java.util.Locale

/** Dates as text, in the language of the app. */
object Dates {
    /** The date in the Gregorian calendar, written out: "June 15, 2027", or "۱۵ ژوئن ۲۰۲۷" in Persian. */
    fun gregorian(date: LocalDate, locale: Locale): String =
        DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)
            .withLocale(locale)
            .withChronology(IsoChronology.INSTANCE) // never the phone's own calendar
            .withDecimalStyle(DecimalStyle.of(locale)) // Persian digits in Persian
            .format(date)

    /** The same day in the Jalali (Shamsi) calendar, in Persian: "۲۵ خرداد ۱۴۰۶". */
    fun jalali(date: LocalDate): String {
        val persian = ULocale("fa_IR@calendar=persian")
        val format = DateFormat.getDateInstance(DateFormat.LONG, persian)
        format.timeZone = TimeZone.GMT_ZONE
        // Noon, so no time zone can move the date to a neighbouring day.
        return format.format(Date.from(date.atTime(12, 0).toInstant(ZoneOffset.UTC)))
    }

    /** True if dates should also be shown in the Jalali calendar: in the Persian interface. */
    fun showsJalali(locale: Locale): Boolean = locale.language == "fa"
}

/** A moment as date and time in the app language, in the phone's time zone: "Dec 5, 2026, 2:20 PM". */
@Composable
fun momentText(at: Instant): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withLocale(currentLocale)
        .withDecimalStyle(DecimalStyle.of(currentLocale)) // Persian digits in the Persian interface
        .format(at.atZone(ZoneId.systemDefault()))
