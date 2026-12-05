package io.github.hamidbahreini.remember.ui.screens.backup

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.hamidbahreini.remember.data.backup.AutomaticBackups
import io.github.hamidbahreini.remember.data.backup.BackupCheck
import io.github.hamidbahreini.remember.data.backup.BackupCounts
import io.github.hamidbahreini.remember.data.backup.BackupProblem
import io.github.hamidbahreini.remember.data.backup.BackupRepository
import io.github.hamidbahreini.remember.data.backup.NotEnoughSpaceException
import io.github.hamidbahreini.remember.data.backup.SavedBackup
import io.github.hamidbahreini.remember.settings.AutomaticBackupFailure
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
enum class BackupWork { BackingUp, Checking, Restoring }

/** A checked backup that waits for my "Restore", with what the app holds now (it will be replaced). */
data class RestoreCandidate(val backup: BackupCheck.Valid, val now: BackupCounts)

/** Something went wrong; shown in a dialog. */
sealed interface BackupScreenProblem {
    data class BackupFailed(val detail: String) : BackupScreenProblem
    data class CantRestore(val problem: BackupProblem) : BackupScreenProblem
    data class NotEnoughSpace(val neededBytes: Long, val freeBytes: Long) : BackupScreenProblem
    data class RestoreFailed(val detail: String) : BackupScreenProblem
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
}

@HiltViewModel
class BackupViewModel @Inject constructor(
    private val backups: BackupRepository,
    private val automatic: AutomaticBackups,
) : ViewModel(), BackupActions {
    private val mutableState = MutableStateFlow(BackupUiState())

    val state: StateFlow<BackupUiState> = combine(mutableState, backups.lastBackupAt, automatic.enabled, automatic.failure) { state, last, enabled, failure ->
        state.copy(lastBackupAt = last, dailyEnabled = enabled, dailyFailure = failure)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BackupUiState())

    init {
        // Again after every daily backup made while the screen is open.
        viewModelScope.launch { automatic.updates.collect { refreshSavedBackups() } }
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

    private suspend fun refreshSavedBackups() {
        val safety = backups.safetyBackups()
        val daily = automatic.list()
        val bytes = automatic.bytes()
        mutableState.update { it.copy(safetyBackups = safety, dailyBackups = daily, dailyBytes = bytes) }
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
