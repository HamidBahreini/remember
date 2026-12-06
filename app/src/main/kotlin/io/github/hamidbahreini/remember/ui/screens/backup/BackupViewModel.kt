package io.github.hamidbahreini.remember.ui.screens.backup

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.hamidbahreini.remember.data.backup.AutomaticBackups
import io.github.hamidbahreini.remember.data.backup.BackupCheck
import io.github.hamidbahreini.remember.data.backup.BackupCounts
import io.github.hamidbahreini.remember.data.backup.BackupProblem
import io.github.hamidbahreini.remember.data.backup.BackupRepository
import io.github.hamidbahreini.remember.data.backup.DailyBackupResult
import io.github.hamidbahreini.remember.data.backup.NotEnoughSpaceException
import io.github.hamidbahreini.remember.data.backup.SavedBackup
import io.github.hamidbahreini.remember.data.drive.AppIdentity
import io.github.hamidbahreini.remember.data.drive.DriveConnectStep
import io.github.hamidbahreini.remember.data.drive.DriveConnection
import io.github.hamidbahreini.remember.data.drive.DriveState
import io.github.hamidbahreini.remember.data.drive.DriveUploadWork
import io.github.hamidbahreini.remember.data.drive.NetworkNow
import io.github.hamidbahreini.remember.data.drive.NetworkWatch
import io.github.hamidbahreini.remember.settings.AutomaticBackupFailure
import io.github.hamidbahreini.remember.settings.DriveStatus
import java.io.IOException
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the app is doing right now; the buttons wait until it is done. */
enum class BackupWork { BackingUp, Checking, Restoring, ConnectingDrive, DisconnectingDrive, BackingUpToDrive }

/** What the upload to Drive is doing in the background, for the line under the account. */
enum class DriveActivity {
    Idle,
    Uploading,

    /** The phone has mobile data only, roaming abroad: the upload waits for Wi-Fi. */
    WaitingRoaming,

    /** No internet connection at all. */
    WaitingForNetwork,

    /** Not tried yet, and the network is there: Android starts it shortly. */
    Starting,

    /** The network is there; the next try comes a little later (after a connection that broke off). */
    WaitingToRetry,
}

/** A checked backup that waits for my "Restore", with what the app holds now (it will be replaced). */
data class RestoreCandidate(val backup: BackupCheck.Valid, val now: BackupCounts)

/** Something went wrong; shown in a dialog. */
sealed interface BackupScreenProblem {
    data class BackupFailed(val detail: String) : BackupScreenProblem
    data class CantRestore(val problem: BackupProblem) : BackupScreenProblem
    data class NotEnoughSpace(val neededBytes: Long, val freeBytes: Long) : BackupScreenProblem
    data class RestoreFailed(val detail: String) : BackupScreenProblem

    /** Google doesn't know this copy of the app (or the Drive API is off): what to register, and Google's answer. */
    data class DriveNotSetUp(val app: AppIdentity, val detail: String) : BackupScreenProblem
    data object DriveOffline : BackupScreenProblem
    data class DriveFailed(val detail: String) : BackupScreenProblem

    /** Disconnected in the app, but Google couldn't be told to take back the access. */
    data object DriveNotRevoked : BackupScreenProblem
}

data class BackupUiState(
    val lastBackupAt: Instant? = null,
    val work: BackupWork? = null,
    /** The numbers of the backup I just saved. */
    val saved: BackupCounts? = null,
    val candidate: RestoreCandidate? = null,
    val problem: BackupScreenProblem? = null,
    val safetyBackups: List<SavedBackup> = emptyList(),
    /** Whether the app backs up every day; the daily backups, newest first, and the space they take. */
    val dailyEnabled: Boolean = true,
    val dailyBackups: List<SavedBackup> = emptyList(),
    val dailyBytes: Long = 0,
    /** The last daily backup failed (null once one succeeds). */
    val dailyFailure: AutomaticBackupFailure? = null,
    /** The restore is ready; the app is about to start again. */
    val restarting: Boolean = false,
    /** Whether my backups go to Google Drive (SPEC §9.1). */
    val drive: DriveState = DriveState.NotConnected,
    /** How the uploads go: the last one that succeeded, a problem, a new folder. */
    val driveStatus: DriveStatus = DriveStatus(),
    val driveActivity: DriveActivity = DriveActivity.Idle,
    /** The name of the backup folder in Drive (the dev app's differs from the real app's). */
    val driveFolder: String = "Remember backups",
    /** The app's own notice before Google's screen: what it will do in Drive. */
    val driveNotice: Boolean = false,
    /** Google's screen (account and consent), waiting to be shown. */
    val driveConsent: PendingIntent? = null,
    /** "Disconnect Google Drive?" is open. */
    val driveDisconnectAsked: Boolean = false,
)

