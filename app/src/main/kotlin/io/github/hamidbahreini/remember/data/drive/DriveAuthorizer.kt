package io.github.hamidbahreini.remember.data.drive

import android.accounts.Account
import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationClient
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine

/** What Google answered when the app asked for access to Drive. */
sealed interface DriveAuthorization {
    /** Access granted: a short-lived token for the Drive API. It is never stored or logged. */
    data class Granted(val token: String) : DriveAuthorization

    /** Google has to ask me first (which account, and whether I allow it): the app shows [consent]. */
    data class NeedsConsent(val consent: PendingIntent) : DriveAuthorization

    /** I closed Google's screen without allowing it. */
    data object Cancelled : DriveAuthorization

    /** Google doesn't know this app: no Android client for its package name and signing key (README). */
    data class NotSetUp(val detail: String) : DriveAuthorization

    /** Google couldn't be reached. */
    data object Offline : DriveAuthorization

    data class Failed(val detail: String) : DriveAuthorization
}

/**
 * Access to my Google Drive with the `drive.file` scope (SPEC §9.1): the app sees only the files it created.
 * Google Play services keeps the grant and the tokens; the app stores neither.
 */
interface DriveAuthorizer {
    /** Asks for access as [account] (an email address), or as the account I choose when it is null. */
    suspend fun authorize(account: String?): DriveAuthorization

    /** Google's answer after its own screen ([DriveAuthorization.NeedsConsent]) closed with [resultCode] and [data]. */
    fun fromConsent(resultCode: Int, data: Intent?): DriveAuthorization

    /** Takes back the access [account] gave the app. False if Google couldn't be told (for example offline). */
    suspend fun revoke(account: String): Boolean

    /** Forgets a token that Drive refused, so the next [authorize] gets a fresh one. */
    suspend fun clearToken(token: String)

    companion object {
        const val DriveFileScope = "https://www.googleapis.com/auth/drive.file"
    }
}

@Singleton
class PlayServicesDriveAuthorizer @Inject constructor(@ApplicationContext private val context: Context) : DriveAuthorizer {
    private val client: AuthorizationClient by lazy { Identity.getAuthorizationClient(context) }
    private val scopes = listOf(Scope(DriveAuthorizer.DriveFileScope))

    override suspend fun authorize(account: String?): DriveAuthorization = answer {
        val request = AuthorizationRequest.Builder().setRequestedScopes(scopes).apply {
            if (account != null) {
                setAccount(Account(account, GoogleAccountType))
            } else {
                setPrompt(AuthorizationRequest.Prompt.SELECT_ACCOUNT) // "Connect" always lets me choose the account
            }
        }.build()
        result(client.authorize(request).await())
    }

    override fun fromConsent(resultCode: Int, data: Intent?): DriveAuthorization {
        if (data == null) return if (resultCode == Activity.RESULT_CANCELED) DriveAuthorization.Cancelled else DriveAuthorization.Failed("no answer ($resultCode)")
        return try {
            result(client.getAuthorizationResultFromIntent(data))
        } catch (e: ApiException) {
            failure(e)
        }
    }

    override suspend fun revoke(account: String): Boolean = try {
        client.revokeAccess(RevokeAccessRequest.builder().setAccount(Account(account, GoogleAccountType)).setScopes(scopes).build()).await()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    override suspend fun clearToken(token: String) {
        try {
            client.clearToken(ClearTokenRequest.builder().setToken(token).build()).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Nothing to do: the next authorize() asks Google again anyway.
        }
    }

    private fun result(result: AuthorizationResult): DriveAuthorization {
        val consent = result.pendingIntent
        val token = result.accessToken
        val granted = result.grantedScopes.orEmpty()
        return when {
            result.hasResolution() && consent != null -> DriveAuthorization.NeedsConsent(consent)
            granted.isNotEmpty() && DriveAuthorizer.DriveFileScope !in granted -> DriveAuthorization.Cancelled // Drive itself was not allowed
            token.isNullOrEmpty() -> DriveAuthorization.Failed("no token")
            else -> DriveAuthorization.Granted(token)
        }
    }

    private suspend fun answer(block: suspend () -> DriveAuthorization): DriveAuthorization = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException) {
        failure(e)
    } catch (e: Exception) {
        DriveAuthorization.Failed(e.javaClass.simpleName + ": " + e.message.orEmpty())
    }

    private fun failure(e: ApiException): DriveAuthorization = when {
        e.statusCode == CommonStatusCodes.CANCELED -> DriveAuthorization.Cancelled
        e.statusCode == CommonStatusCodes.NETWORK_ERROR -> DriveAuthorization.Offline
        isNotSetUp(e.statusCode, e.status.statusMessage) -> DriveAuthorization.NotSetUp(statusText(e))
        else -> DriveAuthorization.Failed(statusText(e))
    }

    /** "10: DEVELOPER_ERROR" and Google's message, for the small print of an error. */
    private fun statusText(e: ApiException) =
        "${e.statusCode}: ${CommonStatusCodes.getStatusCodeString(e.statusCode)}" + (e.status.statusMessage?.let { " ($it)" } ?: "")

    internal companion object {
        const val GoogleAccountType = "com.google"

        /**
         * Whether Google refused because it doesn't know this app (no Android client for its package name and
         * signing key). Seen on a phone (2026-12-05, play-services-auth 22.0.0): status 8 (INTERNAL_ERROR) with
         * "[status=UNREGISTERED_ON_API_CONSOLE]" in the message, at once, before any screen. DEVELOPER_ERROR (10) is
         * what Google's sign-in has used for the same mistake.
         */
        fun isNotSetUp(statusCode: Int, message: String?): Boolean =
            statusCode == CommonStatusCodes.DEVELOPER_ERROR || message.orEmpty().contains("UNREGISTERED_ON_API_CONSOLE")
    }
}

/** Waits for a Play services task without blocking a thread. */
internal suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { continuation.resume(it) }
    addOnFailureListener { continuation.resumeWithException(it) }
    addOnCanceledListener { continuation.cancel() }
}
