package io.github.hamidbahreini.remember.ui.screens.backup

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.data.backup.BackupCounts
import io.github.hamidbahreini.remember.data.backup.BackupProblem
import io.github.hamidbahreini.remember.data.backup.RestoreReport
import io.github.hamidbahreini.remember.data.backup.SavedBackup
import io.github.hamidbahreini.remember.data.drive.DriveRestoreProblem
import io.github.hamidbahreini.remember.data.drive.DriveState
import io.github.hamidbahreini.remember.settings.DriveProblem
import io.github.hamidbahreini.remember.settings.DriveProblemKind
import io.github.hamidbahreini.remember.ui.components.embedded
import io.github.hamidbahreini.remember.ui.components.localizedNumber
import io.github.hamidbahreini.remember.ui.components.momentText
import java.time.Instant

/**
 * Backup and restore (SPEC §9): "Back up now" to a file I choose, the daily backups in the app, the connection to my
 * own Google Drive (§9.1), "Restore from a file", and the safety backups the app made before earlier restores. Every
 * restore is checked and confirmed first, and the app restarts to finish it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupScreen(
    state: BackupUiState,
    actions: BackupActions,
    onBackUp: () -> Unit,
    onChooseFile: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val idle = state.work == null
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.backup_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack, enabled = !state.restarting) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding).verticalScroll(rememberScrollState())) {
            state.work?.let { work ->
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    text = stringResource(
                        when {
                            state.restarting -> R.string.backup_work_restarting
                            work == BackupWork.BackingUp -> R.string.backup_work_backing_up
                            work == BackupWork.Checking -> R.string.backup_work_checking
                            work == BackupWork.ConnectingDrive -> R.string.backup_work_connecting_drive
                            work == BackupWork.DisconnectingDrive -> R.string.backup_work_disconnecting_drive
                            work == BackupWork.BackingUpToDrive -> R.string.backup_work_backing_up_for_drive
                            work == BackupWork.DownloadingFromDrive -> R.string.backup_work_downloading_drive
                            else -> R.string.backup_work_restoring
                        },
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }

            Section(R.string.backup_section_back_up) {
                Help(stringResource(R.string.backup_back_up_help))
                Text(
                    text = state.lastBackupAt?.let { stringResource(R.string.backup_last, momentText(it)) } ?: stringResource(R.string.backup_last_never),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Button(onClick = onBackUp, enabled = idle, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.backup_back_up_now)) }
                state.saved?.let { counts ->
                    Notice(stringResource(R.string.backup_saved, countsText(counts)))
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            DailySection(state, enabled = idle, onSwitch = actions::setDailyBackups, onRestore = actions::checkSaved)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            DriveSection(state, enabled = idle, actions = actions)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Section(R.string.backup_section_restore) {
                Help(stringResource(R.string.backup_restore_help))
                OutlinedButton(onClick = actions::restoreFromDrive, enabled = idle, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.backup_restore_from_drive)) }
                OutlinedButton(onClick = onChooseFile, enabled = idle, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.backup_restore_from_file)) }
            }
            if (state.safetyBackups.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Section(R.string.backup_section_safety) {
                    Help(stringResource(R.string.backup_safety_help))
                    for (saved in state.safetyBackups) SavedBackupRow(saved, enabled = idle, onRestore = { actions.checkSaved(saved) })
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(modifier = Modifier.padding(16.dp)) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Text(
                        text = stringResource(R.string.backup_uninstall_warning),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
    }

    state.driveBackups?.let { backups -> DriveBackupsDialog(backups, actions) }
    state.candidate?.let { candidate -> ConfirmRestoreDialog(candidate, onRestore = actions::confirmRestore, onCancel = actions::cancelRestore) }
    state.problem?.let { problem -> ProblemDialog(problem, onClose = actions::problemShown) }
    if (state.driveNotice) DriveNoticeDialog(state.driveFolder, onContinue = actions::continueConnectDrive, onCancel = actions::cancelConnectDrive)
    if (state.driveDisconnectAsked) DisconnectDriveDialog(onDisconnect = actions::confirmDisconnectDrive, onCancel = actions::cancelDisconnectDrive)
}

/** Where the privacy policy is, and the steps for a copy of the app that is not registered with Google (README). */
private const val PrivacyPolicyUrl = "https://hamidbahreini.github.io/remember/privacy.html"
private const val DriveSetupUrl = "https://github.com/HamidBahreini/remember#google-drive-backups-your-own-google-cloud-project"

