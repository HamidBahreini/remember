package io.github.hamidbahreini.remember.data.backup

import io.github.hamidbahreini.remember.data.db.DatabaseGate
import io.github.hamidbahreini.remember.data.db.DatabaseStartup
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.settings.AutomaticBackupFailure
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What a run of the daily backup did. */
sealed interface DailyBackupResult {
    data class Made(val file: File, val manifest: BackupManifest) : DailyBackupResult

    /** The last one is less than [AutomaticBackups.MinimumGap] old. */
    data object NotDue : DailyBackupResult

    /** Automatic backups are turned off. */
    data object Off : DailyBackupResult

    data class Failed(val detail: String) : DailyBackupResult
}

/** Turns the daily job on or off (WorkManager in the app; nothing in tests). */
fun interface BackupSchedule {
    fun apply(enabled: Boolean)
}

/**
 * The daily backups in the app's own storage (SPEC §9): once a day, also when the app is not open, a backup of the
 * database and the settings, its pictures and recordings kept once each in [store]. 7 daily, 4 weekly and 6 monthly
 * backups are kept ([BackupRetention]); the store keeps only what they need.
 *
 * Writing a daily backup and restoring one never run at the same time ([lock]), so a backup being restored is never
 * thinned out under it.
 */
@Singleton
class AutomaticBackups @Inject constructor(
    private val gate: DatabaseGate,
    // Lazy: they open the database, which only the gate may allow.
    private val writer: dagger.Lazy<BackupWriter>,
    private val finisher: dagger.Lazy<RestoreFinisher>,
    private val folders: BackupFolders,
    private val settings: AppSettings,
    private val schedule: BackupSchedule,
    private val clock: Clock,
) {
    val store = BackupMediaStore(folders.dailyMedia)

    /** Held while a daily backup is written and thinned, and while a restore is prepared. */
    val lock = Mutex()

    val enabled: Flow<Boolean> = settings.automaticBackups

    val failure: Flow<AutomaticBackupFailure?> = settings.automaticBackupFailure

    private val runs = MutableStateFlow(0)

    /** Counts the runs of [backUpNow] in this process, so a screen that lists the backups knows to read them again. */
    val updates: StateFlow<Int> = runs.asStateFlow()

    suspend fun setEnabled(on: Boolean) {
        settings.setAutomaticBackups(on)
        schedule.apply(on)
    }

    /** At every start of the app: the daily job is there if the setting says so (it may have come with a restore). */
    suspend fun ensureScheduled() {
        schedule.apply(settings.automaticBackups.first())
    }

    /** The daily job: a backup, unless they are off or the last one is less than [MinimumGap] old. */
    suspend fun runIfDue(): DailyBackupResult {
        if (!settings.automaticBackups.first()) return DailyBackupResult.Off
        val now = clock.instant()
        val newest = list().firstOrNull()?.madeAt
        if (newest != null && !newest.isAfter(now) && Duration.between(newest, now) < MinimumGap) return DailyBackupResult.NotDue
        return backUpNow()
    }

    /** Makes a daily backup now, then thins out the old ones. A failure is remembered for the screens. */
    suspend fun backUpNow(): DailyBackupResult = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                val startup = gate.prepare()
                if (startup != DatabaseStartup.Ready) throw IOException("The database can't be opened now: $startup")
                // A restore that just arrived gets its settings back first, so the backup holds both.
                finisher.get().finishIfNeeded()
                folders.daily.mkdirs()
                folders.daily.listFiles { file -> file.name.endsWith(".partial") }?.forEach { it.delete() }
                val target = File(folders.daily, fileName(clock.instant()))
                val manifest = writer.get().write(target, store)
                thinOut()
                settings.setAutomaticBackupFailure(null)
                settings.setAutomaticBackupAt(manifest.created)
                DailyBackupResult.Made(target, manifest)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Whatever it was (a full disk, a database that can't be opened), the screens say so.
                failed(e)
            } finally {
                runs.update { it + 1 }
            }
        }
    }

    private suspend fun failed(e: Exception): DailyBackupResult.Failed {
        val detail = e.message ?: e.javaClass.simpleName
        settings.setAutomaticBackupFailure(AutomaticBackupFailure(clock.instant(), detail))
        return DailyBackupResult.Failed(detail)
    }

    /** The daily backups, newest first. */
    suspend fun list(): List<SavedBackup> = withContext(Dispatchers.IO) {
        folders.daily.listFiles { file -> file.isFile && file.name.endsWith(".zip") }.orEmpty()
            .map { file ->
                val manifest = BackupFormat.manifestOf(file)
                SavedBackup(file, manifest?.let { runCatching { it.created }.getOrNull() } ?: Instant.ofEpochMilli(file.lastModified()), file.length(), manifest?.counts)
            }
            .sortedByDescending { it.madeAt }
    }

    /** The space the daily backups take: their files and the store. */
    suspend fun bytes(): Long = withContext(Dispatchers.IO) {
        (folders.daily.listFiles()?.sumOf { it.length() } ?: 0L) + store.bytes()
    }

    /**
     * Keeps 7 daily, 4 weekly and 6 monthly backups, then removes from the store what none of them needs. If the
     * manifest of a kept backup can't be read, the store is left as it is: better a file too many than one missing.
     */
    private suspend fun thinOut() {
        val all = list()
        val kept = BackupRetention.keep(all, { it.madeAt })
        (all - kept).forEach { it.file.delete() }
        val needed = mutableSetOf<String>()
        for (backup in kept) {
            val manifest = BackupFormat.manifestOf(backup.file) ?: return
            manifest.separateMedia.mapTo(needed) { it.sha256 }
        }
        store.keepOnly(needed)
    }

    companion object {
        /** The daily job runs about once a day; a backup younger than this is enough. */
        val MinimumGap: Duration = Duration.ofHours(20)

        /** `remember-daily-YYYYMMDD-HHmmss.zip`, in the phone's time zone. */
        fun fileName(at: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
            "remember-daily-" + DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(zone).format(at) + ".zip"
    }
}
