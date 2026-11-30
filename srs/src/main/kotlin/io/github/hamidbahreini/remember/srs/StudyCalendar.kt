package io.github.hamidbahreini.remember.srs

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Decides which "study day" a moment belongs to.
 *
 * A study day does not start at midnight but at [dayStartHour] (4:00 by default, as in Anki),
 * so cards studied after midnight still count for the day before. Daily limits, burying,
 * streaks and statistics all use this day.
 */
class StudyCalendar(private val zone: ZoneId, private val dayStartHour: Int = 4) {

    init {
        require(dayStartHour in 0..23) { "dayStartHour must be between 0 and 23, got $dayStartHour" }
    }

    /** The calendar date of the study day that contains [now]. */
    fun studyDate(now: Instant): LocalDate {
        val local = now.atZone(zone)
        return if (local.hour < dayStartHour) local.toLocalDate().minusDays(1) else local.toLocalDate()
    }

    /** When the study day that contains [now] started. */
    fun dayStart(now: Instant): Instant = startOf(studyDate(now))

    /** When the next study day starts. Cards due before this moment are due "today". */
    fun nextDayStart(now: Instant): Instant = startOf(studyDate(now).plusDays(1))

    private fun startOf(date: LocalDate): Instant = date.atTime(dayStartHour, 0).atZone(zone).toInstant()
}
