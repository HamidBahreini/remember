package io.github.hamidbahreini.remember.srs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class StudyCalendarTest {
    private val kolkata = ZoneId.of("Asia/Kolkata") // UTC+5:30: a time zone with half hours
    private val calendar = StudyCalendar(kolkata, dayStartHour = 4)

    private fun at(local: String): Instant = java.time.LocalDateTime.parse(local).atZone(kolkata).toInstant()

    @Test
    fun `before the day start hour it is still the previous study day`() {
        assertEquals(LocalDate.parse("2026-03-09"), calendar.studyDate(at("2026-03-10T03:59:00")))
        assertEquals(LocalDate.parse("2026-03-10"), calendar.studyDate(at("2026-03-10T04:00:00")))
        assertEquals(LocalDate.parse("2026-03-10"), calendar.studyDate(at("2026-03-10T23:30:00")))
    }

    @Test
    fun `a study day runs from the start hour to the same hour on the next day`() {
        val lateEvening = at("2026-03-10T23:30:00")
        val afterMidnight = at("2026-03-11T01:15:00")
        for (moment in listOf(lateEvening, afterMidnight)) {
            assertEquals(at("2026-03-10T04:00:00"), calendar.dayStart(moment))
            assertEquals(at("2026-03-11T04:00:00"), calendar.nextDayStart(moment))
        }
    }

    @Test
    fun `the day follows the local time zone, not UTC`() {
        val moment = Instant.parse("2026-03-10T01:00:00Z") // 06:30 in Kolkata, 01:00 in UTC
        assertEquals(LocalDate.parse("2026-03-10"), calendar.studyDate(moment))
        assertEquals(LocalDate.parse("2026-03-09"), StudyCalendar(ZoneId.of("UTC"), dayStartHour = 4).studyDate(moment))
    }

    @Test
    fun `a day with a clock change is 23 hours long`() {
        val newYork = ZoneId.of("America/New_York") // clocks go forward on 2026-03-08
        val newYorkCalendar = StudyCalendar(newYork, dayStartHour = 4)
        val moment = java.time.LocalDateTime.parse("2026-03-07T12:00:00").atZone(newYork).toInstant()
        assertEquals(Duration.ofHours(23), Duration.between(newYorkCalendar.dayStart(moment), newYorkCalendar.nextDayStart(moment)))
    }

    @Test
    fun `the start hour must be an hour of the day`() {
        assertThrows(IllegalArgumentException::class.java) { StudyCalendar(kolkata, dayStartHour = 24) }
        assertThrows(IllegalArgumentException::class.java) { StudyCalendar(kolkata, dayStartHour = -1) }
    }
}
