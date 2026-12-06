package io.github.hamidbahreini.remember.data.backup

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.hamidbahreini.remember.data.drive.DriveConnection
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The daily job (SPEC §9): Android runs it about once a day, also when the app is not open. It asks
 * [AutomaticBackups] for a backup, which makes one unless the last is recent.
 */
class DailyBackupWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun automaticBackups(): AutomaticBackups

        fun driveConnection(): DriveConnection
    }

    override suspend fun doWork(): Result {
        val dependencies = EntryPointAccessors.fromApplication(applicationContext, Dependencies::class.java)
        return when (dependencies.automaticBackups().runIfDue()) {
            // Tried again a little later, twice; then the next day. The screens show the failure meanwhile.
            is DailyBackupResult.Failed -> if (runAttemptCount < MaxRetries) Result.retry() else Result.success()
            // A new backup goes to Drive too, when it is connected (SPEC §9.1).
            is DailyBackupResult.Made -> Result.success().also { dependencies.driveConnection().afterDailyBackup() }
            else -> Result.success()
        }
    }

    private companion object {
        const val MaxRetries = 2
    }
}

/** The daily job with WorkManager: once a day, while the phone has enough free storage. */
@Singleton
class WorkManagerBackupSchedule @Inject constructor(@ApplicationContext private val context: Context) : BackupSchedule {
    override fun apply(enabled: Boolean) {
        val workManager = WorkManager.getInstance(context)
        if (!enabled) {
            workManager.cancelUniqueWork(WorkName)
            return
        }
        val request = PeriodicWorkRequestBuilder<DailyBackupWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiresStorageNotLow(true).build())
            .build()
        // UPDATE keeps the job's place in time; a changed request (a later app version) replaces the old one.
        workManager.enqueueUniquePeriodicWork(WorkName, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    companion object {
        const val WorkName = "daily-backup"
    }
}
