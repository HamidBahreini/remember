package io.github.hamidbahreini.remember.data

import io.github.hamidbahreini.remember.data.backup.BackupRetention
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which daily backups are kept: 7 daily, 4 weekly, 6 monthly (SPEC §9). */
class BackupRetentionTest {
    private val utc: ZoneId = ZoneOffset.UTC

    private fun keep(backups: List<Instant>, zone: ZoneId = utc) = BackupRetention.keep(backups, { it }, zone).sorted()

    private fun at(text: String): Instant = Instant.parse(text)

    @Test
    fun `nothing to keep, or a single backup that is always kept`() {
        assertEquals(emptyList<Instant>(), keep(emptyList()))
        assertEquals(listOf(at("2026-12-05T18:00:00Z")), keep(listOf(at("2026-12-05T18:00:00Z"))))
    }

    @Test
    fun `of several backups on one day only the newest is kept`() {
        val day = listOf(at("2026-12-05T08:00:00Z"), at("2026-12-05T12:00:00Z"), at("2026-12-05T18:00:00Z"))
        assertEquals(listOf(at("2026-12-05T18:00:00Z")), keep(day))
    }

    @Test
    fun `a year of daily backups keeps the last 7 days, 4 weeks and 6 months`() {
        // One backup every day at 18:00, from 2026-01-01 to Saturday 2026-12-05.
        val start = at("2026-01-01T18:00:00Z")
        val all = (0L until 339L).map { start.plus(Duration.ofDays(it)) }
        assertEquals(at("2026-12-05T18:00:00Z"), all.last())
        val expected = listOf(
            // The newest of each month, for 6 months: July to October here; November's (11-30) and December's are below.
            "2026-07-31", "2026-08-31", "2026-09-30", "2026-10-31",
            // The newest of each week (Monday to Sunday), for the 4 weeks: up to Sundays 11-15, 11-22 and 11-29.
            "2026-11-15", "2026-11-22", "2026-11-29",
            // The last 7 days, the newest of them also this week's and this month's.
            "2026-11-30", "2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04", "2026-12-05",
        ).map { at("${it}T18:00:00Z") }
        assertEquals(expected, keep(all))
    }

    @Test
    fun `days, weeks and months are those of the phone's time zone`() {
        // 2026-12-05 23:30 in Montréal is already 2026-12-06 in UTC.
        val montreal = ZoneId.of("America/Montreal")
        val late = at("2026-12-06T04:30:00Z")
        val earlier = at("2026-12-05T15:00:00Z")
        assertEquals(listOf(late), keep(listOf(earlier, late), montreal))
        assertEquals(listOf(earlier, late), keep(listOf(earlier, late), utc))
    }

    @Test
    fun `gaps of days without a backup don't shorten what is kept`() {
        // A backup every third day: the last 7 days that have one go back three weeks.
        val start = at("2026-10-01T18:00:00Z")
        val all = (0L until 22L).map { start.plus(Duration.ofDays(3 * it)) }
        val kept = keep(all)
        assertTrue(all.takeLast(7).all { it in kept })
    }
}