/** What the backup screen can do; its view model does it. Nothing by default (for screenshot tests). */
interface BackupActions {
    fun backUpTo(uri: Uri) {}
    fun check(uri: Uri) {}
    fun checkSaved(saved: SavedBackup) {}
    fun setDailyBackups(on: Boolean) {}
    fun confirmRestore() {}
    fun cancelRestore() {}
    fun problemShown() {}
    fun connectDrive() {}
    fun continueConnectDrive() {}
    fun cancelConnectDrive() {}
    fun disconnectDrive() {}
    fun confirmDisconnectDrive() {}
    fun cancelDisconnectDrive() {}
    fun reconnectDrive() {}
    fun backUpToDriveNow() {}
    fun driveFolderNoticeRead() {}
}

/** The Drive part of the screen, from four sources. */
private data class DriveUi(val state: DriveState, val status: DriveStatus, val activity: DriveActivity)

/** What the line under the account says, from the upload job and the network the phone has now. */
internal fun driveActivity(work: DriveUploadWork, network: NetworkNow): DriveActivity = when (work) {
    DriveUploadWork.None -> DriveActivity.Idle
    DriveUploadWork.Running -> DriveActivity.Uploading
    DriveUploadWork.Waiting, DriveUploadWork.Retrying -> when {
        !network.connected -> DriveActivity.WaitingForNetwork
        network.roaming -> DriveActivity.WaitingRoaming
        work == DriveUploadWork.Retrying -> DriveActivity.WaitingToRetry
        else -> DriveActivity.Starting
    }
}

