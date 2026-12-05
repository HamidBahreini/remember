package io.github.hamidbahreini.remember.data.backup

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** The folders that backups and restores use, inside the app's own storage. */
@Singleton
class BackupFolders(val filesDir: File, val cacheDir: File) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(context.filesDir, context.cacheDir)

    /** Temporary files while a backup is written or checked. */
    val work = File(cacheDir, "backup")

    /** A file chosen for a restore, copied here while it is checked and until it is restored or let go. */
    val picked = File(cacheDir, "restore")

    /** The backups the app makes of my data just before a restore replaces it ("Saved before a restore"). */
    val safety = File(filesDir, "backups/safety")

    /** The daily backups (SPEC §9): database, settings and manifest; their media are in [dailyMedia]. */
    val daily = File(filesDir, "backups/daily")

    /** The pictures and recordings the daily backups need, once each, named by SHA-256 ([BackupMediaStore]). */
    val dailyMedia = File(filesDir, "backups/media")

    companion object {
        /** How many safety backups are kept; the oldest go first. */
        const val SafetyBackupsKept = 3
    }
}
