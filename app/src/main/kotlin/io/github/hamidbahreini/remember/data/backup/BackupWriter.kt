package io.github.hamidbahreini.remember.data.backup

import io.github.hamidbahreini.remember.BuildConfig
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.media.MediaFiles
import io.github.hamidbahreini.remember.settings.SettingsBackup
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.temporal.ChronoUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A backup could not be made; nothing was written where it was going. */
class BackupFailedException(message: String, val problem: BackupProblem? = null, cause: Throwable? = null) : IOException(message, cause)

/**
 * Writes a backup file (SPEC §9; the format is [BackupFormat]).
 *
 * The database is copied with `VACUUM INTO`: one read transaction, so the copy is consistent even while the app
 * writes. The finished file is checked like a file that is about to be restored, and only then gets its name.
 */
@Singleton
class BackupWriter @Inject constructor(
    private val database: RememberDatabase,
    private val media: MediaFiles,
    private val settings: SettingsBackup,
    private val clock: Clock,
    private val folders: BackupFolders,
) {
    /** Writes a complete backup to [target] (replacing it) and returns its manifest. */
    suspend fun write(target: File): BackupManifest = withContext(Dispatchers.IO) {
        val work = File(folders.work, "backup-${System.nanoTime()}").apply { mkdirs() }
        val partial = File(target.path + ".partial")
        try {
            val snapshot = File(work, "remember.db")
            database.openHelper.writableDatabase.execSQL("VACUUM INTO ?", arrayOf<Any>(snapshot.path))
            val inspection = BackupDatabase.inspect(snapshot)
            if (inspection == null || !inspection.intact) throw BackupFailedException("The copy of the database failed SQLite's check", BackupProblem.DatabaseDamaged)
            val settingsFile = File(work, "settings.json").apply { writeBytes(settings.export()) }

            val mediaFiles = media.directory.listFiles()
                ?.filter { it.isFile && BackupFormat.isPlainFileName(it.name) && !it.name.endsWith(".tmp") }
                .orEmpty()
                .sortedBy { it.name }
            val sources = listOf(BackupFormat.SettingsPath to settingsFile, BackupFormat.DatabasePath to snapshot) +
                mediaFiles.map { BackupFormat.MediaFolder + it.name to it }
            val manifest = BackupManifest(
                createdAt = clock.instant().truncatedTo(ChronoUnit.SECONDS).toString(),
                appVersion = BuildConfig.VERSION_NAME,
                schemaVersion = inspection.version,
                counts = inspection.counts.copy(mediaFiles = mediaFiles.size),
                files = sources.map { (path, file) -> BackupFile(path, file.length(), file.sha256()) },
            )

            target.parentFile?.mkdirs()
            ZipOutputStream(partial.outputStream().buffered()).use { zip ->
                zip.putNextEntry(ZipEntry(BackupFormat.ManifestPath))
                zip.write(BackupFormat.json.encodeToString(BackupManifest.serializer(), manifest).toByteArray())
                zip.closeEntry()
                for ((path, file) in sources) {
                    zip.putNextEntry(ZipEntry(path))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }

            // A backup that can't be restored is no backup: the file is read back and checked completely.
            when (val check = BackupVerifier.check(partial, File(work, "check"))) {
                is BackupCheck.Valid -> Unit
                is BackupCheck.Invalid -> throw BackupFailedException("The new backup failed its check: ${check.problem}", check.problem)
            }
            if (target.exists() && !target.delete()) throw BackupFailedException("Could not replace $target")
            if (!partial.renameTo(target)) throw BackupFailedException("Could not name the backup $target")
            manifest
        } finally {
            partial.delete()
            work.deleteRecursively()
        }
    }
}