@HiltViewModel
class BackupViewModel @Inject constructor(
    private val backups: BackupRepository,
    private val automatic: AutomaticBackups,
    private val drive: DriveConnection,
    network: NetworkWatch,
    savedState: SavedStateHandle,
) : ViewModel(), BackupActions {
    private val mutableState = MutableStateFlow(BackupUiState(driveFolder = drive.folderName))

    private val driveUi = combine(drive.state, drive.status, drive.work, network.now) { state, status, work, now ->
        DriveUi(state, status, driveActivity(work, now))
    }

    val state: StateFlow<BackupUiState> = combine(mutableState, backups.lastBackupAt, automatic.enabled, automatic.failure, driveUi) { state, last, enabled, failure, drive ->
        state.copy(
            lastBackupAt = last, dailyEnabled = enabled, dailyFailure = failure,
            drive = drive.state, driveStatus = drive.status, driveActivity = drive.activity,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BackupUiState())

    init {
        // Again after every daily backup made while the screen is open.
        viewModelScope.launch { automatic.updates.collect { refreshSavedBackups() } }
        // Opened from Home's "Reconnect": Google's screen comes at once (once, not again after turning the phone).
        if (savedState.get<Boolean>(ReconnectKey) == true && savedState.get<Boolean>(ReconnectStartedKey) != true) {
            savedState[ReconnectStartedKey] = true
            reconnectDrive()
        }
    }

    override fun setDailyBackups(on: Boolean) {
        viewModelScope.launch { automatic.setEnabled(on) }
    }

    fun suggestedName(): String = backups.suggestedName()

    override fun backUpTo(uri: Uri) = work(BackupWork.BackingUp) {
        try {
            val manifest = backups.backUpTo(uri)
            mutableState.update { it.copy(saved = manifest.counts) }
        } catch (e: IOException) {
            mutableState.update { it.copy(problem = BackupScreenProblem.BackupFailed(e.message.orEmpty())) }
        }
    }

    override fun check(uri: Uri) = work(BackupWork.Checking) { offer(backups.check(uri)) }

    override fun checkSaved(saved: SavedBackup) = work(BackupWork.Checking) { offer(backups.check(saved)) }

    private suspend fun offer(check: BackupCheck) {
        when (check) {
            is BackupCheck.Valid -> {
                val now = backups.currentCounts()
                mutableState.update { it.copy(candidate = RestoreCandidate(check, now)) }
            }
            is BackupCheck.Invalid -> mutableState.update { it.copy(problem = BackupScreenProblem.CantRestore(check.problem)) }
        }
    }

    override fun confirmRestore() {
        val candidate = mutableState.value.candidate ?: return
        mutableState.update { it.copy(candidate = null) }
        work(BackupWork.Restoring) {
            try {
                backups.stageRestore(candidate.backup)
                mutableState.update { it.copy(restarting = true) }
            } catch (e: NotEnoughSpaceException) {
                mutableState.update { it.copy(problem = BackupScreenProblem.NotEnoughSpace(e.neededBytes, e.freeBytes)) }
            } catch (e: IOException) {
                mutableState.update { it.copy(problem = BackupScreenProblem.RestoreFailed(e.message.orEmpty())) }
            }
        }
    }

    override fun cancelRestore() {
        mutableState.update { it.copy(candidate = null) }
        backups.letGo()
    }

    override fun problemShown() = mutableState.update { it.copy(problem = null) }

    /** "Connect Google Drive": first the app's own notice of what it will do in Drive. */
    override fun connectDrive() = mutableState.update { it.copy(driveNotice = true) }

    override fun cancelConnectDrive() = mutableState.update { it.copy(driveNotice = false) }

    override fun continueConnectDrive() {
        mutableState.update { it.copy(driveNotice = false) }
        work(BackupWork.ConnectingDrive) { show(drive.connect()) }
    }

    /** Google's screen is open now; its answer comes to [finishConnectDrive]. */
    fun driveConsentShown() = mutableState.update { it.copy(driveConsent = null) }

    fun finishConnectDrive(resultCode: Int, data: Intent?) = work(BackupWork.ConnectingDrive) { show(drive.finishConnect(resultCode, data)) }

    private fun show(step: DriveConnectStep) = mutableState.update {
        when (step) {
            is DriveConnectStep.AskGoogle -> it.copy(driveConsent = step.consent)
            is DriveConnectStep.Connected, DriveConnectStep.Cancelled -> it
            is DriveConnectStep.NotSetUp -> it.copy(problem = BackupScreenProblem.DriveNotSetUp(step.app, step.detail))
            DriveConnectStep.Offline -> it.copy(problem = BackupScreenProblem.DriveOffline)
            is DriveConnectStep.Failed -> it.copy(problem = BackupScreenProblem.DriveFailed(step.detail))
        }
    }

    /** Google stopped letting the app use my Drive: its screen asks me again, for the same account. */
    override fun reconnectDrive() = work(BackupWork.ConnectingDrive) { show(drive.reconnect()) }

    /** "Back up to Drive now": a daily backup of my data as it is now, then its upload as soon as the network allows. */
    override fun backUpToDriveNow() = work(BackupWork.BackingUpToDrive) {
        when (val made = automatic.backUpNow()) {
            is DailyBackupResult.Failed -> mutableState.update { it.copy(problem = BackupScreenProblem.BackupFailed(made.detail)) }
            else -> drive.uploadNow()
        }
    }

    override fun driveFolderNoticeRead() {
        viewModelScope.launch { drive.folderNoticeRead() }
    }

    override fun disconnectDrive() = mutableState.update { it.copy(driveDisconnectAsked = true) }

    override fun cancelDisconnectDrive() = mutableState.update { it.copy(driveDisconnectAsked = false) }

    override fun confirmDisconnectDrive() {
        mutableState.update { it.copy(driveDisconnectAsked = false) }
        work(BackupWork.DisconnectingDrive) {
            if (!drive.disconnect()) mutableState.update { it.copy(problem = BackupScreenProblem.DriveNotRevoked) }
        }
    }

    private suspend fun refreshSavedBackups() {
        val safety = backups.safetyBackups()
        val daily = automatic.list()
        val bytes = automatic.bytes()
        mutableState.update { it.copy(safetyBackups = safety, dailyBackups = daily, dailyBytes = bytes) }
    }

    companion object {
        /** The argument of the backup screen's route: opened to reconnect Drive. */
        const val ReconnectKey = "reconnect"
        private const val ReconnectStartedKey = "reconnect-started"
    }

    private fun work(kind: BackupWork, block: suspend () -> Unit) {
        if (mutableState.value.work != null) return
        mutableState.update { it.copy(work = kind, saved = if (kind == BackupWork.BackingUp) null else it.saved) }
        viewModelScope.launch {
            try {
                block()
            } finally {
                // While the app restarts, the screen keeps saying so.
                mutableState.update { if (it.restarting) it else it.copy(work = null) }
                refreshSavedBackups()
            }
        }
    }
}
