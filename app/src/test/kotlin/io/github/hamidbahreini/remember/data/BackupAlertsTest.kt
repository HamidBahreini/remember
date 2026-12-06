package io.github.hamidbahreini.remember.data

import io.github.hamidbahreini.remember.data.backup.BackupAlert
import io.github.hamidbahreini.remember.data.backup.BackupAlerts
import io.github.hamidbahreini.remember.data.backup.BackupHealth
import io.github.hamidbahreini.remember.settings.AutomaticBackupFailure
import io.github.hamidbahreini.remember.settings.DriveProblem
import io.github.hamidbahreini.remember.settings.DriveProblemKind
import io.github.hamidbahreini.remember.settings.DriveStatus
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Home shows a backup message only when I must act, or when backups have not worked for more than 2 days (SPEC §9.1). */
class BackupAlertsTest {
    private val now = Instant.parse("2026-12-05T20:00:00Z")
    private fun ago(hours: Long): Instant = now.minus(Duration.ofHours(hours))
    private fun problem(kind: DriveProblemKind) = DriveProblem(kind, ago(1), "detail")
    private fun alert(health: BackupHealth) = BackupAlerts.alert(health, now)

    @Test fun nothingWhenAllIsWell() {
        assertNull(alert(BackupHealth()))
        assertNull(alert(BackupHealth(driveConnected = true, drive = DriveStatus(connectedAt = ago(100), lastUploadAt = ago(20)), dailyAt = ago(20))))
    }

    @Test fun reconnectAndDriveFullShowAtOnce() {
        val connected = DriveStatus(connectedAt = ago(100), lastUploadAt = ago(1))
        assertEquals(BackupAlert.DriveReconnect, alert(BackupHealth(true, connected.copy(problem = problem(DriveProblemKind.Reconnect)))))
        assertEquals(BackupAlert.DriveFull, alert(BackupHealth(true, connected.copy(problem = problem(DriveProblemKind.DriveFull)))))
    }

    @Test fun problemsIRetryQuietlyWaitTwoDays() {
        // A failed or not-set-up upload says nothing on Home while an upload worked in the last 2 days.
        for (kind in listOf(DriveProblemKind.Failed, DriveProblemKind.NotSetUp)) {
            assertNull(alert(BackupHealth(true, DriveStatus(connectedAt = ago(100), lastUploadAt = ago(47), problem = problem(kind)))))
        }
    }

    @Test fun staleAfterTwoDaysWithoutAnUpload() {
        assertNull(alert(BackupHealth(true, DriveStatus(connectedAt = ago(100), lastUploadAt = ago(48)))))
        assertEquals(
            BackupAlert.DriveStale(2, ago(49), ago(100)),
            alert(BackupHealth(true, DriveStatus(connectedAt = ago(100), lastUploadAt = ago(49)))),
        )
        assertEquals(
            BackupAlert.DriveStale(4, ago(100), ago(200)),
            alert(BackupHealth(true, DriveStatus(connectedAt = ago(200), lastUploadAt = ago(100), problem = problem(DriveProblemKind.Failed)))),
        )
    }

    @Test fun neverUploadedCountsFromTheConnection() {
        assertNull(alert(BackupHealth(true, DriveStatus(connectedAt = ago(30)))))
        assertEquals(BackupAlert.DriveStale(3, null, ago(73)), alert(BackupHealth(true, DriveStatus(connectedAt = ago(73)))))
        // Connected by an older version, with no time kept: nothing until the app counts it as connected now.
        assertNull(alert(BackupHealth(true, DriveStatus())))
    }

    @Test fun notConnectedSaysNothingAboutDrive() {
        // After disconnecting, the old status is gone anyway; even if some were left, Home says nothing about Drive.
        assertNull(alert(BackupHealth(false, DriveStatus(connectedAt = ago(500), problem = problem(DriveProblemKind.Reconnect)))))
    }

    @Test fun dailyFailingOnlyAfterTwoDaysWithoutSuccess() {
        val failure = AutomaticBackupFailure(ago(1), "disk full")
        assertNull(alert(BackupHealth(dailyFailure = failure, dailyAt = ago(30))))
        assertEquals(BackupAlert.DailyFailing(ago(60)), alert(BackupHealth(dailyFailure = failure, dailyAt = ago(60))))
        assertEquals(BackupAlert.DailyFailing(null), alert(BackupHealth(dailyFailure = failure, dailyAt = null)))
        // Daily backups turned off: no message about them.
        assertNull(alert(BackupHealth(dailyOn = false, dailyFailure = failure, dailyAt = null)))
        // No failure recorded: nothing, however old the last success.
        assertNull(alert(BackupHealth(dailyAt = ago(500))))
    }

    @Test fun theMostUrgentComesFirst() {
        val failing = AutomaticBackupFailure(ago(1), "x")
        val stale = DriveStatus(connectedAt = ago(500), lastUploadAt = ago(300))
        // Only one Drive problem is kept at a time; either one beats a stale Drive and failing daily backups.
        assertEquals(BackupAlert.DriveReconnect, alert(BackupHealth(true, stale.copy(problem = problem(DriveProblemKind.Reconnect)), dailyFailure = failing)))
        assertEquals(BackupAlert.DriveFull, alert(BackupHealth(true, stale.copy(problem = problem(DriveProblemKind.DriveFull)), dailyFailure = failing)))
        assertEquals(BackupAlert.DriveStale(12, ago(300), ago(500)), alert(BackupHealth(true, stale, dailyFailure = failing)))
        assertEquals(BackupAlert.DailyFailing(null), alert(BackupHealth(true, DriveStatus(connectedAt = ago(5)), dailyFailure = failing)))
    }
}