@Composable
private fun Section(title: Int, content: @Composable () -> Unit) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        content()
    }
}

@Composable
private fun Help(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Notice(text: String) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.padding(12.dp))
    }
}

/** The daily backups in the app (SPEC §9): the switch, how the last one went, and every kept one to restore. */
@Composable
private fun DailySection(state: BackupUiState, enabled: Boolean, onSwitch: (Boolean) -> Unit, onRestore: (SavedBackup) -> Unit) {
    val context = LocalContext.current
    Section(R.string.backup_section_daily) {
        Help(stringResource(R.string.backup_daily_help))
        // The whole line is the switch: tapping the text works too, and a screen reader reads them as one.
        Row(
            modifier = Modifier.fillMaxWidth().toggleable(value = state.dailyEnabled, role = Role.Switch, onValueChange = onSwitch),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.backup_daily_switch), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(end = 12.dp))
            Switch(checked = state.dailyEnabled, onCheckedChange = null)
        }
        val newest = state.dailyBackups.firstOrNull()
        Text(
            text = when {
                newest != null -> stringResource(R.string.backup_daily_last, momentText(newest.madeAt))
                state.dailyEnabled -> stringResource(R.string.backup_daily_none)
                else -> stringResource(R.string.backup_daily_off)
            },
            style = MaterialTheme.typography.bodyLarge,
        )
        state.dailyFailure?.let { failure ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.backup_daily_failed, momentText(failure.at)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                    if (failure.detail.isNotBlank()) {
                        Text(stringResource(R.string.db_problem_detail, embedded(failure.detail)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
            }
        }
        for (saved in state.dailyBackups) SavedBackupRow(saved, enabled = enabled, onRestore = { onRestore(saved) })
        if (state.dailyBackups.isNotEmpty()) Help(stringResource(R.string.backup_daily_space, Formatter.formatShortFileSize(context, state.dailyBytes)))
    }
}

/**
 * Google Drive (SPEC §9.1): "Connect"; or the account and folder the backups go to, how the uploads go (the last one
 * that succeeded, what the upload waits for, a problem I must act on), "Back up to Drive now" and
 * "Disconnect".
 */
@Composable
private fun DriveSection(state: BackupUiState, enabled: Boolean, actions: BackupActions) {
    Section(R.string.backup_section_drive) {
        Help(stringResource(R.string.backup_drive_help))
        val drive = state.drive
        if (drive !is DriveState.Connected) {
            OutlinedButton(onClick = actions::connectDrive, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.backup_drive_connect))
            }
            return@Section
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.backup_drive_account, embedded(drive.account)), style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = stringResource(R.string.backup_drive_folder, embedded(drive.folderName)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = actions::disconnectDrive, enabled = enabled) { Text(stringResource(R.string.backup_drive_disconnect)) }
        }
        val status = state.driveStatus
        Text(
            text = status.lastUploadAt?.let { stringResource(R.string.backup_drive_last_upload, momentText(it)) } ?: stringResource(R.string.backup_drive_no_upload),
            style = MaterialTheme.typography.bodyLarge,
        )
        val activity = when (state.driveActivity) {
            DriveActivity.Idle -> null
            DriveActivity.Uploading -> R.string.backup_drive_uploading
            DriveActivity.WaitingRoaming -> R.string.backup_drive_waiting_roaming
            DriveActivity.WaitingForNetwork -> R.string.backup_drive_waiting_network
            DriveActivity.Starting -> R.string.backup_drive_starting
            DriveActivity.WaitingToRetry -> R.string.backup_drive_waiting_retry
        }
        activity?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
        status.problem?.let { problem -> DriveProblemCard(problem, enabled, onReconnect = actions::reconnectDrive) }
        if (state.driveFolderMade) FolderNote(stringResource(R.string.backup_drive_folder_made, embedded(state.driveFolder)), actions::driveFolderMadeRead)
        status.folderRenewedAt?.let { at -> FolderNote(stringResource(R.string.backup_drive_folder_renewed, momentText(at)), actions::driveFolderNoticeRead) }
        if (!state.dailyEnabled) Help(stringResource(R.string.backup_drive_daily_off))
        OutlinedButton(
            onClick = actions::backUpToDriveNow,
            enabled = enabled && state.driveActivity != DriveActivity.Uploading,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.backup_drive_now)) }
    }
}

