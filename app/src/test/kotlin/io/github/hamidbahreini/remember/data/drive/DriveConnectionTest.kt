package io.github.hamidbahreini.remember.data.drive

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.data.TestClock
import io.github.hamidbahreini.remember.data.TestNow
import io.github.hamidbahreini.remember.settings.DriveProblem
import io.github.hamidbahreini.remember.settings.DriveProblemKind
import io.github.hamidbahreini.remember.settings.DriveAccount
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Connecting and disconnecting Google Drive (SPEC §9.1), with Google's side played by a fake and a local server. */
@RunWith(RobolectricTestRunner::class)
class DriveConnectionTest {
    private val context = RuntimeEnvironment.getApplication()
    private val server = MockWebServer()
    private val authorizer = FakeAuthorizer()
    private val settings = AppSettings(PreferenceDataStoreFactory.create { File(context.cacheDir, "drive-${System.nanoTime()}.preferences_pb") })
    private lateinit var drive: DriveConnection

    private val consent = PendingIntent.getActivity(context, 0, Intent(), PendingIntent.FLAG_IMMUTABLE)
    private val email = "learner@example.com"
    private val uploads = FakeUploadSchedule()

    private fun connection(api: DriveApi) = DriveConnection(
        settings, authorizer, api, DriveConfig("Remember Test backups"), AppIdentityReader(context), uploads, automatic(), TestClock,
    )

    /** Daily backups that are never made in these tests: only their list is asked. */
    private fun automatic() = io.github.hamidbahreini.remember.data.backup.AutomaticBackups(
        io.github.hamidbahreini.remember.data.db.DatabaseGate(context, TestClock), { error("no backup is written here") }, { error("no restore here") },
        io.github.hamidbahreini.remember.data.backup.BackupFolders(context), settings, {}, TestClock,
    )

    @Before
    fun start() {
        server.start()
        drive = connection(DriveApi(OkHttpClient(), server.url("/")))
    }

    @After
    fun stop() = server.close()

    private fun answer(code: Int, body: String) = server.enqueue(MockResponse.Builder().code(code).body(body).build())

    private fun answerAccount() = answer(200, """{"user":{"emailAddress":"$email","displayName":"A Learner"}}""")

    @Test
    fun `connecting asks Google, then keeps the account and makes the folder`() = runBlocking {
        authorizer.next = DriveAuthorization.NeedsConsent(consent)
        assertEquals(DriveConnectStep.AskGoogle(consent), drive.connect())
        assertEquals(listOf<String?>(null), authorizer.asked) // no account given: Google lets me choose
        assertEquals(DriveState.NotConnected, drive.state.first())

        authorizer.next = DriveAuthorization.Granted("token-1")
        answerAccount()
        answer(200, """{"files":[]}""")
        answer(200, """{"id":"folder-1"}""")
        assertEquals(DriveConnectStep.Connected(email, madeFolder = true), drive.finishConnect(Activity.RESULT_OK, Intent()))

        assertEquals(DriveAccount(email, "folder-1"), settings.driveAccount.first())
        assertEquals(DriveState.Connected(email, "Remember Test backups"), drive.state.first())
        assertEquals(3, server.requestCount)
        server.takeRequest()
        server.takeRequest()
        assertTrue(server.takeRequest().body!!.utf8().contains("Remember Test backups"))
    }

    @Test
    fun `a folder the app made before is used again`() = runBlocking {
        authorizer.next = DriveAuthorization.Granted("token-1")
        answerAccount()
        answer(200, """{"files":[{"id":"made-last-year"}]}""")
        assertEquals(DriveConnectStep.Connected(email, madeFolder = false), drive.connect())
        assertEquals("made-last-year", settings.driveAccount.first()?.folderId)
        assertEquals(2, server.requestCount) // nothing new was made
    }

    @Test
    fun `closing Google's screen leaves Drive not connected, without a word to Drive`() = runBlocking {
        authorizer.next = DriveAuthorization.Cancelled
        assertEquals(DriveConnectStep.Cancelled, drive.finishConnect(Activity.RESULT_CANCELED, null))
        assertNull(settings.driveAccount.first())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a copy of the app Google doesn't know says what to register`() = runBlocking {
        authorizer.next = DriveAuthorization.NotSetUp("10: DEVELOPER_ERROR")
        val step = drive.connect() as DriveConnectStep.NotSetUp
        assertEquals(context.packageName, step.app.packageName)
        assertEquals("10: DEVELOPER_ERROR", step.detail)
        assertNull(settings.driveAccount.first())
    }

    @Test
    fun `the Drive API turned off in Google Cloud counts as not set up`() = runBlocking {
        authorizer.next = DriveAuthorization.Granted("token-1")
        answer(403, """{"error":{"code":403,"message":"Google Drive API has not been used in project 1 before or it is disabled.","errors":[{"reason":"accessNotConfigured"}]}}""")
        assertTrue(drive.connect() is DriveConnectStep.NotSetUp)
        assertNull(settings.driveAccount.first())
    }

    @Test
    fun `no network after Google's yes, so nothing is kept`() = runBlocking {
        authorizer.next = DriveAuthorization.Granted("token-1")
        val url = server.url("/")
        server.close()
        val offline = connection(DriveApi(OkHttpClient(), url))
        assertEquals(DriveConnectStep.Offline, offline.connect())
        assertNull(settings.driveAccount.first())
    }

