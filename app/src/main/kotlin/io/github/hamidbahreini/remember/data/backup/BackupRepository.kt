package io.github.hamidbahreini.remember.data.backup

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.hamidbahreini.remember.data.db.PreMigrationBackup
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.media.MediaFiles
import io.github.hamidbahreini.remember.settings.AppSettings
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A backup the app keeps in its own storage: a safety backup made before a restore. */
data class SavedBackup(val file: File, val madeAt: Instant, val bytes: Long, val counts: BackupCounts?)

/** There is not enough free space for a restore: it needs [neededBytes], [freeBytes] are free. */
class NotEnoughSpaceException(val neededBytes: Long, val freeBytes: Long) : IOException("A restore needs $neededBytes bytes, $freeBytes are free")

/**
 * Backup and restore for the screen (SPEC §9): "Back up now" to a file I choose, checking a file before a restore,
 * the safety backups the app keeps, and the restore itself.
 */
@Singleton
class BackupRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val writer: BackupWriter,
    private val folders: BackupFolders,
    private val finisher: RestoreFinisher,
    private val media: MediaFiles,
    private val settings: AppSettings,
    private val automatic: AutomaticBackups,
    private val clock: Clock,
) {
    val lastBackupAt: Flow<Instant?> = settings.lastBackupAt

    /** The name the file picker suggests for a new backup. */
    fun suggestedName(): String = BackupFormat.fileName(clock.instant())

    /**
     * Writes a backup to [uri], a file I chose with the system file picker. The backup is made and checked in the app
     * first, then copied there, and the copy is read back: only a file that arrived whole counts as saved.
     */
    suspend fun backUpTo(uri: Uri): BackupManifest = withContext(Dispatchers.IO) {
        folders.work.mkdirs()
        val local = File(folders.work, "new-backup-${System.nanoTime()}.zip")
        try {
            val manifest = writer.write(local)
            val resolver = context.contentResolver
            openForWriting(uri).use { output -> local.inputStream().use { it.copyTo(output) } }
            val saved = try {
                resolver.openInputStream(uri)?.use { it.sha256() }
            } catch (e: IOException) {
                null
            }
            if (saved != local.sha256()) throw BackupFailedException("The saved file is not the same as the backup")
            settings.setLastBackupAt(clock.instant())
            manifest
        } finally {
            local.delete()
        }
    }

    /** Some providers can't truncate ("wt"); a file the picker just created is empty anyway. */
    private fun openForWriting(uri: Uri): OutputStream {
        val resolver = context.contentResolver
        return try {
            resolver.openOutputStream(uri, "wt")
        } catch (e: FileNotFoundException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        } ?: resolver.openOutputStream(uri, "w") ?: throw BackupFailedException("Can't write to the chosen place")
    }

    /** Copies the file at [uri] into the app and checks it. The copy stays for the restore until [letGo]. */
    suspend fun check(uri: Uri): BackupCheck = withContext(Dispatchers.IO) {
        folders.picked.deleteRecursively()
        folders.picked.mkdirs()
        val copy = File(folders.picked, "chosen.zip")
        val copied = try {
            context.contentResolver.openInputStream(uri)?.use { input -> copy.outputStream().use { input.copyTo(it) } } != null
        } catch (e: IOException) {
            false
        } catch (e: SecurityException) {
            false
        }
        if (!copied) {
            letGo()
            BackupCheck.Invalid(BackupProblem.Unreadable)
        } else {
            BackupVerifier.check(copy, File(folders.work, "check-${System.nanoTime()}")).also { if (it is BackupCheck.Invalid) letGo() }
        }
    }

    /** Checks a backup the app keeps itself (a safety backup or a daily one, whose media are in the store). */
    suspend fun check(saved: SavedBackup): BackupCheck = withContext(Dispatchers.IO) {
        BackupVerifier.check(saved.file, File(folders.work, "check-${System.nanoTime()}"), automatic.store)
    }

    /** Forgets a chosen file, or a backup brought from Drive, that is not going to be restored. */
    fun letGo() {
        folders.picked.deleteRecursively()
        folders.fromDrive.deleteRecursively()
    }

    /** What the app holds now. */
    suspend fun currentCounts(): BackupCounts = withContext(Dispatchers.IO) { finisher.currentCounts() }

    /** The safety backups the app keeps, newest first. */
    suspend fun safetyBackups(): List<SavedBackup> = withContext(Dispatchers.IO) {
        folders.safety.listFiles { file -> file.isFile && file.name.endsWith(".zip") }.orEmpty()
            .map { SavedBackup(it, madeAt(it), it.length(), manifestOf(it)?.counts) }
            .sortedByDescending { it.madeAt }
    }

    /**
     * Gets a checked backup ready to replace everything in the app: first a safety backup of my current data, then
     * the backup is unpacked. It is put in place when the app starts again; the caller restarts it. [store] holds the
     * pictures and recordings a backup keeps apart: the app's own store, unless the backup brought its own (from Drive).
     *
     * @return the safety backup
     */
    suspend fun stageRestore(backup: BackupCheck.Valid, store: BackupMediaStore? = null): File = withContext(Dispatchers.IO) {
        // Not while a daily backup is written: it may thin out the backup being restored, or the media it needs.
        automatic.lock.withLock { stageRestoreLocked(backup, store ?: automatic.store) }
    }

    private suspend fun stageRestoreLocked(backup: BackupCheck.Valid, store: BackupMediaStore): File {
        val needed = backup.manifest.files.sumOf { it.size } + backup.manifest.separateMedia.sumOf { it.size } + currentBytes() + SpareBytes
        val free = PreMigrationBackup.freeBytes(context)
        if (free < needed) throw NotEnoughSpaceException(needed, free)

        folders.safety.mkdirs()
        val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC).format(clock.instant())
        val safety = File(folders.safety, "remember-before-restore-$stamp.zip")
        writer.write(safety)
        RestoreStager.stage(backup, folders.filesDir, store)
        // Only now, so the backup being restored (it may be an old safety backup) is never removed before it is unpacked.
        folders.safety.listFiles { file -> file.isFile && file.name.endsWith(".zip") }.orEmpty()
            .sortedByDescending { it.name }
            .drop(BackupFolders.SafetyBackupsKept)
            .forEach { it.delete() }
        if (backup.file.parentFile in setOf<File?>(folders.picked, folders.fromDrive)) letGo()
        return safety
    }

    /** The size of my data now: the database files and the media folder. */
    private fun currentBytes(): Long {
        val databaseFile = context.getDatabasePath(RememberDatabase.FileName)
        val databaseBytes = listOf("", "-wal", "-shm").sumOf { File(databaseFile.path + it).length() }
        return databaseBytes + (media.directory.listFiles()?.sumOf { it.length() } ?: 0L)
    }

    private fun madeAt(file: File): Instant = manifestOf(file)?.let { runCatching { it.created }.getOrNull() } ?: Instant.ofEpochMilli(file.lastModified())

    private fun manifestOf(file: File): BackupManifest? = BackupFormat.manifestOf(file)

    private fun java.io.InputStream.sha256(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
        return digest.digest().toHex()
    }

    companion object {
        /** Room to spare on top of what a restore writes. */
        private const val SpareBytes = 20L * 1024 * 1024
    }
}
