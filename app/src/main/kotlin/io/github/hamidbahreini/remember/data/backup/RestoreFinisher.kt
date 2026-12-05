package io.github.hamidbahreini.remember.data.backup

import io.github.hamidbahreini.remember.data.db.PendingRestore
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.media.MediaFiles
import io.github.hamidbahreini.remember.settings.SettingsBackup
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/**
 * What a restore brought (SPEC §9): the numbers in the backup's manifest next to the numbers the app has after the
 * restore. They must match.
 */
@Serializable
data class RestoreReport(
    /** When the restored backup was made (ISO instant). */
    val backupCreatedAt: String,
    val backupAppVersion: String,
    val expected: BackupCounts,
    val arrived: BackupCounts,
    /** The settings came back too. */
    val settingsRestored: Boolean,
) {
    val complete: Boolean get() = expected == arrived && settingsRestored
}

/**
 * Finishes a restore after [PendingRestore] has put the database and the media in place, once the database is open:
 * the settings come back, and what arrived is counted. The report stays until I close it.
 *
 * Runs before the built-in lessons are brought up to date, so the counts are those of the backup itself.
 */
@Singleton
class RestoreFinisher @Inject constructor(
    private val folders: BackupFolders,
    private val database: RememberDatabase,
    private val media: MediaFiles,
    private val settings: SettingsBackup,
) {
    private val reportFile get() = File(folders.filesDir, "restore-report.json")
    private val state = MutableStateFlow<RestoreReport?>(null)

    /** The report of the last restore, until I close it. */
    val report: StateFlow<RestoreReport?> = state.asStateFlow()

    suspend fun finishIfNeeded() = withContext(Dispatchers.IO + NonCancellable) {
        val done = File(folders.filesDir, PendingRestore.DoneFolder)
        val manifestFile = File(done, BackupFormat.ManifestPath)
        if (manifestFile.isFile) {
            val manifest = BackupFormat.json.decodeFromString(BackupManifest.serializer(), manifestFile.readText())
            val arrived = currentCounts()
            val settingsFile = File(done, BackupFormat.SettingsPath)
            val settingsRestored = settingsFile.isFile && try {
                settings.import(settingsFile.readBytes())
                true
            } catch (e: IllegalArgumentException) {
                false
            } catch (e: IOException) {
                false
            }
            val report = RestoreReport(manifest.createdAt, manifest.appVersion, manifest.counts, arrived, settingsRestored)
            reportFile.writeText(BackupFormat.json.encodeToString(RestoreReport.serializer(), report))
            done.deleteRecursively()
        }
        state.value = readReport()
    }

    /** I have read the report. */
    fun dismiss() {
        reportFile.delete()
        state.value = null
    }

    /** What the app holds now: the database's rows and the files in the media folder. */
    fun currentCounts(): BackupCounts {
        val db = database.openHelper.readableDatabase
        val counts = BackupDatabase.counts { sql -> db.query(sql).use { if (it.moveToFirst()) it.getInt(0) else 0 } }
        val files = media.directory.listFiles()?.count { it.isFile && BackupFormat.isPlainFileName(it.name) && !it.name.endsWith(".tmp") } ?: 0
        return counts.copy(mediaFiles = files)
    }

    private fun readReport(): RestoreReport? = try {
        reportFile.takeIf { it.isFile }?.let { BackupFormat.json.decodeFromString(RestoreReport.serializer(), it.readText()) }
    } catch (e: SerializationException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }
}