    @Test
    fun `a token Drive refuses is forgotten, so the next try gets a new one`() = runBlocking {
        authorizer.next = DriveAuthorization.Granted("stale")
        answer(401, """{"error":{"code":401,"message":"Request had invalid authentication credentials.","errors":[{"reason":"authError"}]}}""")
        assertTrue(drive.connect() is DriveConnectStep.Failed)
        assertEquals(listOf("stale"), authorizer.cleared)
        assertNull(settings.driveAccount.first())
    }

    @Test
    fun `disconnecting forgets the account and asks Google to take back the access`() = runBlocking {
        settings.setDriveAccount(DriveAccount(email, "folder-1"))
        assertTrue(drive.disconnect())
        assertEquals(listOf(email), authorizer.revoked)
        assertNull(settings.driveAccount.first())
        assertEquals(DriveState.NotConnected, drive.state.first())
    }

    @Test
    fun `disconnecting while Google can't be told still disconnects the app`() = runBlocking {
        settings.setDriveAccount(DriveAccount(email, "folder-1"))
        authorizer.revokeWorks = false
        assertFalse(drive.disconnect())
        assertNull(settings.driveAccount.first())
    }

    @Test
    fun `connecting starts the first upload and counts from now`() = runBlocking {
        authorizer.next = DriveAuthorization.Granted("token-1")
        answerAccount()
        answer(200, """{"files":[{"id":"folder-1"}]}""")
        settings.setDriveProblem(DriveProblem(DriveProblemKind.Reconnect, TestNow))
        assertEquals(DriveConnectStep.Connected(email), drive.connect())
        assertEquals(listOf(true), uploads.requested) // at once, replacing any job left from before
        val status = settings.driveStatus.first()
        assertEquals(TestNow, status.connectedAt)
        assertNull(status.problem) // connecting again ends "Reconnect"
    }

    @Test
    fun `reconnecting asks Google for the same account`() = runBlocking {
        settings.setDriveAccount(DriveAccount(email, "folder-1"))
        authorizer.next = DriveAuthorization.NeedsConsent(consent)
        assertEquals(DriveConnectStep.AskGoogle(consent), drive.reconnect())
        assertEquals(listOf<String?>(email), authorizer.asked)
    }

    @Test
    fun `back up now and disconnecting steer the upload`() = runBlocking {
        drive.uploadNow()
        drive.afterDailyBackup()
        assertEquals(emptyList<Boolean>(), uploads.requested) // not connected: nothing to upload to

        settings.setDriveAccount(DriveAccount(email, "folder-1"))
        drive.uploadNow()
        drive.afterDailyBackup()
        assertEquals(listOf(true, false), uploads.requested)

        drive.disconnect()
        assertEquals(1, uploads.cancelled)
    }

    @Test
    fun `at start, an upload only if the newest daily backup is not in Drive yet`() = runBlocking<Unit> {
        val daily = io.github.hamidbahreini.remember.data.backup.BackupFolders(context).daily.apply { deleteRecursively(); mkdirs() }
        val madeAt = TestNow.minusSeconds(3_600)
        File(daily, "remember-daily-old.zip").apply { writeText("not read") }.setLastModified(madeAt.toEpochMilli())

        drive.uploadIfBehind()
        assertEquals(emptyList<Boolean>(), uploads.requested) // not connected

        settings.setDriveAccount(DriveAccount(email, "folder-1"))
        drive.uploadIfBehind()
        assertEquals(listOf(false), uploads.requested) // never uploaded
        assertEquals(TestNow, settings.driveStatus.first().connectedAt) // connected by an older version: counts from now

        settings.setDriveUploaded(madeAt.plusSeconds(60))
        drive.uploadIfBehind()
        assertEquals(1, uploads.requested.size) // the newest is in Drive

        settings.setDriveUploaded(madeAt.minusSeconds(60))
        settings.setDriveProblem(DriveProblem(DriveProblemKind.Reconnect, TestNow))
        drive.uploadIfBehind()
        assertEquals(1, uploads.requested.size) // waits for me to reconnect

        settings.setDriveProblem(DriveProblem(DriveProblemKind.Failed, TestNow))
        drive.uploadIfBehind()
        assertEquals(listOf(false, false), uploads.requested) // a failure is tried again
        assertEquals(TestNow, settings.driveStatus.first().connectedAt)
        daily.deleteRecursively()
    }

    @Test
    fun `the connection belongs to this phone - never in a backup, kept by a restore`() = runBlocking {
        settings.setDriveAccount(DriveAccount(email, "folder-1"))
        val values = settings.backupValues()
        assertFalse(values.toString(), values.keys.any { it.startsWith("drive_") })
        assertFalse(values.toString(), values.values.any { it.toString().contains(email) })
        settings.restoreValues(mapOf("drive_account" to "someone@example.com", "drive_folder_id" to "x"))
        assertEquals(DriveAccount(email, "folder-1"), settings.driveAccount.first())
    }

    @Test
    fun `the SHA-1 is written the way Google Cloud shows it`() {
        assertEquals("A9:99:3E:36:47:06:81:6A:BA:3E:25:71:78:50:C2:6C:9C:D0:D8:9D", AppIdentityReader.sha1("abc".toByteArray()))
    }
}
