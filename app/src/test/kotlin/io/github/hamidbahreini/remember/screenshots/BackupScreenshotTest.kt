package io.github.hamidbahreini.remember.screenshots

import io.github.hamidbahreini.remember.data.backup.BackupCheck
import io.github.hamidbahreini.remember.data.backup.BackupCounts
import io.github.hamidbahreini.remember.data.backup.BackupManifest
import io.github.hamidbahreini.remember.data.backup.BackupProblem
import io.github.hamidbahreini.remember.data.backup.RestoreReport
import io.github.hamidbahreini.remember.data.backup.SavedBackup
import io.github.hamidbahreini.remember.data.drive.AppIdentity
import io.github.hamidbahreini.remember.data.drive.DriveBackup
import io.github.hamidbahreini.remember.data.drive.DriveBackupRecord
import io.github.hamidbahreini.remember.data.drive.DriveDevice
import io.github.hamidbahreini.remember.data.drive.DriveFileSum
import io.github.hamidbahreini.remember.data.drive.DriveItem
import io.github.hamidbahreini.remember.data.drive.DriveRestoreChoice
import io.github.hamidbahreini.remember.data.drive.DriveRestoreProblem
import io.github.hamidbahreini.remember.data.drive.DriveState
import io.github.hamidbahreini.remember.ui.screens.backup.BackupActions
import io.github.hamidbahreini.remember.ui.screens.backup.DriveActivity
import io.github.hamidbahreini.remember.ui.screens.backup.BackupScreen
import io.github.hamidbahreini.remember.ui.screens.backup.BackupScreenProblem
import io.github.hamidbahreini.remember.ui.screens.backup.BackupUiState
import io.github.hamidbahreini.remember.ui.screens.backup.BackupWork
import io.github.hamidbahreini.remember.ui.screens.backup.DriveBackupsUi
import io.github.hamidbahreini.remember.ui.screens.backup.RestoreCandidate
import io.github.hamidbahreini.remember.ui.screens.backup.RestoreReportDialog
import io.github.hamidbahreini.remember.settings.AutomaticBackupFailure
import io.github.hamidbahreini.remember.settings.DriveProblem
import io.github.hamidbahreini.remember.settings.DriveProblemKind
import io.github.hamidbahreini.remember.settings.DriveStatus
import java.io.File
import java.time.Instant
import java.util.TimeZone
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
/** A tall screen, so that the whole page is in one image. */
@Config(qualifiers = "w411dp-h1700dp-420dpi")
class BackupScreenshotTest(private val variant: ScreenshotVariant) {
    init {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC")) // times are shown in the phone's time zone
    }

    private val counts = BackupCounts(decks = 6, presets = 2, noteTypes = 7, notes = 68, noteVersions = 71, cards = 118, reviewLogs = 33, mediaRows = 30, mediaFiles = 30)
    private val safety = listOf(
        SavedBackup(File("a.zip"), Instant.parse("2026-12-05T14:25:00Z"), 1_240_000, counts.copy(notes = 2, cards = 4)),
        SavedBackup(File("b.zip"), Instant.parse("2026-12-02T09:10:00Z"), 1_180_000, null),
    )
    private val daily = listOf(
        SavedBackup(File("d1.zip"), Instant.parse("2026-12-05T03:12:00Z"), 410_000, counts),
        SavedBackup(File("d2.zip"), Instant.parse("2026-12-04T03:05:00Z"), 405_000, counts.copy(reviewLogs = 21)),
        SavedBackup(File("d3.zip"), Instant.parse("2026-11-29T02:58:00Z"), 380_000, counts.copy(notes = 60, cards = 102, reviewLogs = 9)),
    )
    private val idle = BackupUiState(
        lastBackupAt = Instant.parse("2026-12-05T14:20:00Z"), saved = counts, safetyBackups = safety, dailyBackups = daily, dailyBytes = 2_650_000,
    )

    private fun screen(name: String, state: BackupUiState) = captureScreen(name, variant) {
        BackupScreen(state = state, actions = object : BackupActions {}, onBackUp = {}, onChooseFile = {}, onBack = {})
    }

    /** A screen with a running progress bar. */
    private fun busyScreen(name: String, state: BackupUiState) = captureBusyScreen(name, variant) {
        BackupScreen(state = state, actions = object : BackupActions {}, onBackUp = {}, onChooseFile = {}, onBack = {})
    }