/** A problem with the uploads that I must know about: what happened, and what I can do. */
@Composable
private fun DriveProblemCard(problem: DriveProblem, enabled: Boolean, onReconnect: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val text = when (problem.kind) {
                DriveProblemKind.Reconnect -> stringResource(R.string.backup_drive_problem_reconnect)
                DriveProblemKind.DriveFull -> stringResource(R.string.backup_drive_problem_full)
                DriveProblemKind.NotSetUp -> stringResource(R.string.backup_drive_problem_not_set_up)
                DriveProblemKind.Failed -> stringResource(R.string.backup_drive_problem_failed, momentText(problem.at))
            }
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
            if (problem.kind == DriveProblemKind.Failed || problem.kind == DriveProblemKind.NotSetUp) {
                if (problem.detail.isNotBlank()) {
                    Text(stringResource(R.string.db_problem_detail, embedded(problem.detail)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
            if (problem.kind == DriveProblemKind.Reconnect) {
                Button(onClick = onReconnect, enabled = enabled, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.backup_drive_reconnect)) }
            }
        }
    }
}

/** A note about the backup folder in Drive, until I read it. */
@Composable
private fun FolderNote(text: String, onRead: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(start = 12.dp, top = 12.dp, end = 12.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
            TextButton(onClick = onRead, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.action_ok)) }
        }
    }
}

/**
 * The app's own words before Google's consent screen (Google API Services User Data Policy): what it will do in
 * Drive, what it won't, and a link to the privacy policy.
 */
@Composable
private fun DriveNoticeDialog(folder: String, onContinue: () -> Unit, onCancel: () -> Unit) {
    val links = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.drive_notice_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.drive_notice_intro))
                Bullet(stringResource(R.string.drive_notice_folder, embedded(folder)))
                Bullet(stringResource(R.string.drive_notice_upload))
                Bullet(stringResource(R.string.drive_notice_own_files))
                Text(stringResource(R.string.drive_notice_nothing_else), fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.drive_notice_next))
                TextButton(onClick = { runCatching { links.openUri(PrivacyPolicyUrl) } }) { Text(stringResource(R.string.drive_notice_privacy)) }
            }
        },
        confirmButton = { TextButton(onClick = onContinue) { Text(stringResource(R.string.action_continue)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun Bullet(text: String) {
    Row {
        Text("•", modifier = Modifier.padding(end = 8.dp))
        Text(text)
    }
}

@Composable
private fun DisconnectDriveDialog(onDisconnect: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.drive_disconnect_title)) },
        text = { Text(stringResource(R.string.drive_disconnect_body)) },
        confirmButton = { TextButton(onClick = onDisconnect) { Text(stringResource(R.string.drive_disconnect_confirm)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Google doesn't know this copy of the app: what an Android client in Google Cloud needs, and a link to the steps. */
@Composable
private fun DriveNotSetUpDialog(problem: BackupScreenProblem.DriveNotSetUp, onClose: () -> Unit) {
    val links = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.drive_not_set_up_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.drive_not_set_up_body))
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(R.string.drive_not_set_up_package), style = MaterialTheme.typography.labelLarge)
                        SetupValue(problem.app.packageName)
                        if (problem.app.sha1.isNotEmpty()) {
                            Text(stringResource(R.string.drive_not_set_up_sha1), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                            SetupValue(problem.app.sha1)
                        }
                    }
                }
                TextButton(onClick = { runCatching { links.openUri(DriveSetupUrl) } }) { Text(stringResource(R.string.drive_not_set_up_steps)) }
                if (problem.detail.isNotBlank()) {
                    Text(stringResource(R.string.db_problem_detail, embedded(problem.detail)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.action_ok)) } },
    )
}

