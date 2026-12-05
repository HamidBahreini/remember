package io.github.hamidbahreini.remember.data.backup

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.IsoFields

/**
 * Which daily backups are kept (SPEC §9): the newest backup of each of the last [daily] days that have one, of the
 * last [weekly] weeks (ISO weeks, Monday to Sunday) and of the last [monthly] months, in the phone's time zone.
 * The newest backup is always kept.
 */
object BackupRetention {
    const val Daily = 7
    const val Weekly = 4
    const val Monthly = 6

    fun <T> keep(
        backups: List<T>,
        madeAt: (T) -> Instant,
        zone: ZoneId = ZoneId.systemDefault(),
        daily: Int = Daily,
        weekly: Int = Weekly,
        monthly: Int = Monthly,
    ): Set<T> {
        val newestFirst = backups.sortedByDescending(madeAt)
        fun newestPer(periods: Int, period: (LocalDate) -> Any): List<T> =
            newestFirst.distinctBy { period(madeAt(it).atZone(zone).toLocalDate()) }.take(periods)
        return buildSet {
            newestFirst.firstOrNull()?.let(::add)
            addAll(newestPer(daily) { it })
            addAll(newestPer(weekly) { it.get(IsoFields.WEEK_BASED_YEAR) to it.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR) })
            addAll(newestPer(monthly) { YearMonth.from(it) })
        }
    }
}
