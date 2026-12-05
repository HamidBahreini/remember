package io.github.hamidbahreini.remember.data.db

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** Whether the database may be opened. */
sealed interface DatabaseStartup {
    data object Ready : DatabaseStartup

    /** An app update needs to change the database, but the safety copy of the old one could not be made. */
    data class SafetyCopyFailed(val neededBytes: Long, val freeBytes: Long, val detail: String) : DatabaseStartup

    /** A restore from a backup waits to be put in place, and that failed. It is tried again at the next start. */
    data class RestoreFailed(val detail: String) : DatabaseStartup
}

/**
 * The one door to the database file. Nothing opens the database before [prepare] says [DatabaseStartup.Ready].
 *
 * The app's first screen calls [prepare] in the background and shows a clear message if it fails
 * (`DatabaseProblemScreen`), instead of crashing or migrating without a safety copy.
 */
@Singleton
class DatabaseGate @Inject constructor(
    @ApplicationContext private val context: Context,
    private val clock: Clock,
) {
    private var ready = false

    /**
     * Puts a waiting restore in place ([PendingRestore]) and makes the safety copy if an upgrade needs one.
     * Does file work, so call it off the main thread.
     */
    @Synchronized
    fun prepare(databaseName: String = RememberDatabase.FileName, codeVersion: Int = RememberDatabase.Version): DatabaseStartup {
        if (ready) return DatabaseStartup.Ready
        // A restore staged before the last start is put in place first: the database is not open yet.
        try {
            PendingRestore.applyIfReady(context, databaseName)
        } catch (e: IOException) {
            return DatabaseStartup.RestoreFailed(e.message.orEmpty())
        }
        return try {
            PreMigrationBackup.copyIfUpgradeNeeded(context, databaseName, codeVersion, clock.instant())
            ready = true
            DatabaseStartup.Ready
        } catch (e: SafetyCopyFailedException) {
            DatabaseStartup.SafetyCopyFailed(e.neededBytes, e.freeBytes, detail = (e.cause ?: e).message.orEmpty())
        }
    }

    /** For the code that opens the database: fails rather than open it without the safety copy. */
    fun requireReady() {
        val state = prepare()
        check(state is DatabaseStartup.Ready) { "The database must not be opened: $state" }
    }
}