/** A value to type into Google Cloud exactly as shown: left to right in both languages, every character distinct. */
@Composable
private fun SetupValue(value: String) {
    Text(
        text = value,
        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** A backup the app keeps: when it was made, what it holds and its size, and "Restore". */
@Composable
private fun SavedBackupRow(saved: SavedBackup, enabled: Boolean, onRestore: () -> Unit) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f)) {
            Text(momentText(saved.madeAt), style = MaterialTheme.typography.bodyLarge)
            val size = Formatter.formatShortFileSize(context, saved.bytes)
            Text(
                text = saved.counts?.let { stringResource(R.string.backup_safety_details, shortCountsText(it), size) } ?: size,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onRestore, enabled = enabled) { Text(stringResource(R.string.backup_safety_restore)) }
    }
}

@Composable
private fun ConfirmRestoreDialog(candidate: RestoreCandidate, onRestore: () -> Unit, onCancel: () -> Unit) {
    val manifest = candidate.backup.manifest
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.backup_confirm_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                candidate.fromDrive?.let { Text(stringResource(R.string.backup_confirm_from_drive, phoneText(it))) }
                Text(stringResource(R.string.backup_confirm_made, momentText(manifest.created), embedded(manifest.appVersion)))
                Text(stringResource(R.string.backup_confirm_holds, countsText(manifest.counts)))
                Text(stringResource(R.string.backup_confirm_checked), fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.backup_confirm_replaces, countsText(candidate.now)))
                Text(stringResource(R.string.backup_confirm_restart))
            }
        },
        confirmButton = { TextButton(onClick = onRestore) { Text(stringResource(R.string.backup_confirm_restore), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun ProblemDialog(problem: BackupScreenProblem, onClose: () -> Unit) {
    if (problem is BackupScreenProblem.DriveNotSetUp) return DriveNotSetUpDialog(problem, onClose)
    val context = LocalContext.current
    val (title, text) = when (problem) {
        is BackupScreenProblem.DriveNotSetUp -> error("shown above")
        BackupScreenProblem.DriveOffline -> R.string.drive_offline_title to stringResource(R.string.drive_offline_body)
        is BackupScreenProblem.DriveFailed -> R.string.drive_failed_title to stringResource(R.string.drive_failed_body)
        BackupScreenProblem.DriveNotRevoked -> R.string.drive_not_revoked_title to stringResource(R.string.drive_not_revoked_body)
        is BackupScreenProblem.BackupFailed -> R.string.backup_failed_title to stringResource(R.string.backup_failed_body)
        is BackupScreenProblem.NotEnoughSpace -> R.string.backup_cant_restore_title to stringResource(
            R.string.backup_problem_space,
            Formatter.formatShortFileSize(context, problem.neededBytes),
            Formatter.formatShortFileSize(context, problem.freeBytes),
        )
        is BackupScreenProblem.RestoreFailed -> R.string.backup_cant_restore_title to stringResource(R.string.backup_problem_restore_failed)
        is BackupScreenProblem.DriveRestoreFailed -> R.string.drive_restore_failed_title to stringResource(
            when (problem.problem) {
                DriveRestoreProblem.Offline -> R.string.drive_restore_failed_offline
                DriveRestoreProblem.Damaged -> R.string.drive_restore_failed_damaged
                DriveRestoreProblem.Reconnect -> R.string.drive_restore_failed_reconnect
                DriveRestoreProblem.NotConnected -> R.string.drive_restore_failed_not_connected
                DriveRestoreProblem.NotSetUp, DriveRestoreProblem.Failed -> R.string.drive_restore_failed_other
            },
        )
        is BackupScreenProblem.CantRestore -> R.string.backup_cant_restore_title to when (val reason = problem.problem) {
            BackupProblem.Unreadable -> stringResource(R.string.backup_problem_unreadable)
            BackupProblem.NotABackup -> stringResource(R.string.backup_problem_not_a_backup)
            is BackupProblem.TooNew -> stringResource(R.string.backup_problem_too_new)
            is BackupProblem.Damaged -> stringResource(R.string.backup_problem_damaged, embedded(reason.path))
            is BackupProblem.Missing -> stringResource(R.string.backup_problem_missing, embedded(reason.path))
            is BackupProblem.Unexpected -> stringResource(R.string.backup_problem_unexpected, embedded(reason.path))
            BackupProblem.DatabaseDamaged -> stringResource(R.string.backup_problem_database)
            is BackupProblem.CountsDiffer -> stringResource(R.string.backup_problem_counts, countsText(reason.manifest), countsText(reason.found))
        }
    }
    val detail = when (problem) {
        is BackupScreenProblem.BackupFailed -> problem.detail
        is BackupScreenProblem.RestoreFailed -> problem.detail
        is BackupScreenProblem.DriveFailed -> problem.detail
        is BackupScreenProblem.DriveRestoreFailed -> problem.detail
        else -> ""
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text)
                if (detail.isNotBlank()) {
                    Text(stringResource(R.string.db_problem_detail, detail), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.action_ok)) } },
    )
}

