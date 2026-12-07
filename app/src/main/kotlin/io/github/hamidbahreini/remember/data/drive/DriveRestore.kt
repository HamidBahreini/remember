package io.github.hamidbahreini.remember.data.drive

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.hamidbahreini.remember.data.backup.AutomaticBackups
import io.github.hamidbahreini.remember.data.backup.BackupCheck
import io.github.hamidbahreini.remember.data.backup.BackupCounts
import io.github.hamidbahreini.remember.data.backup.BackupFolders
import io.github.hamidbahreini.remember.data.backup.BackupMediaStore
import io.github.hamidbahreini.remember.data.backup.BackupProblem
import io.github.hamidbahreini.remember.data.backup.BackupVerifier
import io.github.hamidbahreini.remember.data.db.PreMigrationBackup
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.settings.DriveAccount
import java.io.File
import java.io.IOException
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException

/** A complete backup in my Drive that I can restore, with what the list shows so I can pick the right one. */
data class DriveRestoreChoice(
    val backup: DriveBackup,
    /** The files of the media folder in Drive, where its pictures and recordings are. */
    val media: List<DriveItem>,
    /** Made by this installation of the app ("this phone"). */
    val thisPhone: Boolean,
) {
    val madeAt: Instant get() = backup.madeAt

    /** The phone that made it, e.g. "Google Pixel 8". */
    val phone: String get() = backup.content.device.name
    val appVersion: String get() = backup.content.manifest.appVersion
    val counts: BackupCounts get() = backup.content.manifest.counts
}

/** Why the backups in Drive can't be listed or brought to the phone now. */
enum class DriveRestoreProblem {
    NotConnected,

    /** Google asks me to allow access again. */
    Reconnect,

    /** Google or Drive can't be reached, or the connection broke off. */
    Offline,

    /** Google doesn't know this copy of the app, or the Drive API is off. */
    NotSetUp,

    /** A file of the backup is missing in Drive or is not the file its record names. */
    Damaged,
    Failed,
}

/** The backups in my Drive, newest first, or why they can't be listed. */
sealed interface DriveBackupList {
    data class Found(val backups: List<DriveRestoreChoice>) : DriveBackupList

    data class Problem(val problem: DriveRestoreProblem, val detail: String = "") : DriveBackupList
}

/** A backup brought from Drive: ready to restore, or why not. Until it is restored, nothing on the phone changed. */
sealed interface DriveFetch {
    /** Downloaded and checked completely; [store] holds its pictures and recordings for the restore. */
    data class Ready(val check: BackupCheck.Valid, val store: BackupMediaStore) : DriveFetch

    /** Downloaded whole, but the check refused it (for example made by a newer version of the app). */
    data class Invalid(val problem: BackupProblem) : DriveFetch

    /** The phone has too little free space for the download. */
    data class NotEnoughSpace(val neededBytes: Long, val freeBytes: Long) : DriveFetch

    data class Problem(val problem: DriveRestoreProblem, val detail: String = "") : DriveFetch
}

/**
 * A restore from my Google Drive (SPEC §9.1), on this phone or on a new one: the backups of every phone in the app's
 * folder, and one of them brought to the phone.
 *
 * Download first, change later: the backup's zip and the pictures and recordings it needs go to a folder of their own
 * ([BackupFolders.fromDrive]), each file checked against the record, then the whole backup is checked like any other
 * ([BackupVerifier]). Only after that, and after I confirm, does the usual restore make its safety backup and replace
 * my data. If anything fails or breaks off before, the folder is removed and nothing else has changed. Pictures and
 * recordings the app keeps already ([AutomaticBackups.store]) are taken from there, checked the same way.
 *
 * This only reads Drive: it makes no folder and moves nothing to the trash.
 */
