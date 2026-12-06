package io.github.hamidbahreini.remember.data.drive

import android.app.PendingIntent
import android.content.Intent
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.hamidbahreini.remember.data.backup.AutomaticBackups
import io.github.hamidbahreini.remember.data.backup.BackupCheck
import io.github.hamidbahreini.remember.data.backup.BackupFolders
import io.github.hamidbahreini.remember.data.backup.BackupMediaStore
import io.github.hamidbahreini.remember.data.backup.BackupRetention
import io.github.hamidbahreini.remember.data.backup.BackupVerifier
import io.github.hamidbahreini.remember.data.backup.BackupWriter
import io.github.hamidbahreini.remember.data.backup.DailyBackupResult
import io.github.hamidbahreini.remember.data.backup.RestoreFinisher
import io.github.hamidbahreini.remember.data.backup.RestoreStager
import io.github.hamidbahreini.remember.data.db.DatabaseGate
import io.github.hamidbahreini.remember.data.db.PendingRestore
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.MediaEntity
import io.github.hamidbahreini.remember.data.entities.MediaOrigin
import io.github.hamidbahreini.remember.data.entities.ReviewLogEntity
import io.github.hamidbahreini.remember.data.insertFixture
import io.github.hamidbahreini.remember.data.testDatabase
import io.github.hamidbahreini.remember.media.MediaFiles
import io.github.hamidbahreini.remember.settings.AppLanguageManager
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.settings.DriveAccount
import io.github.hamidbahreini.remember.settings.DriveProblemKind
import io.github.hamidbahreini.remember.settings.SettingsBackup
import io.github.hamidbahreini.remember.srs.CardState
import io.github.hamidbahreini.remember.srs.Rating
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Uploads to Google Drive (SPEC §9.1), against a fake Drive that can lose the network at any moment. */
@RunWith(RobolectricTestRunner::class)
class DriveUploadTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private lateinit var db: RememberDatabase
    private lateinit var media: MediaFiles
    private lateinit var settings: AppSettings
    private lateinit var settingsBackup: SettingsBackup
    private lateinit var folders: BackupFolders
    private val clock = MovingClock(Instant.parse("2026-12-05T18:00:00Z"))
    private var drive = FakeDrive(clock.now)
    private val server = MockWebServer()
    private lateinit var api: DriveApi
    private val authorizer = FakeAuthorizer()
    private lateinit var folderId: String
    private val email = "learner@example.com"

    /** A clock the test moves by hand; the fake Drive's clock follows it. */
    private inner class MovingClock(var now: Instant) : Clock() {
        override fun instant(): Instant = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?): Clock = this
    }

    private fun later(duration: Duration) {
        clock.now = clock.now.plus(duration)
        drive.now = clock.now
    }

    private val mediaFiles = mapOf("img-photo.webp" to ByteArray(3000) { (it % 251).toByte() }, "rec-voice.m4a" to "voice".toByteArray())

    @Before fun setUp() = runBlocking {
        db = testDatabase(starterContent = true)
        media = MediaFiles(context)
        media.directory.deleteRecursively()
        media.directory.mkdirs()
        settings = newSettings()
        settingsBackup = SettingsBackup(settings, AppLanguageManager(context))
        folders = BackupFolders(context)
        val fixture = db.insertFixture()
        db.cardDao().update(db.cardDao().byId(fixture.cardId)!!.copy(state = CardState.Review, stability = 12.5, reps = 3, lastReview = clock.now))
        db.reviewLogDao().insert(ReviewLogEntity(cardId = fixture.cardId, rating = Rating.Good, reviewedAt = clock.now, durationMs = 4200, stateBefore = CardState.New, stabilityAfter = 2.0, difficultyAfter = 5.0, scheduledDays = 1))
        for ((name, bytes) in mediaFiles) {
            File(media.directory, name).writeBytes(bytes)
            db.mediaDao().insert(MediaEntity(fileName = name, sha256 = name, mime = "image/webp", origin = MediaOrigin.Camera, createdAt = clock.now))
        }
        server.dispatcher = drive
        server.start()
        api = DriveApi(OkHttpClient.Builder().retryOnConnectionFailure(false).build(), server.url("/"))
        folderId = drive.folder("Remember Test backups")
        settings.setDriveAccount(DriveAccount(email, folderId))
    }

    @After fun tearDown() {
        server.close()
        db.close()
        context.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        context.getDatabasePath("restored.db").parentFile?.deleteRecursively()
    }

    private fun newSettings() = AppSettings(PreferenceDataStoreFactory.create { File(context.cacheDir, "settings-${System.nanoTime()}.preferences_pb") })

    private fun automatic(settings: AppSettings = this.settings) = AutomaticBackups(
        DatabaseGate(context, clock), { BackupWriter(db, media, settingsBackup, clock, folders) }, { RestoreFinisher(folders, db, media, settingsBackup) },
        folders, settings, {}, clock,
    )

    private fun uploader(settings: AppSettings = this.settings, automatic: AutomaticBackups = automatic(settings)) =
        DriveUploader(settings, DriveTokens(authorizer), api, DriveBackupReader(api), DriveConfig("Remember Test backups", "Test phone"), automatic, folders, clock)

    /** A new Drive for a new try, with the backup folder the app connected. */
    private fun freshDrive() = runBlocking {
        drive = FakeDrive(clock.now)
        server.dispatcher = drive
        folderId = drive.folder("Remember Test backups")
        settings.setDriveAccount(null) // connected afresh: no upload yet
        settings.setDriveAccount(DriveAccount(email, folderId))
    }

    private fun mediaFolder(folder: String = folderId) = drive.inFolder(folder).single { it.name == DriveBackupLayout.MediaFolderName }.id

    /** What the app finds in Drive now, read as the app reads it. */
    private fun contents(folder: String = folderId): DriveContents = runBlocking { DriveBackupReader(api).contents("t", folder, mediaFolder(folder)) }

    private fun completeStems(folder: String = folderId) = DriveRetention.complete(contents(folder)).map { it.stem }

    private fun backUp(automatic: AutomaticBackups = automatic()) = runBlocking { assertTrue(automatic.backUpNow() is DailyBackupResult.Made) }

    private val mediaCount get() = mediaFiles.size

    // ---------- an upload

    @Test
    fun `a backup arrives complete - its pictures and recordings first, then the backup, its record last`() = runBlocking {
        backUp()
        val done = uploader().upload() as DriveUploadResult.Done

        assertEquals(mediaCount + 2, drive.uploaded.size)
        assertTrue(drive.uploaded.take(mediaCount).all(DriveBackupLayout::isMediaName))
        assertEquals("${done.stem}.zip", drive.uploaded[mediaCount])
        assertEquals("${done.stem}.json", drive.uploaded.last())
        assertEquals(listOf(done.stem), completeStems())

        val id = settings.installationId()
        assertTrue(done.stem.endsWith("-" + id.take(8)))
        val backup = DriveRetention.complete(contents()).single()
        assertEquals(DriveDevice(id, "Test phone"), backup.content.device)
        assertEquals(automatic().list().single().counts, backup.content.manifest.counts)
        for (item in drive.all().filter { it.content != null }) assertEquals(id, item.appProperties[DriveBackupLayout.DeviceKey])
        assertEquals(clock.now, settings.driveStatus.first().lastUploadAt)
        assertNull(settings.driveStatus.first().problem)
        assertFalse(done.folderRenewed)
        assertEquals(listOf<String?>(email), authorizer.asked.distinct())
    }

    @Test
    fun `later uploads send only what is new`() = runBlocking {
        backUp()
        uploader().upload()
        later(Duration.ofDays(1))
        backUp()
        assertEquals(2, (uploader().upload() as DriveUploadResult.Done).uploadedFiles) // the backup and its record
        assertEquals(0, (uploader().upload() as DriveUploadResult.Done).uploadedFiles) // nothing new: nothing sent

        later(Duration.ofDays(1))
        File(media.directory, "img-new.webp").writeBytes("new picture".toByteArray())
        db.mediaDao().insert(MediaEntity(fileName = "img-new.webp", sha256 = "img-new.webp", mime = "image/webp", origin = MediaOrigin.Camera, createdAt = clock.now))
        backUp()
        assertEquals(3, (uploader().upload() as DriveUploadResult.Done).uploadedFiles)
        assertEquals(mediaCount + 1, drive.inFolder(mediaFolder()).size)
        assertEquals(3, completeStems().size)
    }

    @Test
    fun `an upload cut off at any point never looks complete, and the next run finishes it`() = runBlocking {
        backUp()
        for (cut in 0 until mediaCount + 2) {
            freshDrive()
            drive.cutAfterUploads = cut
            assertTrue("cut after $cut", uploader().upload() is DriveUploadResult.TryLater)
            drive.offline = false
            drive.cutAfterUploads = null
            assertEquals("cut after $cut", emptyList<String>(), completeStems())
            assertNull(settings.driveStatus.first().lastUploadAt)

            val done = uploader().upload() as DriveUploadResult.Done
            assertEquals("cut after $cut", listOf(done.stem), completeStems())
            assertEquals("each file arrived once: $cut", drive.uploaded.distinct(), drive.uploaded)
            assertEquals(mediaCount + 2, drive.uploaded.size)
        }
    }

    @Test
    fun `an upload whose answer was lost is not sent twice`() = runBlocking {
        backUp()
        for (lost in 1..mediaCount + 2) {
            freshDrive()
            drive.loseAnswerOfUpload = lost
            assertTrue("answer $lost lost", uploader().upload() is DriveUploadResult.TryLater)
            drive.loseAnswerOfUpload = null
            assertTrue(uploader().upload() is DriveUploadResult.Done)
            assertEquals("answer $lost lost", drive.uploaded.distinct(), drive.uploaded)
            assertEquals(1, completeStems().size)
        }
    }

    @Test
    fun `airplane mode in the middle of an upload - it waits quietly and later finishes`() = runBlocking {
        backUp()
        drive.cutAfterUploads = 1
        val waiting = uploader().upload() as DriveUploadResult.TryLater
        assertTrue(waiting.detail, waiting.detail.isNotEmpty())
        assertNull("no message for a network that went away", settings.driveStatus.first().problem)
        // Still no network at the next try: still quiet.
        assertTrue(uploader().upload() is DriveUploadResult.TryLater)
        drive.offline = false
        drive.cutAfterUploads = null
        assertTrue(uploader().upload() is DriveUploadResult.Done)
    }

    @Test
    fun `Drive that reports no SHA-256 is checked with its MD5`() = runBlocking {
        drive.reportSha256 = false
        backUp()
        assertTrue(uploader().upload() is DriveUploadResult.Done)
        assertEquals(1, completeStems().size)
    }

    @Test
    fun `a file that arrives different is removed again and the upload does not count`() = runBlocking {
        drive.corruptUploads = true
        backUp()
        val result = uploader().upload() as DriveUploadResult.Problem
        assertEquals(DriveProblemKind.Failed, result.problem.kind)
        assertTrue(drive.all().filter { it.content != null }.all { it.trashed })
        assertNull(settings.driveStatus.first().lastUploadAt)
        assertEquals(DriveProblemKind.Failed, settings.driveStatus.first().problem!!.kind)
    }

    // ---------- problems: quiet ones and ones I must act on

    @Test
    fun `access removed - Google asks me again, so the app asks me to reconnect and sends nothing`() = runBlocking {
        backUp()
        authorizer.next = DriveAuthorization.NeedsConsent(PendingIntent.getActivity(context, 0, Intent(), PendingIntent.FLAG_IMMUTABLE))
        val result = uploader().upload() as DriveUploadResult.Problem
        assertEquals(DriveProblemKind.Reconnect, result.problem.kind)
        assertEquals(DriveProblemKind.Reconnect, settings.driveStatus.first().problem!!.kind)
        assertEquals(emptyList<String>(), drive.requests)
    }

    @Test
    fun `a token Drive refuses is replaced once - refused again, I must reconnect`() = runBlocking {
        backUp()
        drive.override = { request -> if (request.headers["Authorization"] == "Bearer stale") FakeDrive.driveError(401, "authError") else null }
        authorizer.answers.clear()
        authorizer.answers.addAll(listOf(DriveAuthorization.Granted("stale"), DriveAuthorization.Granted("fresh")))
        assertTrue(uploader().upload() is DriveUploadResult.Done)
        assertEquals(listOf("stale"), authorizer.cleared)

        authorizer.next = DriveAuthorization.Granted("stale")
        later(Duration.ofDays(1))
        backUp()
        assertEquals(DriveProblemKind.Reconnect, (uploader().upload() as DriveUploadResult.Problem).problem.kind)
    }

    @Test
    fun `Drive full is a message - no network or a busy Drive only wait`() = runBlocking {
        backUp()
        drive.override = { request -> if (request.url.encodedPath.startsWith("/upload/")) FakeDrive.driveError(403, "storageQuotaExceeded") else null }
        assertEquals(DriveProblemKind.DriveFull, (uploader().upload() as DriveUploadResult.Problem).problem.kind)
        assertEquals(DriveProblemKind.DriveFull, settings.driveStatus.first().problem!!.kind)

        for (busy in listOf(FakeDrive.driveError(503, "backendError"), FakeDrive.driveError(429, "rateLimitExceeded"), FakeDrive.driveError(403, "userRateLimitExceeded"))) {
            drive.override = { busy }
            assertTrue(uploader().upload() is DriveUploadResult.TryLater)
        }
        drive.override = null
        drive.offline = true
        assertTrue(uploader().upload() is DriveUploadResult.TryLater)
        assertEquals("a quiet try keeps the message I must act on", DriveProblemKind.DriveFull, settings.driveStatus.first().problem!!.kind)

        drive.offline = false
        assertTrue(uploader().upload() is DriveUploadResult.Done)
        assertNull(settings.driveStatus.first().problem)
    }

    @Test
    fun `the backup folder deleted in Drive - a new one is made, used from then on, and I am told`() = runBlocking {
        backUp()
        uploader().upload()
        val old = folderId
        drive.trash(old) // I deleted the folder in Drive: it is in the trash

        later(Duration.ofHours(1))
        val done = uploader().upload() as DriveUploadResult.Done
        assertTrue(done.folderRenewed)
        val renewed = settings.driveAccount.first()!!.folderId
        assertNotEquals(old, renewed)
        assertEquals(clock.now, settings.driveStatus.first().folderRenewedAt)
        assertEquals(listOf(done.stem), completeStems(renewed))
        assertEquals(mediaCount + 2, drive.inFolder(renewed).size + drive.inFolder(mediaFolder(renewed)).size - 1)

        // Deleted for good this time: the same.
        drive.delete(renewed)
        later(Duration.ofHours(1))
        assertTrue((uploader().upload() as DriveUploadResult.Done).folderRenewed)
        assertEquals(1, completeStems(settings.driveAccount.first()!!.folderId).size)

        // The next upload uses the new folder without a new notice.
        later(Duration.ofDays(1))
        backUp()
        assertFalse((uploader().upload() as DriveUploadResult.Done).folderRenewed)
    }

    @Test
    fun `thinning out failing does not undo the upload`() = runBlocking {
        drive.pageSize = 1000 // many days of files; pages are tried elsewhere
        backUp()
        uploader().upload()
        drive.override = { request -> if (request.method == "PATCH") FakeDrive.driveError(503, "backendError") else null }
        repeat(30) {
            later(Duration.ofDays(1))
            backUp()
            val done = uploader().upload() as DriveUploadResult.Done
            assertEquals(0, done.trashedFiles)
        }
        assertEquals(clock.now, settings.driveStatus.first().lastUploadAt)
        drive.override = null
        later(Duration.ofHours(1))
        assertTrue((uploader().upload() as DriveUploadResult.Done).trashedFiles > 0)
    }

    // ---------- thinning out, over time and with two phones

    @Test
    fun `over 100 days Drive keeps what the retention says, and a picture only while a kept backup needs it`() = runBlocking {
        drive.pageSize = 1000 // many days of files; pages are tried elsewhere
        val automatic = automatic()
        val stranger = drive.file("notes.txt", folderId, "mine".toByteArray())
        val photo = FakeDrive.hash("SHA-256", mediaFiles.getValue("img-photo.webp"))
        val made = mutableListOf<Instant>()
        var photoGone = Instant.MAX
        repeat(100) { day ->
            if (day == 10) File(media.directory, "img-photo.webp").delete().also { photoGone = clock.now }
            backUp(automatic)
            made += clock.now
            assertTrue("day $day", uploader(automatic = automatic).upload() is DriveUploadResult.Done)

            val kept = BackupRetention.keep(made, { it }, ZoneId.systemDefault())
            val inDrive = DriveRetention.complete(contents()).map { it.madeAt }
            assertEquals("day $day", kept.sortedDescending(), inDrive)
            val photoInDrive = drive.inFolder(mediaFolder()).any { it.name == photo }
            assertEquals("day $day", kept.any { it < photoGone }, photoInDrive)
            later(Duration.ofDays(1))
        }
        assertFalse("never another file", drive.get(stranger)!!.trashed)
        // Everything that went, went to the trash, and was the app's own.
        val trashed = drive.all().filter { it.trashed }
        assertTrue(trashed.isNotEmpty())
        assertTrue(trashed.all { it.appProperties[DriveBackupLayout.DeviceKey] == settings.installationId() })
        assertTrue(trashed.all { DriveBackupLayout.parse(it.name) != null || DriveBackupLayout.isMediaName(it.name) })
    }

    @Test
    fun `a backup I moved to a folder of my own keeps its pictures in Drive`() = runBlocking {
        drive.pageSize = 1000 // many days of files; pages are tried elsewhere
        val automatic = automatic()
        val photo = FakeDrive.hash("SHA-256", mediaFiles.getValue("img-photo.webp"))
        backUp(automatic)
        assertTrue(uploader(automatic = automatic).upload() is DriveUploadResult.Done)
        // I move that backup out of the backup folder, to keep it.
        val mine = drive.folder("Kept by me")
        val moved = drive.inFolder(folderId).filter { DriveBackupLayout.parse(it.name) != null }
        assertEquals(2, moved.size)
        moved.forEach { drive.move(it.id, mine) }

        // The photo is gone on the phone; two months of uploads thin out everything else.
        File(media.directory, "img-photo.webp").delete()
        later(Duration.ofDays(1))
        repeat(60) {
            backUp(automatic)
            assertTrue(uploader(automatic = automatic).upload() is DriveUploadResult.Done)
            later(Duration.ofDays(1))
        }
        assertTrue(drive.all().any { it.trashed }) // the thinning out did run
        assertTrue("the moved backup needs it", drive.inFolder(mediaFolder()).any { it.name == photo })
        assertTrue(moved.none { drive.get(it.id)!!.trashed })
        assertEquals(listOf(mine), moved.flatMap { drive.get(it.id)!!.parents }.distinct())
    }

    @Test
    fun `an upload answer without checksums is checked again, not taken for a different file`() = runBlocking {
        drive.checksumsInUploadAnswer = false
        backUp()
        val result = uploader().upload()
        assertTrue(result.toString(), result is DriveUploadResult.Done)
        assertTrue(drive.all().none { it.trashed })
        assertEquals(1, completeStems().size)
    }

    @Test
    fun `two phones on one account - each thins out only its own, and what the other needs stays`() = runBlocking {
        drive.pageSize = 1000 // many days of files; pages are tried elsewhere
        val oldPhone = newSettings().apply { setDriveAccount(DriveAccount(email, folderId)) }
        val automatic = automatic()
        val photo = FakeDrive.hash("SHA-256", mediaFiles.getValue("img-photo.webp"))

        // The old phone uploads three days, then is put away.
        repeat(3) {
            backUp(automatic)
            assertTrue(uploader(oldPhone, automatic).upload() is DriveUploadResult.Done)
            later(Duration.ofDays(1))
        }
        val oldStems = completeStems()
        assertEquals(3, oldStems.size)
        assertNotEquals(oldPhone.installationId(), settings.installationId())

        // The new phone no longer has the photo, and uploads every day for two months.
        File(media.directory, "img-photo.webp").delete()
        repeat(60) {
            backUp(automatic)
            assertTrue(uploader(settings, automatic).upload() is DriveUploadResult.Done)
            later(Duration.ofDays(1))
        }

        val complete = DriveRetention.complete(contents())
        assertEquals("the old phone's backups are all there, whole", oldStems.toSet(), complete.filter { it.content.device.id == oldPhone.installationId() }.map { it.stem }.toSet())
        assertTrue("the photo they need stays", drive.inFolder(mediaFolder()).any { it.name == photo })
        assertTrue("the new phone thinned out its own", complete.count { it.content.device.id == settings.installationId() } in 10..17)
    }

    // ---------- and back

    @Test
    fun `a backup in Drive comes back whole on a new phone, and the existing restore accepts it`() = runBlocking {
        backUp()
        uploader().upload()

        // A new phone: nothing of this one's backups or media, only Drive.
        automatic().store.folder.deleteRecursively()
        folders.daily.deleteRecursively()
        val store = BackupMediaStore(File(context.cacheDir, "new-phone-store-${System.nanoTime()}"))
        val contents = contents()
        val newest = DriveRetention.complete(contents).first()
        val zip = File(context.cacheDir, "from-drive-${System.nanoTime()}.zip")
        DriveBackupReader(api).download("t", newest, contents.media, zip, store)

        val check = BackupVerifier.check(zip, File(context.cacheDir, "check-${System.nanoTime()}"), store) as BackupCheck.Valid
        assertEquals(newest.content.manifest, check.manifest)
        media.directory.listFiles()!!.forEach { it.delete() }
        RestoreStager.stage(check, context.filesDir, store)
        assertTrue(PendingRestore.applyIfReady(context, "restored.db"))
        for ((name, bytes) in mediaFiles) assertTrue(name, bytes.contentEquals(File(media.directory, name).readBytes()))
        val restored = Room.databaseBuilder(context, RememberDatabase::class.java, "restored.db").allowMainThreadQueries().build()
        try {
            for (table in listOf("deck_config", "deck", "note_type", "note", "note_version", "card", "review_log", "media")) {
                assertEquals(table, db.openHelper.readableDatabase.rows(table), restored.openHelper.readableDatabase.rows(table))
            }
        } finally {
            restored.close()
        }
    }

    @Test
    fun `a backup whose file in Drive is not the one its record names is refused on the way back`() = runBlocking {
        backUp()
        uploader().upload()
        val contents = contents()
        val newest = DriveRetention.complete(contents).first()
        val damaged = newest.copy(content = newest.content.copy(backup = newest.content.backup.copy(sha256 = "0".repeat(64))))
        val zip = File(context.cacheDir, "from-drive-${System.nanoTime()}.zip")
        try {
            DriveBackupReader(api).download("t", damaged, contents.media, zip, BackupMediaStore(File(context.cacheDir, "s-${System.nanoTime()}")))
            throw AssertionError("a file that is not the one its record names must be refused")
        } catch (e: java.io.IOException) {
            assertFalse(zip.exists())
        }
    }

    private fun SupportSQLiteDatabase.rows(table: String): List<String> = query("SELECT * FROM $table ORDER BY id").use { cursor ->
        buildList {
            while (cursor.moveToNext()) add((0 until cursor.columnCount).joinToString("|") { "${cursor.getColumnName(it)}=${cursor.getString(it)}" })
        }
    }
}