/**
 * Shown once after a restore, until I close it (SPEC §9): what the backup's manifest says next to what arrived.
 */
@Composable
fun RestoreReportDialog(report: RestoreReport, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = {}, // only the button closes it: the numbers matter
        title = { Text(stringResource(if (report.complete) R.string.restore_report_title else R.string.restore_report_title_differs)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                val created = runCatching { Instant.parse(report.backupCreatedAt) }.getOrNull()
                if (created != null) Text(stringResource(R.string.restore_report_backup_of, momentText(created), embedded(report.backupAppVersion)))
                ReportRow(stringResource(R.string.restore_report_column_what), stringResource(R.string.restore_report_column_backup), stringResource(R.string.restore_report_column_arrived), header = true)
                for ((label, expected, arrived) in listOf(
                    Triple(R.string.restore_report_notes, report.expected.notes, report.arrived.notes),
                    Triple(R.string.restore_report_cards, report.expected.cards, report.arrived.cards),
                    Triple(R.string.restore_report_answers, report.expected.reviewLogs, report.arrived.reviewLogs),
                    Triple(R.string.restore_report_media, report.expected.mediaFiles, report.arrived.mediaFiles),
                )) {
                    ReportRow(stringResource(label), localizedNumber(expected), localizedNumber(arrived), differs = expected != arrived)
                }
                Text(
                    text = stringResource(
                        when {
                            report.complete -> R.string.restore_report_all_arrived
                            !report.settingsRestored && report.expected == report.arrived -> R.string.restore_report_settings_missing
                            else -> R.string.restore_report_differs
                        },
                    ),
                    fontWeight = FontWeight.Bold,
                )
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.action_ok)) } },
    )
}

@Composable
private fun ReportRow(what: String, backup: String, arrived: String, header: Boolean = false, differs: Boolean = false) {
    val style = if (header) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyLarge
    val color = if (differs) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(what, style = style, color = color, modifier = Modifier.weight(1.6f))
        Text(backup, style = style, color = color, modifier = Modifier.weight(1f))
        Text(arrived, style = style, color = color, modifier = Modifier.weight(1f))
    }
}

/** "68 notes, 118 cards, 33 answers, 30 media files" */
@Composable
internal fun countsText(counts: BackupCounts): String = listOf(
    pluralStringResource(R.plurals.backup_count_notes, counts.notes, localizedNumber(counts.notes)),
    pluralStringResource(R.plurals.backup_count_cards, counts.cards, localizedNumber(counts.cards)),
    pluralStringResource(R.plurals.backup_count_answers, counts.reviewLogs, localizedNumber(counts.reviewLogs)),
    pluralStringResource(R.plurals.backup_count_media, counts.mediaFiles, localizedNumber(counts.mediaFiles)),
).joinToString(stringResource(R.string.list_separator))

/** "68 notes, 118 cards" */
@Composable
private fun shortCountsText(counts: BackupCounts): String = listOf(
    pluralStringResource(R.plurals.backup_count_notes, counts.notes, localizedNumber(counts.notes)),
    pluralStringResource(R.plurals.backup_count_cards, counts.cards, localizedNumber(counts.cards)),
).joinToString(stringResource(R.string.list_separator))
