package io.github.hamidbahreini.remember.data.drive

import android.util.Log
import io.github.hamidbahreini.remember.data.backup.AutomaticBackups
import io.github.hamidbahreini.remember.data.backup.BackupFolders
import io.github.hamidbahreini.remember.data.backup.BackupFormat
import io.github.hamidbahreini.remember.data.backup.DailyBackupResult
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.settings.DriveAccount
import io.github.hamidbahreini.remember.settings.DriveProblem
import io.github.hamidbahreini.remember.settings.DriveProblemKind
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException

/** What an upload to Drive did. */
sealed interface DriveUploadResult {
    /** The newest daily backup is complete in Drive ([uploadedFiles] of its files had to be sent, [trashedFiles] old ones went to the trash). */
    data class Done(val stem: String, val uploadedFiles: Int, val trashedFiles: Int, val folderRenewed: Boolean) : DriveUploadResult

    /** Drive is not connected. */
    data object NotConnected : DriveUploadResult

    /**
     * The app holds no study of mine yet (a new installation, with only the built-in lessons), so there is nothing to
     * protect: no upload. A new phone then never puts an empty backup at the top of the list I restore from.
     */
    data object NothingToUpload : DriveUploadResult

    /** The network went away, or Drive is busy: tried again later by itself, without a word. */
    data class TryLater(val detail: String) : DriveUploadResult

    /** I must act (connect again, free space, set Google Cloud up), or something went wrong that a retry may not fix. */
    data class Problem(val problem: DriveProblem) : DriveUploadResult
}

/** Something on the phone was not as the upload expected (the backup or a picture changed meanwhile): try again later. */
private class LocalChanged(message: String) : IOException(message)

/**
 * Copies the newest daily backup to my Google Drive (SPEC §9.1), complete or not at all:
 * 1. the pictures and recordings that Drive doesn't have yet, each once, named by its SHA-256;
 * 2. the backup itself (database, settings and its manifest);
 * 3. last, its record ([DriveBackupRecord]).
 * Every file is checked against the checksum Drive reports. Then the folder is listed again and the backup must be
 * complete there ([DriveRetention.complete]); only then the upload counts, and old backups of this phone are thinned
 * out ([DriveRetention.plan]). An upload that was cut off leaves no complete backup behind: the next run uses what
 * arrived whole and sends the rest.
 */
