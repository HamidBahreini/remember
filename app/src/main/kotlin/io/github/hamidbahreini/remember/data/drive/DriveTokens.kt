package io.github.hamidbahreini.remember.data.drive

import io.github.hamidbahreini.remember.settings.DriveAccount
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** Google wants me to connect again before the app may use my Drive. */
class DriveAccessRemoved(message: String) : IOException(message)

/** Google's tokens for the calls to Drive (uploads, restores). The app never stores a token. */
@Singleton
class DriveTokens @Inject constructor(private val authorizer: DriveAuthorizer) {
    /**
     * Runs [block] with a token for [account]; a token Drive refuses is forgotten and the block runs once more with a
     * fresh one.
     *
     * @throws DriveAccessRemoved if Google asks me to allow access again
     * @throws DriveException if Drive refuses (also a second time) or the Drive API is off
     * @throws IOException if Google or Drive can't be reached
     */
    suspend fun <T> withToken(account: DriveAccount, block: suspend (String) -> T): T {
        val first = token(account.email)
        return try {
            block(first)
        } catch (e: DriveException) {
            if (e.code != 401) throw e
            authorizer.clearToken(first)
            block(token(account.email))
        }
    }

    private suspend fun token(account: String): String = when (val answer = authorizer.authorize(account)) {
        is DriveAuthorization.Granted -> answer.token
        is DriveAuthorization.NeedsConsent, DriveAuthorization.Cancelled -> throw DriveAccessRemoved("Google asks to allow access again")
        is DriveAuthorization.NotSetUp -> throw DriveException(403, "accessNotConfigured", answer.detail)
        DriveAuthorization.Offline -> throw IOException("Google can't be reached")
        is DriveAuthorization.Failed -> throw IOException("Google Play services: ${answer.detail}")
    }
}
