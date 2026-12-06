package io.github.hamidbahreini.remember.ui.screens.backup

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.data.drive.DriveRestoreChoice
import io.github.hamidbahreini.remember.data.drive.DriveRestoreProblem
import io.github.hamidbahreini.remember.ui.components.embedded
import io.github.hamidbahreini.remember.ui.components.momentText

/**
 * "Restore from Google Drive" (SPEC §9.1): the complete backups in the app's folder, newest first, of every phone,
 * each with when it was made, the phone and the app version, and what it holds, so I can pick the right one. Choosing
 * one downloads and checks it; I am asked before anything is replaced.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DriveBackupsDialog(backups: DriveBackupsUi, actions: BackupActions) {
    Dialog(onDismissRequest = actions::closeDriveBackups, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column {
                TopAppBar(
                    title = { Text(stringResource(R.string.drive_backups_title)) },
                    navigationIcon = {
                        IconButton(onClick = actions::closeDriveBackups) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_cancel))
                        }
                    },
                )
                when (backups) {
                    DriveBackupsUi.Loading -> Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(stringResource(R.string.drive_backups_loading), style = MaterialTheme.typography.bodyLarge)
                    }
                    is DriveBackupsUi.Found -> if (backups.backups.isEmpty()) {
                        Text(stringResource(R.string.drive_backups_none), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(16.dp))
                    } else {
                        LazyColumn {
                            item {
                                Text(
                                    stringResource(R.string.drive_backups_help),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                            items(backups.backups, key = { it.backup.record.id }) { choice -> DriveBackupRow(choice, onChoose = { actions.chooseDriveBackup(choice) }) }
                        }
                    }
                    is DriveBackupsUi.Problem -> DriveBackupsProblem(backups, actions)
                }
            }
        }
    }
}

@Composable
private fun DriveBackupRow(choice: DriveRestoreChoice, onChoose: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onChoose).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(momentText(choice.madeAt), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.drive_backup_made_by, phoneText(choice), embedded(choice.appVersion)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(countsText(choice.counts), style = MaterialTheme.typography.bodyMedium)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun DriveBackupsProblem(problem: DriveBackupsUi.Problem, actions: BackupActions) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(
                when (problem.problem) {
                    DriveRestoreProblem.Offline -> R.string.drive_backups_offline
                    DriveRestoreProblem.Reconnect -> R.string.drive_backups_reconnect
                    DriveRestoreProblem.NotConnected -> R.string.drive_backups_not_connected
                    DriveRestoreProblem.NotSetUp -> R.string.drive_backups_not_set_up
                    DriveRestoreProblem.Damaged, DriveRestoreProblem.Failed -> R.string.drive_backups_failed
                },
            ),
            style = MaterialTheme.typography.bodyLarge,
        )
        if (problem.detail.isNotBlank() && problem.problem == DriveRestoreProblem.Failed) {
            Text(stringResource(R.string.db_problem_detail, problem.detail), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        when (problem.problem) {
            DriveRestoreProblem.Reconnect -> Button(onClick = actions::reconnectForDriveBackups) { Text(stringResource(R.string.backup_drive_reconnect)) }
            DriveRestoreProblem.NotConnected -> Button(onClick = actions::restoreFromDrive) { Text(stringResource(R.string.backup_drive_connect)) }
            else -> Button(onClick = actions::reloadDriveBackups) { Text(stringResource(R.string.drive_backups_retry)) }
        }
    }
}

/** "Google Pixel 8", or "This phone (Google Pixel 8)" for a backup this installation made. */
@Composable
internal fun phoneText(choice: DriveRestoreChoice): String {
    val name = embedded(choice.phone.ifBlank { stringResource(R.string.drive_backup_unknown_phone) })
    return if (choice.thisPhone) stringResource(R.string.drive_backup_this_phone, name) else name
}
