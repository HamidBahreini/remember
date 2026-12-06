package io.github.hamidbahreini.remember.data.drive

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.hamidbahreini.remember.settings.DriveProblemKind
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Where the upload to Drive stands in WorkManager. */
enum class DriveUploadWork {
    None,

    /** Not tried yet: waiting for the network it may use, or for Android to start it. */
    Waiting,

    /** Tried and cut off (no network, Drive busy): waiting for its next try. */
    Retrying,
    Running,
}

/** Starts uploads to Drive in the background (WorkManager in the app; a fake in tests). */
interface DriveUploadSchedule {
    /**
     * Asks for an upload of the newest daily backup. [now]: I asked, or the conditions changed (connected again, the
     * connection): a waiting upload is replaced, so it starts as soon as the network allows. Otherwise an upload
     * that is waiting or running already is enough.
     */
    suspend fun request(now: Boolean)

    fun cancel()

    val work: Flow<DriveUploadWork>
}

/**
 * The upload in the background (SPEC §9.1): WorkManager starts it when the phone has internet (Wi-Fi or mobile data,
 * but not mobile data while roaming), also when the app is closed. A network that goes away during an upload
 * stops it; it starts again later and finishes what is missing.
 */
class DriveUploadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun driveUploader(): DriveUploader
    }

    override suspend fun doWork(): Result {
        val uploader = EntryPointAccessors.fromApplication(applicationContext, Dependencies::class.java).driveUploader()
        val result = uploader.upload()
        Log.i(DriveLogTag, "try ${runAttemptCount + 1}: $result")
        return when (result) {
            is DriveUploadResult.Done, DriveUploadResult.NotConnected, DriveUploadResult.NothingToUpload -> Result.success()
            // No network or Drive busy: again later, quietly, as often as needed.
            is DriveUploadResult.TryLater -> Result.retry()
            // Connect again, free space, set up: nothing to retry until I act; the next daily backup tries again.
            is DriveUploadResult.Problem ->
                if (result.problem.kind == DriveProblemKind.Failed && runAttemptCount < FailedRetries) Result.retry() else Result.success()
        }
    }

    private companion object {
        const val FailedRetries = 3
    }
}

@Singleton
class WorkManagerDriveUploadSchedule @Inject constructor(@ApplicationContext private val context: Context) : DriveUploadSchedule {
    private val workManager get() = WorkManager.getInstance(context)

    override suspend fun request(now: Boolean) {
        // Any internet connection, Wi-Fi or mobile data (backups are small), except mobile data while roaming
        // abroad: a network that is not roaming (Wi-Fi abroad is fine).
        val request = OneTimeWorkRequestBuilder<DriveUploadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.NOT_ROAMING).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BackoffMinutes, TimeUnit.MINUTES)
            .build()
        workManager.enqueueUniqueWork(WorkName, if (now) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, request)
    }

    override fun cancel() {
        workManager.cancelUniqueWork(WorkName)
    }

    override val work: Flow<DriveUploadWork> = workManager.getWorkInfosForUniqueWorkFlow(WorkName).map { infos ->
        when {
            infos.any { it.state == WorkInfo.State.RUNNING } -> DriveUploadWork.Running
            infos.any { (it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED) && it.runAttemptCount > 0 } -> DriveUploadWork.Retrying
            infos.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED } -> DriveUploadWork.Waiting
            else -> DriveUploadWork.None
        }
    }.distinctUntilChanged()

    companion object {
        const val WorkName = "drive-upload"
        const val BackoffMinutes = 15L
    }
}

/** The network the phone has now, as far as uploads care. */
data class NetworkNow(val connected: Boolean, val roaming: Boolean = false)

/** Follows the phone's network, so the backup screen can say what the upload waits for. */
@Singleton
class NetworkWatch @Inject constructor(@ApplicationContext private val context: Context) {
    val now: Flow<NetworkNow> = callbackFlow {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        fun current(): NetworkNow {
            val capabilities = manager.activeNetwork?.let(manager::getNetworkCapabilities)
            return NetworkNow(
                connected = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
                roaming = capabilities?.let(::isRoaming) == true,
            )
        }
        // The default network's callback: a new default network comes with its capabilities, a lost one with onLost.
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) {
                trySend(NetworkNow(connected = false))
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                trySend(
                    NetworkNow(
                        connected = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
                        roaming = isRoaming(capabilities),
                    ),
                )
            }
        }
        trySend(current())
        manager.registerDefaultNetworkCallback(callback)
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }.conflate().distinctUntilChanged()
}

/** A roaming network (mobile data abroad), which the upload job doesn't use ([NetworkType.NOT_ROAMING]). */
private fun isRoaming(capabilities: NetworkCapabilities): Boolean = !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)