@Singleton
class DriveUploader @Inject constructor(
    private val settings: AppSettings,
    private val tokens: DriveTokens,
    private val api: DriveApi,
    private val reader: DriveBackupReader,
    private val config: DriveConfig,
    private val automatic: AutomaticBackups,
    private val folders: BackupFolders,
    private val clock: Clock,
) {
    private val running = Mutex()

    suspend fun upload(): DriveUploadResult = withContext(Dispatchers.IO) {
        running.withLock {
            val account = settings.driveAccount.first() ?: return@withLock DriveUploadResult.NotConnected
            val work = File(folders.work, "drive-${System.nanoTime()}")
            try {
                tokens.withToken(account) { token -> uploadNewest(token, work) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: DriveAccessRemoved) {
                problem(DriveProblemKind.Reconnect, e.message.orEmpty())
            } catch (e: DriveException) {
                when {
                    e.driveFull -> problem(DriveProblemKind.DriveFull, e.message.orEmpty())
                    e.apiOff -> problem(DriveProblemKind.NotSetUp, e.message.orEmpty())
                    e.code == 401 -> problem(DriveProblemKind.Reconnect, e.message.orEmpty())
                    e.temporary || e.code == 404 -> DriveUploadResult.TryLater(e.message.orEmpty())
                    else -> problem(DriveProblemKind.Failed, e.message.orEmpty())
                }
            } catch (e: IOException) {
                // No network, a connection cut off, or a backup that changed on the phone meanwhile.
                DriveUploadResult.TryLater(e.message ?: e.javaClass.simpleName)
            } catch (e: SerializationException) {
                problem(DriveProblemKind.Failed, e.message.orEmpty())
            } catch (e: IllegalArgumentException) {
                problem(DriveProblemKind.Failed, e.message.orEmpty())
            } finally {
                work.deleteRecursively()
            }
        }
    }

    private suspend fun problem(kind: DriveProblemKind, detail: String): DriveUploadResult.Problem {
        val problem = DriveProblem(kind, clock.instant(), detail)
        settings.setDriveProblem(problem)
        return DriveUploadResult.Problem(problem)
    }

    /** A copy of the newest daily backup in [work], taken while no daily backup thins them out. */
    private suspend fun newestDailyBackup(work: File): File = automatic.lock.withLock {
        val newest = automatic.list().firstOrNull() ?: throw LocalChanged("no daily backup")
        File(work, newest.file.name).also { newest.file.copyTo(it, overwrite = true) }
    }

    private suspend fun uploadNewest(token: String, work: File): DriveUploadResult {
        // The account and folder may have changed while this ran (a reconnect); always the latest.
        val account = settings.driveAccount.first() ?: return DriveUploadResult.NotConnected
        work.mkdirs()

        // The newest daily backup, copied while no daily backup thins them out, so it can't vanish during the upload.
        // Without one (Drive just connected, no daily backup yet), one is made now.
        var madeNow = false
        if (automatic.list().isEmpty()) {
            if (automatic.backUpNow() is DailyBackupResult.Failed) throw LocalChanged("no daily backup could be made")
            madeNow = true
        }
        var zip = newestDailyBackup(work)
        var manifest = BackupFormat.manifestOf(zip) ?: throw LocalChanged("the daily backup can't be read")
        if (manifest.holdsMyStudy == false && !madeNow) {
            // Made before my study came, for example on a new phone before a restore: a fresh one says what is there now.
            if (automatic.backUpNow() is DailyBackupResult.Failed) throw LocalChanged("no daily backup could be made")
            zip = newestDailyBackup(work)
            manifest = BackupFormat.manifestOf(zip) ?: throw LocalChanged("the daily backup can't be read")
        }
        require(manifest.formatVersion == BackupFormat.SeparateMediaFormatVersion) { "not a daily backup: ${zip.name}" }
        if (manifest.holdsMyStudy == false) {
            Log.i(Tag, "nothing to upload: the app holds no study of mine yet, only the built-in lessons")
            return DriveUploadResult.NothingToUpload
        }
        val device = DriveDevice(settings.installationId(), config.deviceName)
        val stem = DriveBackupLayout.stem(zip.name, device)

        val counts = manifest.counts
        Log.i(Tag, "upload of $stem: ${zip.length()} bytes; ${counts.notes} notes, ${counts.cards} cards, ${counts.reviewLogs} answers, ${manifest.separateMedia.size} pictures and recordings")
        val (folderId, renewed) = folder(token, account)
        if (renewed) Log.i(Tag, "the backup folder was gone; a new one was made")
        val mediaFolderId = api.findFolder(token, DriveBackupLayout.MediaFolderName, parent = folderId)
            ?: api.createFolder(token, DriveBackupLayout.MediaFolderName, parent = folderId)
        var uploaded = 0

        // 1. Pictures and recordings, each only if Drive doesn't hold it whole already.
        val mediaThere = api.children(token, mediaFolderId)
        val media = manifest.separateMedia.distinctBy { it.sha256 }.map { needed ->
            val there = mediaThere.filter { it.name == needed.sha256 }
            val whole = there.firstOrNull { it.bytes == needed.size && !it.sha256Checksum.isNullOrEmpty() && it.sha256Checksum.lowercase() == needed.sha256 }
            if (whole != null) {
                DriveFileSum(needed.sha256, needed.size, needed.sha256, whole.md5Checksum?.lowercase() ?: sums(automatic.store.file(needed.sha256)).md5)
            } else {
                val source = automatic.store.file(needed.sha256)
                val sum = sums(source)
                if (sum.size != needed.size || sum.sha256 != needed.sha256) throw LocalChanged("${needed.path} changed in the store")
                if (there.none { it.matches(sum.size, sum.sha256, sum.md5) }) {
                    send(token, source, needed.sha256, mediaFolderId, DriveBackupLayout.MediaType, DriveBackupLayout.MediaKind, device, sum)
                    uploaded++
                }
                DriveFileSum(needed.sha256, sum.size, sum.sha256, sum.md5)
            }
        }

        // 2. The backup itself, unless an earlier run that was cut off sent it whole already.
        val zipSum = sums(zip)
        val zipName = DriveBackupLayout.zipName(stem)
        val folderItems = api.children(token, folderId)
        if (folderItems.none { it.name == zipName && it.matches(zipSum.size, zipSum.sha256, zipSum.md5) }) {
            send(token, zip, zipName, folderId, DriveBackupLayout.ZipType, DriveBackupLayout.BackupKind, device, zipSum)
            uploaded++
        }

        // 3. Last, the record that makes it count.
        val record = DriveBackupRecord(device = device, backup = DriveFileSum(zipName, zipSum.size, zipSum.sha256, zipSum.md5), media = media, manifest = manifest)
        val recordName = DriveBackupLayout.recordName(stem)
        val recordFile = File(work, recordName).apply { writeText(DriveBackupLayout.json.encodeToString(DriveBackupRecord.serializer(), record)) }
        val existing = folderItems.filter { it.name == recordName }
        if (existing.none { reader.record(token, it) == record }) {
            send(token, recordFile, recordName, folderId, DriveBackupLayout.RecordType, DriveBackupLayout.RecordKind, device, sums(recordFile))
            uploaded++
        }

        // Read back from Drive: only a backup that is complete there counts.
        val contents = reader.contents(token, folderId, mediaFolderId)
        if (DriveRetention.complete(contents).none { it.stem == stem && it.content.device.id == device.id && it.content.backup.sha256 == zipSum.sha256 }) {
            throw DriveException(200, "incomplete", "the backup is not complete in Drive after the upload")
        }
        settings.setDriveUploaded(clock.instant())
        Log.i(Tag, "$stem is complete in Drive ($uploaded files sent; ${contents.folder.size} files in the folder, ${contents.media.size} in media, ${contents.elsewhere.size} moved elsewhere)")

        // Thinning out may fail (the network went away); the backup is safe, the next run thins out again.
        var trashed = 0
        try {
            for (item in DriveRetention.plan(contents, device, stem, zipSum.sha256, clock.instant())) {
                api.trash(token, item.id)
                trashed++
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Log.i(Tag, "thinning out stopped after $trashed files: ${e.message}") // the upload itself succeeded
        }
        if (trashed > 0) Log.i(Tag, "$trashed old files moved to Drive's trash")
        return DriveUploadResult.Done(stem, uploaded, trashed, renewed)
    }

    /**
     * The backup folder: the one I connected, or, if it is gone from Drive (deleted, or in the trash), another one
     * the app made with the same name, or a new one. The app then tells me ([AppSettings.setDriveFolderRenewed]).
     */
    private suspend fun folder(token: String, account: DriveAccount): Pair<String, Boolean> {
        val current = api.item(token, account.folderId)
        if (current != null && !current.trashed && current.mimeType == DriveApi.FolderType) return account.folderId to false
        val id = api.findFolder(token, config.folderName) ?: api.createFolder(token, config.folderName)
        settings.setDriveAccount(account.copy(folderId = id))
        settings.setDriveFolderRenewed(clock.instant())
        return id to true
    }

    /**
     * Uploads [file] and checks that what Drive holds now is exactly it; a file that arrived different is removed
     * again. If Drive's answer has no checksum yet, Drive is asked once more; still none, the file stays (no record
     * names it yet, so it doesn't count) and the upload is tried again later.
     */
    private suspend fun send(token: String, file: File, name: String, parent: String, type: String, kind: String, device: DriveDevice, sum: FileSums) {
        val properties = mapOf(DriveBackupLayout.KindKey to kind, DriveBackupLayout.DeviceKey to device.id)
        var item = api.upload(token, file, name, parent, type, properties)
        Log.i(Tag, "sent $name (${sum.size} bytes)")
        if (!item.hasChecksum) item = api.item(token, item.id) ?: throw DriveException(404, "notFound", "$name is gone from Drive just after its upload")
        if (!item.hasChecksum) throw DriveException(503, "noChecksum", "Drive reported no checksum of $name yet")
        if (!item.matches(sum.size, sum.sha256, sum.md5)) {
            try {
                api.trash(token, item.id)
            } catch (e: IOException) {
                // It has no record pointing at it, so it never counts; a later run removes it.
            }
            throw DriveException(200, "checksum", "$name arrived in Drive with other checksums than the file on the phone")
        }
    }
}

/** The log tag of uploads to Drive: steps, file names and sizes; never a token or an account. */
const val DriveLogTag = "RememberDrive"

private const val Tag = DriveLogTag

/** A file's size, SHA-256 and MD5, read in one pass. */
internal data class FileSums(val size: Long, val sha256: String, val md5: String)

internal fun sums(file: File): FileSums {
    val sha256 = MessageDigest.getInstance("SHA-256")
    val md5 = MessageDigest.getInstance("MD5")
    var size = 0L
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            size += read
            sha256.update(buffer, 0, read)
            md5.update(buffer, 0, read)
        }
    }
    return FileSums(size, sha256.digest().hex(), md5.digest().hex())
}

private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
