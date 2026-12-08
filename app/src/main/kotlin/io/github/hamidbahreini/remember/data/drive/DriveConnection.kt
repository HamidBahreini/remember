package io.github.hamidbahreini.remember.data.drive

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.hamidbahreini.remember.data.backup.AutomaticBackups
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.settings.DriveAccount
import io.github.hamidbahreini.remember.settings.DriveProblemKind
import io.github.hamidbahreini.remember.settings.DriveStatus
import java.io.IOException
import java.security.MessageDigest
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What differs between the apps (real, dev, UI test): the name of the backup folder in Drive; and the phone's name
 * ([deviceName], e.g. "Google Pixel 8"), written into each backup's record so a list of backups can say which phone
 * made it.
 */
data class DriveConfig(val folderName: String, val deviceName: String = "")

/** Whether my backups go to Google Drive, and where. */
sealed interface DriveState {
    data object NotConnected : DriveState

    data class Connected(val account: String, val folderName: String) : DriveState
}

/** How far "Connect Google Drive" got. */
sealed interface DriveConnectStep {
    /** Connected to [account]'s Drive; [madeFolder]: the app had to make its folder (at the top of My Drive). */
    data class Connected(val account: String, val madeFolder: Boolean = false) : DriveConnectStep

    /** Google has to ask me (account, consent): the app shows [consent], then calls [DriveConnection.finishConnect]. */
    data class AskGoogle(val consent: PendingIntent) : DriveConnectStep

    data object Cancelled : DriveConnectStep

    /** This copy of the app has no Google Cloud setup (an Android client, or the Drive API): [app] says what to register. */
    data class NotSetUp(val app: AppIdentity, val detail: String) : DriveConnectStep

    data object Offline : DriveConnectStep

    data class Failed(val detail: String) : DriveConnectStep
}

/** What an Android client in Google Cloud needs: the package name and the SHA-1 of the signing certificate. */
data class AppIdentity(val packageName: String, val sha1: String)

/**
 * The connection to my own Google Drive (SPEC §9.1). The app uses the network only from here, and only after I
 * chose "Connect" and read what the app will do in Drive. What is kept on the phone is the account's email address
 * and the folder id ([AppSettings.driveAccount]); Google Play services keeps the grant itself.
 */
