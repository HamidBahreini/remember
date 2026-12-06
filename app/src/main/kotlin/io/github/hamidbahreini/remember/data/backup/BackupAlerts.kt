package io.github.hamidbahreini.remember.data.backup

import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.settings.AutomaticBackupFailure
import io.github.hamidbahreini.remember.settings.DriveProblemKind
import io.github.hamidbahreini.remember.settings.DriveStatus
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** A backup problem Home shows (SPEC §9.1): only one I must act on, or one that has lasted more than 2 days. */
sealed interface BackupAlert {
    /** Google stopped letting the app use my Drive: connect again. */
    data object DriveReconnect : BackupAlert

    /** My Google storage is full. */
    data object DriveFull : BackupAlert

    /** No upload succeeded for [days] days: the last one at [lastUploadAt], or none since Drive was connected at [connectedAt]. */
    data class DriveStale(val days: Long, val lastUploadAt: Instant?, val connectedAt: Instant?) : BackupAlert

    /** The daily backups in the app fail, and none worked for more than 2 days (or never): the last one at [lastSuccessAt]. */
    data class DailyFailing(val lastSuccessAt: Instant?) : BackupAlert
}

/** What Home needs to know about backups, from the settings. */
data class BackupHealth(
    val driveConnected: Boolean = false,
    val drive: DriveStatus = DriveStatus(),
    val dailyOn: Boolean = true,
    val dailyFailure: AutomaticBackupFailure? = null,
    val dailyAt: Instant? = null,
)

@Singleton
class BackupAlerts @Inject constructor(settings: AppSettings) {
    val health: Flow<BackupHealth> = combine(
        settings.driveAccount, settings.driveStatus, settings.automaticBackups, settings.automaticBackupFailure, settings.automaticBackupAt,
    ) { account, drive, dailyOn, failure, dailyAt -> BackupHealth(account != null, drive, dailyOn, failure, dailyAt) }

    companion object {
        /** Quiet retries get this long before Home says anything. */
        val Patience: Duration = Duration.ofDays(2)

        /** The message for Home now, the most urgent first; null when all is well or still being retried quietly. */
        fun alert(health: BackupHealth, now: Instant): BackupAlert? {
            if (health.driveConnected) {
                when (health.drive.problem?.kind) {
                    DriveProblemKind.Reconnect -> return BackupAlert.DriveReconnect
                    DriveProblemKind.DriveFull -> return BackupAlert.DriveFull
                    else -> Unit
                }
                val since = health.drive.lastUploadAt ?: health.drive.connectedAt
                if (since != null && Duration.between(since, now) > Patience) {
                    return BackupAlert.DriveStale(Duration.between(since, now).toDays(), health.drive.lastUploadAt, health.drive.connectedAt)
                }
            }
            if (health.dailyOn && health.dailyFailure != null) {
                val last = health.dailyAt
                if (last == null || Duration.between(last, now) > Patience) return BackupAlert.DailyFailing(last)
            }
            return null
        }
    }
}