    @Test
    fun `the screen after a backup, with two safety backups`() = screen("backup", idle)

    @Test
    fun `a daily backup that failed`() = screen(
        "backup_daily_failed",
        idle.copy(saved = null, dailyFailure = AutomaticBackupFailure(Instant.parse("2026-12-06T03:10:00Z"), "No space left on device")),
    )

    @Test
    fun `the first start, no daily backup yet`() = screen("backup_daily_none", BackupUiState())

    private val connected = idle.copy(
        saved = null,
        drive = DriveState.Connected("learner@example.com", "Remember backups"),
        driveStatus = DriveStatus(connectedAt = Instant.parse("2026-12-01T18:00:00Z"), lastUploadAt = Instant.parse("2026-12-05T03:14:00Z")),
    )

    @Test
    fun `Google Drive connected`() = screen("backup_drive_connected", connected)

    @Test
    fun `an upload waiting for a connection`() = screen("backup_drive_waiting_network", connected.copy(driveActivity = DriveActivity.WaitingForNetwork))

    @Test
    fun `an upload waiting while roaming`() = screen("backup_drive_waiting_roaming", connected.copy(driveActivity = DriveActivity.WaitingRoaming))

    @Test
    fun `Google's access was removed`() = screen(
        "backup_drive_reconnect",
        connected.copy(driveStatus = connected.driveStatus.copy(problem = DriveProblem(DriveProblemKind.Reconnect, Instant.parse("2026-12-05T03:14:00Z")))),
    )

    @Test
    fun `my Google storage is full`() = screen(
        "backup_drive_full",
        connected.copy(driveStatus = connected.driveStatus.copy(problem = DriveProblem(DriveProblemKind.DriveFull, Instant.parse("2026-12-05T03:14:00Z")))),
    )

    @Test
    fun `a failed upload and a new folder`() = screen(
        "backup_drive_failed_new_folder",
        connected.copy(
            driveStatus = connected.driveStatus.copy(
                lastUploadAt = null,
                problem = DriveProblem(DriveProblemKind.Failed, Instant.parse("2026-12-05T03:14:00Z"), "500 backendError: Backend Error"),
                folderRenewedAt = Instant.parse("2026-12-05T03:10:00Z"),
            ),
            driveActivity = DriveActivity.WaitingToRetry,
        ),
    )

    @Test
    fun `the app made its folder when I connected`() = screen("backup_drive_folder_made", connected.copy(driveFolderMade = true))

    @Test
    fun `the app's notice before Google's consent screen`() = screen("backup_drive_notice", idle.copy(driveNotice = true))

    @Test
    fun `asking before Drive is disconnected`() = screen(
        "backup_drive_disconnect",
        idle.copy(drive = DriveState.Connected("learner@example.com", "Remember backups"), driveDisconnectAsked = true),
    )

    @Test
    fun `a copy of the app that Google doesn't know`() = screen(
        "backup_drive_not_set_up",
        idle.copy(
            problem = BackupScreenProblem.DriveNotSetUp(
                AppIdentity("io.github.hamidbahreini.remember.dev", "12:34:56:78:9A:BC:DE:F0:12:34:56:78:9A:BC:DE:F0:12:34:56:78"),
                "10: DEVELOPER_ERROR",
            ),
        ),
    )

    @Test
    fun `asking before a restore`() {
        val manifest = BackupManifest(createdAt = "2026-12-05T14:20:00Z", appVersion = "0.1.0-dev", schemaVersion = 3, counts = counts, files = emptyList())
        screen("backup_confirm", idle.copy(candidate = RestoreCandidate(BackupCheck.Valid(File("x.zip"), manifest), counts.copy(notes = 0, cards = 0, reviewLogs = 0, mediaFiles = 0))))
    }