@Singleton
class DriveConnection @Inject constructor(
    private val settings: AppSettings,
    private val authorizer: DriveAuthorizer,
    private val api: DriveApi,
    private val config: DriveConfig,
    private val identity: AppIdentityReader,
    private val uploads: DriveUploadSchedule,
    private val automatic: AutomaticBackups,
    private val clock: Clock,
) {
    /** The name of the backup folder in Drive. */
    val folderName: String get() = config.folderName

    val state: Flow<DriveState> = settings.driveAccount.map { account ->
        if (account == null) DriveState.NotConnected else DriveState.Connected(account.email, config.folderName)
    }

    /** How the uploads go: the last one that succeeded, problems, a new folder. */
    val status: Flow<DriveStatus> = settings.driveStatus

    /** Where the upload stands in the background. */
    val work: Flow<DriveUploadWork> = uploads.work

    /** Starts connecting: Google asks which account to use, and whether I allow the app to use Drive. */
    suspend fun connect(): DriveConnectStep = after(authorizer.authorize(account = null))

    /**
     * Connects again with the same account, after Google stopped letting the app use my Drive (access removed):
     * Google asks me to allow it again. Without an account it is a [connect].
     */
    suspend fun reconnect(): DriveConnectStep {
        val account = settings.driveAccount.first() ?: return connect()
        return after(authorizer.authorize(account = account.email))
    }

    /** Uploads the newest daily backup as soon as the network allows ("Back up to Drive now"). */
    suspend fun uploadNow() {
        if (settings.driveAccount.first() != null) uploads.request(now = true)
    }

    /** After every daily backup: its upload, unless one is waiting or running already. */
    suspend fun afterDailyBackup() {
        if (settings.driveAccount.first() != null) uploads.request(now = false)
    }

    /** At every start of the app: an upload if the newest daily backup has not reached Drive (the job may have been lost). */
    suspend fun uploadIfBehind() {
        if (settings.driveAccount.first() == null) return
        settings.ensureDriveConnectedAt(clock.instant())
        val status = settings.driveStatus.first()
        if (status.problem?.kind in WaitForMe) return
        val newest = automatic.list().firstOrNull()?.madeAt ?: return
        val uploaded = status.lastUploadAt
        if (uploaded == null || uploaded.isBefore(newest)) uploads.request(now = false)
    }

    /** I have read that the app made a new backup folder. */
    suspend fun folderNoticeRead() = settings.setDriveFolderRenewed(null)

    /** Goes on after Google's own screen closed. */
    suspend fun finishConnect(resultCode: Int, data: Intent?): DriveConnectStep = after(authorizer.fromConsent(resultCode, data))

    /**
     * Forgets the account on this phone and asks Google to take back the app's access. The backups already in Drive
     * stay there. False if Google couldn't be told; the app is disconnected anyway.
     */
    suspend fun disconnect(): Boolean {
        val account = settings.driveAccount.first() ?: return true
        uploads.cancel()
        settings.setDriveAccount(null)
        return withTimeoutOrNull(RevokeTimeout) { authorizer.revoke(account.email) } ?: false
    }

    private suspend fun after(authorization: DriveAuthorization): DriveConnectStep = when (authorization) {
        is DriveAuthorization.Granted -> try {
            connectWith(authorization.token)
        } catch (e: DriveException) {
            when {
                e.apiOff -> DriveConnectStep.NotSetUp(identity.read(), e.message.orEmpty())
                else -> {
                    if (e.code == 401) authorizer.clearToken(authorization.token) // the next try gets a new token
                    DriveConnectStep.Failed(e.message.orEmpty())
                }
            }
        } catch (e: IOException) {
            DriveConnectStep.Offline
        }
        is DriveAuthorization.NeedsConsent -> DriveConnectStep.AskGoogle(authorization.consent)
        DriveAuthorization.Cancelled -> DriveConnectStep.Cancelled
        is DriveAuthorization.NotSetUp -> DriveConnectStep.NotSetUp(identity.read(), authorization.detail)
        DriveAuthorization.Offline -> DriveConnectStep.Offline
        is DriveAuthorization.Failed -> DriveConnectStep.Failed(authorization.detail)
    }

    private suspend fun connectWith(token: String): DriveConnectStep {
        val user = api.user(token)
        // The folder the app made before, wherever I moved it in My Drive; else a new one at the top of My Drive.
        val found = api.findFolder(token, config.folderName)
        val folder = found ?: api.createFolder(token, config.folderName)
        // Another account starts afresh; the same account, connected again, keeps the time of its last upload.
        val previous = settings.driveAccount.first()
        if (previous != null && previous.email != user.emailAddress) settings.setDriveAccount(null)
        settings.setDriveAccount(DriveAccount(user.emailAddress, folder))
        settings.setDriveConnected(clock.instant())
        uploads.request(now = true)
        return DriveConnectStep.Connected(user.emailAddress, madeFolder = found == null)
    }

    private companion object {
        val RevokeTimeout = 20.seconds

        /** Problems only I can solve: no upload is started by itself until I act. */
        val WaitForMe = setOf(DriveProblemKind.Reconnect, DriveProblemKind.NotSetUp)
    }
}

/** Reads this app's package name and the SHA-1 of the certificate it is signed with. */
class AppIdentityReader @Inject constructor(@ApplicationContext private val context: Context) {
    fun read(): AppIdentity {
        val signers = try {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
                .signingInfo?.apkContentsSigners.orEmpty()
        } catch (e: PackageManager.NameNotFoundException) {
            emptyArray()
        }
        return AppIdentity(context.packageName, signers.firstOrNull()?.toByteArray()?.let(::sha1).orEmpty())
    }

    companion object {
        /** "55:A6:79:…", as Google Cloud shows it. */
        fun sha1(bytes: ByteArray): String = MessageDigest.getInstance("SHA-1").digest(bytes).joinToString(":") { "%02X".format(it) }
    }
}