@Singleton
class DriveRestore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: AppSettings,
    private val tokens: DriveTokens,
    private val api: DriveApi,
    private val reader: DriveBackupReader,
    private val config: DriveConfig,
    private val automatic: AutomaticBackups,
    private val folders: BackupFolders,
) {
    /** The complete backups in the app's folder, of every phone, newest first. */
    suspend fun list(): DriveBackupList = withContext(Dispatchers.IO) {
        val account = settings.driveAccount.first() ?: return@withContext DriveBackupList.Problem(DriveRestoreProblem.NotConnected)
        try {
            tokens.withToken(account) { token -> DriveBackupList.Found(backups(token, account)) }
        } catch (e: IOException) {
            problem(e).let { (problem, detail) -> DriveBackupList.Problem(problem, detail) }
        } catch (e: SerializationException) {
            DriveBackupList.Problem(DriveRestoreProblem.Failed, e.message.orEmpty())
        }
    }

    private suspend fun backups(token: String, account: DriveAccount): List<DriveRestoreChoice> {
        val folderId = folder(token, account) ?: return emptyList()
        // The app makes the media folder before its first upload, so without one there is no complete backup.
        val mediaFolderId = api.findFolder(token, DriveBackupLayout.MediaFolderName, parent = folderId) ?: return emptyList()
        val contents = reader.contents(token, folderId, mediaFolderId)
        val installation = settings.installationId()
        return DriveRetention.complete(contents).map { DriveRestoreChoice(it, contents.media, thisPhone = it.content.device.id == installation) }
    }

    /** The backup folder I connected, or, if it is gone, one the app made with the same name; null if there is none. */
    private suspend fun folder(token: String, account: DriveAccount): String? {
        val connected = api.item(token, account.folderId)
        if (connected != null && !connected.trashed && connected.mimeType == DriveApi.FolderType) return account.folderId
        return api.findFolder(token, config.folderName)
    }

    /**
     * Downloads [choice] into the app's restore folder and checks it completely. A [DriveFetch.Ready] backup stays
     * there for the restore (which removes it) or until [letGo]; anything else leaves nothing behind.
     */
    suspend fun fetch(choice: DriveRestoreChoice): DriveFetch = withContext(Dispatchers.IO) {
        val account = settings.driveAccount.first() ?: return@withContext DriveFetch.Problem(DriveRestoreProblem.NotConnected)
        letGo()
        folders.fromDrive.mkdirs()
        val store = BackupMediaStore(File(folders.fromDrive, "media"), fallback = automatic.store)
        val toDownload = choice.backup.content.media.filterNot { store.has(it.sha256, it.size) }
        val needed = choice.backup.content.backup.size + toDownload.sumOf { it.size } + SpareBytes
        val free = PreMigrationBackup.freeBytes(context)
        if (free < needed) {
            letGo()
            return@withContext DriveFetch.NotEnoughSpace(needed, free)
        }
        val stem = choice.backup.stem
        val media = choice.backup.content.media.size
        Log.i(Tag, "restore of $stem: downloading the zip (${choice.backup.content.backup.size} bytes) and ${toDownload.size} of $media pictures and recordings; ${media - toDownload.size} are in the app already")
        var ready = false
        try {
            val zip = File(folders.fromDrive, "backup.zip")
            tokens.withToken(account) { token -> reader.download(token, choice.backup, choice.media, zip, store) }
            when (val check = BackupVerifier.check(zip, File(folders.work, "check-${System.nanoTime()}"), store)) {
                is BackupCheck.Valid -> DriveFetch.Ready(check, store).also { ready = true }
                is BackupCheck.Invalid -> DriveFetch.Invalid(check.problem)
            }.also { Log.i(Tag, "restore of $stem: ${if (ready) "downloaded and checked, ready to restore" else "the check refused it: $it"}") }
        } catch (e: IOException) {
            problem(e).let { (problem, detail) -> DriveFetch.Problem(problem, detail) }.also { Log.i(Tag, "restore of $stem stopped: ${it.problem}") }
        } finally {
            if (!ready) letGo()
        }
    }

    /** Removes a backup brought from Drive that is not going to be restored. */
    fun letGo() {
        folders.fromDrive.deleteRecursively()
    }

    private fun problem(e: IOException): Pair<DriveRestoreProblem, String> = when {
        e is DriveAccessRemoved -> DriveRestoreProblem.Reconnect
        e is DriveFileMismatch -> DriveRestoreProblem.Damaged
        e is DriveException && e.apiOff -> DriveRestoreProblem.NotSetUp
        e is DriveException && e.code == 401 -> DriveRestoreProblem.Reconnect
        e is DriveException && !e.temporary -> DriveRestoreProblem.Failed
        else -> DriveRestoreProblem.Offline // no network, the connection broke off, or Drive is busy
    } to (e.message ?: e.javaClass.simpleName)

    private companion object {
        const val Tag = DriveLogTag

        /** Room to spare on top of what the download writes. */
        const val SpareBytes = 20L * 1024 * 1024
    }
}