    /** A backup in Drive as the list shows it. */
    private fun fromDrive(madeAt: String, phone: String, deviceId: String, version: String, counts: BackupCounts, thisPhone: Boolean = false): DriveRestoreChoice {
        val manifest = BackupManifest(createdAt = madeAt, appVersion = version, schemaVersion = 3, counts = counts, files = emptyList())
        val record = DriveBackupRecord(device = DriveDevice(deviceId, phone), backup = DriveFileSum("b.zip", 400_000, "0".repeat(64), "0".repeat(32)), media = emptyList(), manifest = manifest)
        return DriveRestoreChoice(DriveBackup(DriveItem(id = "r-$madeAt"), DriveItem(id = "z-$madeAt"), record), emptyList(), thisPhone)
    }

    private val newPhone = "7f3c2a10-0000-4000-8000-000000000001"
    private val oldPhone = "2b9d4e55-0000-4000-8000-000000000002"
    private val inDrive = listOf(
        fromDrive("2026-12-06T03:12:00Z", "Google Pixel 9", newPhone, "0.2.0", counts.copy(notes = 70, cards = 122, reviewLogs = 41), thisPhone = true),
        fromDrive("2026-12-05T03:05:00Z", "Google Pixel 9", newPhone, "0.2.0", counts.copy(reviewLogs = 35), thisPhone = true),
        fromDrive("2026-12-04T21:40:00Z", "Google Pixel 6a", oldPhone, "0.1.0", counts),
        fromDrive("2026-11-28T02:58:00Z", "Google Pixel 6a", oldPhone, "0.1.0", counts.copy(notes = 60, cards = 102, reviewLogs = 9)),
        fromDrive("2026-11-21T02:51:00Z", "", oldPhone, "0.1.0", counts.copy(notes = 41, cards = 70, reviewLogs = 0, mediaFiles = 12)),
    )

    @Test
    fun `the backups in Drive, of this phone and an older one`() = screen("backup_drive_list", connected.copy(driveBackups = DriveBackupsUi.Found(inDrive)))

    @Test
    fun `the backups in Drive are being read`() = busyScreen("backup_drive_list_loading", connected.copy(driveBackups = DriveBackupsUi.Loading))

    @Test
    fun `no backups in Drive yet`() = screen("backup_drive_list_none", connected.copy(driveBackups = DriveBackupsUi.Found(emptyList())))

    @Test
    fun `the backups in Drive can't be read without a connection`() =
        screen("backup_drive_list_offline", connected.copy(driveBackups = DriveBackupsUi.Problem(DriveRestoreProblem.Offline, "Unable to resolve host")))

    @Test
    fun `the list needs Google's access again`() = screen("backup_drive_list_reconnect", connected.copy(driveBackups = DriveBackupsUi.Problem(DriveRestoreProblem.Reconnect)))

    @Test
    fun `a backup is being downloaded from Drive`() = busyScreen("backup_drive_downloading", connected.copy(work = BackupWork.DownloadingFromDrive))

    @Test
    fun `asking before a restore from Drive`() {
        val choice = inDrive[2]
        val check = BackupCheck.Valid(File("backup.zip"), choice.backup.content.manifest)
        screen("backup_drive_confirm", connected.copy(candidate = RestoreCandidate(check, counts.copy(notes = 0, cards = 0, reviewLogs = 0, mediaFiles = 0, decks = 2, noteTypes = 7), fromDrive = choice)))
    }

    @Test
    fun `a download from Drive that broke off`() = screen(
        "backup_drive_restore_failed",
        connected.copy(problem = BackupScreenProblem.DriveRestoreFailed(DriveRestoreProblem.Offline, "unexpected end of stream")),
    )

    @Test
    fun `a backup in Drive that is not the one its record names`() = screen(
        "backup_drive_restore_damaged",
        connected.copy(problem = BackupScreenProblem.DriveRestoreFailed(DriveRestoreProblem.Damaged, "img-3f2a9c.webp is not the file its record names")),
    )

    @Test
    fun `a damaged backup`() = screen("backup_problem", idle.copy(problem = BackupScreenProblem.CantRestore(BackupProblem.Damaged("media/img-3f2a9c.webp"))))

    @Test
    fun `the report after a restore, with a difference`() = captureScreen("restore_report", variant) {
        RestoreReportDialog(
            RestoreReport("2026-12-05T14:20:00Z", "0.1.0-dev", expected = counts, arrived = counts.copy(mediaFiles = 29), settingsRestored = true),
            onClose = {},
        )
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun variants(): List<ScreenshotVariant> = ScreenshotVariant.all
    }
}
