package io.github.hamidbahreini.remember.data.drive

import android.app.PendingIntent
import android.content.Intent
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.hamidbahreini.remember.data.backup.AutomaticBackups
import io.github.hamidbahreini.remember.data.backup.BackupFolders
import io.github.hamidbahreini.remember.data.backup.BackupFormat
import io.github.hamidbahreini.remember.data.backup.BackupMediaStore
import io.github.hamidbahreini.remember.data.backup.BackupRepository
import io.github.hamidbahreini.remember.data.backup.BackupVerifier
import io.github.hamidbahreini.remember.data.backup.BackupWriter
import io.github.hamidbahreini.remember.data.backup.DailyBackupResult
import io.github.hamidbahreini.remember.data.backup.RestoreFinisher
import io.github.hamidbahreini.remember.data.db.DatabaseGate
import io.github.hamidbahreini.remember.data.db.PendingRestore
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.MediaEntity
import io.github.hamidbahreini.remember.data.entities.MediaOrigin
import io.github.hamidbahreini.remember.data.entities.ReviewLogEntity
import io.github.hamidbahreini.remember.data.insertFixture
import io.github.hamidbahreini.remember.data.repositories.DeckRepository
import io.github.hamidbahreini.remember.data.repositories.LessonInstaller
import io.github.hamidbahreini.remember.data.repositories.NoteRepository
import io.github.hamidbahreini.remember.data.testDatabase
import io.github.hamidbahreini.remember.media.MediaFiles
import io.github.hamidbahreini.remember.settings.AppLanguageManager
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.settings.DriveAccount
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

/**
 * Restore from Google Drive (SPEC §9.1), against the fake Drive: the list of every phone's backups, and one of them
 * brought back. Download first, change later: until the restore is confirmed and staged, a download that breaks off
 * or a file that is not the one its record names leaves my data exactly as it was.
 */
@RunWith(RobolectricTestRunner::class)
class DriveRestoreTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private lateinit var db: RememberDatabase
    private lateinit var media: MediaFiles
    private lateinit var settings: AppSettings
    private lateinit var settingsBackup: SettingsBackup
    private lateinit var folders: BackupFolders
    private val clock = MovingClock(Instant.parse("2026-12-05T18:00:00Z"))
    private val drive = FakeDrive(clock.now)
    private val server = MockWebServer()
    private lateinit var api: DriveApi
    private val authorizer = FakeAuthorizer()
    private lateinit var folderId: String
    private val email = "learner@example.com"
    private val folderName = "Remember Test backups"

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
    private val tables = listOf("deck_config", "deck", "note_type", "note", "note_version", "card", "review_log", "media")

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
        folderId = drive.folder(folderName)
        settings.setDriveAccount(DriveAccount(email, folderId))
    }

    @After fun tearDown() {
        server.close()
        db.close()
        context.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        folders.fromDrive.deleteRecursively()
        context.getDatabasePath("restored.db").parentFile?.deleteRecursively()
    }

    private fun newSettings() = AppSettings(PreferenceDataStoreFactory.create { File(context.cacheDir, "settings-${System.nanoTime()}.preferences_pb") })

    /** Another installation of the app (a new install, or another phone) connected to the same folder. */
    private fun anotherPhone() = runBlocking { newSettings().apply { setDriveAccount(DriveAccount(email, folderId)) } }

    private fun automatic(settings: AppSettings = this.settings) = AutomaticBackups(
        DatabaseGate(context, clock), { BackupWriter(db, media, settingsBackup, clock, folders) }, { RestoreFinisher(folders, db, media, settingsBackup) },
        folders, settings, {}, clock,
    )

    private fun uploader(settings: AppSettings = this.settings, automatic: AutomaticBackups = automatic(settings), phone: String = "Test phone") =
        DriveUploader(settings, DriveTokens(authorizer), api, DriveBackupReader(api), DriveConfig(folderName, phone), automatic, folders, clock)

    private fun restore(settings: AppSettings = this.settings, automatic: AutomaticBackups = automatic(settings)) =
        DriveRestore(context, settings, DriveTokens(authorizer), api, DriveBackupReader(api), DriveConfig(folderName, "Test phone"), automatic, folders)

    private fun repository(settings: AppSettings = this.settings, automatic: AutomaticBackups = automatic(settings)) =
        BackupRepository(context, BackupWriter(db, media, settingsBackup, clock, folders), folders, RestoreFinisher(folders, db, media, settingsBackup), media, settings, automatic, clock)

    /** A daily backup, uploaded. */
    private fun upload(settings: AppSettings = this.settings, automatic: AutomaticBackups = automatic(settings), phone: String = "Test phone"): DriveUploadResult.Done = runBlocking {
        assertTrue(automatic.backUpNow() is DailyBackupResult.Made)
        val result = uploader(settings, automatic, phone).upload()
        assertTrue(result.toString(), result is DriveUploadResult.Done)
        result as DriveUploadResult.Done
    }

    private fun listed(restore: DriveRestore = restore()): List<DriveRestoreChoice> = runBlocking {
        val list = restore.list()
        assertTrue(list.toString(), list is DriveBackupList.Found)
        (list as DriveBackupList.Found).backups
    }

    private fun mediaFolder() = drive.inFolder(folderId).single { it.name == DriveBackupLayout.MediaFolderName }.id

    private fun completeStems(): List<String> = runBlocking {
        DriveRetention.complete(DriveBackupReader(api).contents("t", folderId, mediaFolder())).map { it.stem }
    }

    /** As on a new phone, the app keeps none of its daily backups or their pictures: everything comes from Drive. */
    private fun forgetDailyBackups() {
        folders.daily.deleteRecursively()
        folders.dailyMedia.deleteRecursively()
    }

    /** Everything of mine on the phone: every row, the pictures and recordings, the backups the app keeps, any restore. */
    private fun mine(): List<String> = buildList {
        for (table in tables) db.openHelper.readableDatabase.rows(table).forEach { add("$table: $it") }
        for (folder in listOf(media.directory, folders.daily, folders.dailyMedia, folders.safety, File(context.filesDir, PendingRestore.PendingFolder))) {
            folder.walk().filter { it.isFile }.sortedBy { it.path }.forEach { add("${it.relativeTo(context.filesDir)}: ${FakeDrive.hash("SHA-256", it.readBytes())}") }
        }
    }

    /** Puts a staged restore in place as the next start of the app does, into "restored.db", and checks it is mine. */
    private fun assertRestoredWhole(rowsBefore: Map<String, List<String>>) {
        media.directory.listFiles()!!.forEach { it.delete() }
        assertTrue(PendingRestore.applyIfReady(context, "restored.db"))
        for ((name, bytes) in mediaFiles) assertTrue(name, bytes.contentEquals(File(media.directory, name).readBytes()))
        val restored = Room.databaseBuilder(context, RememberDatabase::class.java, "restored.db").allowMainThreadQueries().build()
        try {
            for (table in tables) assertEquals(table, rowsBefore.getValue(table), restored.openHelper.readableDatabase.rows(table))
        } finally {
            restored.close()
        }
    }

    // ---------- the list

    @Test
    fun `the list holds every phone's complete backups, newest first, with when, which phone, which version and what each holds`() = runBlocking {
        val oldPhone = anotherPhone()
        val automatic = automatic()
        upload(oldPhone, automatic, phone = "Old phone")
        later(Duration.ofDays(1))
        upload(oldPhone, automatic, phone = "Old phone")
        later(Duration.ofDays(1))
        upload(settings, automatic)
        later(Duration.ofDays(1))
        // An upload that broke off before its record: not complete, so not offered.
        assertTrue(automatic.backUpNow() is DailyBackupResult.Made)
        drive.cutAfterUploads = 1
        assertTrue(uploader(settings, automatic).upload() is DriveUploadResult.TryLater)
        drive.offline = false
        drive.cutAfterUploads = null
        val writes = drive.requests.size

        val backups = listed()

        assertEquals(3, backups.size)
        assertEquals(backups.map { it.madeAt }.sortedDescending(), backups.map { it.madeAt })
        assertEquals(listOf("Test phone", "Old phone", "Old phone"), backups.map { it.phone })
        assertEquals(listOf(true, false, false), backups.map { it.thisPhone })
        val counts = automatic.list().first().counts
        for (backup in backups) {
            assertEquals(counts, backup.counts)
            assertEquals(1, backup.counts.notes)
            assertEquals(1, backup.counts.reviewLogs)
            assertEquals(mediaFiles.size, backup.counts.mediaFiles)
            assertTrue(backup.appVersion.isNotBlank())
        }
        assertTrue("the list only reads Drive", drive.requests.drop(writes).all { it.startsWith("GET ") })
    }

    @Test
    fun `no backups in Drive yet - an empty list, and nothing is made there`() = runBlocking {
        assertEquals(emptyList<DriveRestoreChoice>(), listed())
        assertEquals(listOf(folderId), drive.all().map { it.id })
    }

    @Test
    fun `the folder I connected is gone - the backups in the app's folder of the same name are listed`() = runBlocking {
        upload()
        settings.setDriveAccount(DriveAccount(email, "a-folder-deleted-for-good"))
        assertEquals(1, listed().size)
    }

    @Test
    fun `not connected, access removed, no network, Drive API off - the list says which, and so does a download`() = runBlocking {
        upload()
        val choice = listed().single()

        settings.setDriveAccount(null)
        assertEquals(DriveBackupList.Problem(DriveRestoreProblem.NotConnected), restore().list())
        assertEquals(DriveFetch.Problem(DriveRestoreProblem.NotConnected), restore().fetch(choice))
        settings.setDriveAccount(DriveAccount(email, folderId))

        fun assertProblem(expected: DriveRestoreProblem) {
            val list = runBlocking { restore().list() }
            assertEquals(list.toString(), expected, (list as DriveBackupList.Problem).problem)
            val fetched = runBlocking { restore().fetch(choice) }
            assertEquals(fetched.toString(), expected, (fetched as DriveFetch.Problem).problem)
            assertFalse(folders.fromDrive.exists())
        }

        authorizer.next = DriveAuthorization.NeedsConsent(PendingIntent.getActivity(context, 0, Intent(), PendingIntent.FLAG_IMMUTABLE))
        assertProblem(DriveRestoreProblem.Reconnect)
        authorizer.next = DriveAuthorization.Offline
        assertProblem(DriveRestoreProblem.Offline)
        authorizer.next = DriveAuthorization.NotSetUp("no OAuth client")
        assertProblem(DriveRestoreProblem.NotSetUp)
        authorizer.next = DriveAuthorization.Granted("token-2")

        drive.offline = true
        assertProblem(DriveRestoreProblem.Offline)
        drive.offline = false
        drive.override = { FakeDrive.driveError(403, "accessNotConfigured") }
        assertProblem(DriveRestoreProblem.NotSetUp)
        drive.override = { FakeDrive.driveError(503, "backendError") }
        assertProblem(DriveRestoreProblem.Offline) // Drive busy: try again later
        drive.override = { FakeDrive.driveError(401, "authError") }
        assertProblem(DriveRestoreProblem.Reconnect) // a fresh token refused too
        assertTrue(authorizer.cleared.isNotEmpty())
    }

    // ---------- download first, change later

    @Test
    fun `a backup is downloaded and checked whole before anything changes, and restoring it makes a safety backup first`() = runBlocking {
        upload()
        forgetDailyBackups()
        val rowsBefore = tables.associateWith { db.openHelper.readableDatabase.rows(it) }
        val before = mine()
        val choice = listed().single()
        drive.downloaded.clear() // the list read the records

        val ready = restore().fetch(choice) as DriveFetch.Ready

        assertEquals("nothing of mine changed", before, mine())
        assertEquals(choice.backup.content.manifest, ready.check.manifest)
        assertEquals("the backup first, then each picture and recording", listOf(choice.backup.zip.name) + choice.backup.content.media.map { it.name }, drive.downloaded)
        assertTrue(folders.fromDrive.isDirectory)

        val safety = repository().stageRestore(ready.check, ready.store)
        assertTrue("the safety backup is a complete one", BackupVerifier.check(safety, File(context.cacheDir, "check-${System.nanoTime()}")) is io.github.hamidbahreini.remember.data.backup.BackupCheck.Valid)
        assertFalse("the download is removed once staged", folders.fromDrive.exists())
        assertRestoredWhole(rowsBefore)
    }

    @Test
    fun `a download cut off at any point leaves everything as it was, and the next try brings it whole`() = runBlocking {
        upload()
        forgetDailyBackups()
        val before = mine()
        val choice = listed().single()
        val downloads = 1 + mediaFiles.size

        for (cut in 0 until downloads) {
            drive.cutAfterDownloads = cut
            val result = restore().fetch(choice)
            assertEquals("cut after $cut: $result", DriveRestoreProblem.Offline, (result as DriveFetch.Problem).problem)
            assertTrue("cut after $cut", drive.offline)
            assertFalse("cut after $cut", folders.fromDrive.exists())
            assertEquals("cut after $cut", before, mine())
            drive.offline = false
            drive.cutAfterDownloads = null
        }

        assertTrue(restore().fetch(choice) is DriveFetch.Ready)
        assertEquals(before, mine())
    }

    @Test
    fun `a file in Drive that is not the one its record names is refused, and nothing changes`() = runBlocking {
        upload()
        forgetDailyBackups()
        val before = mine()
        val choice = listed().single()

        fun assertDamaged(what: String) {
            val result = runBlocking { restore().fetch(choice) }
            assertEquals("$what: $result", DriveRestoreProblem.Damaged, (result as DriveFetch.Problem).problem)
            assertFalse(what, folders.fromDrive.exists())
            assertEquals(what, before, mine())
        }

        drive.corruptDownloads = true
        assertDamaged("changed on the way")
        drive.corruptDownloads = false

        val zip = drive.get(choice.backup.zip.id)!!
        val original = zip.content!!
        drive.replace(zip.id, original.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() })
        assertDamaged("the backup changed in Drive")
        drive.replace(zip.id, original)

        val photo = drive.inFolder(mediaFolder()).first()
        drive.replace(photo.id, "another picture".toByteArray())
        assertDamaged("a picture changed in Drive")
    }

    @Test
    fun `pictures and recordings this phone keeps already are not downloaded again`() = runBlocking {
        upload()
        val choice = listed().single()
        drive.downloaded.clear() // the list read the records

        val ready = restore().fetch(choice) as DriveFetch.Ready

        assertEquals(listOf(choice.backup.zip.name), drive.downloaded)
        assertTrue(File(folders.fromDrive, "media").list().isNullOrEmpty())
        for (needed in choice.backup.content.media) assertTrue(ready.store.find(needed.sha256)!!.startsWith(folders.dailyMedia))
        restore().letGo()
        assertFalse("not restored after all: the download is removed", folders.fromDrive.exists())
    }

    @Test
    fun `the restore folder's store reads this phone's own pictures but keeps what it gets apart`() {
        val own = BackupMediaStore(File(context.cacheDir, "app-store-${System.nanoTime()}"))
        val fromDrive = BackupMediaStore(File(context.cacheDir, "drive-store-${System.nanoTime()}"), fallback = own)
        val kept = File(context.cacheDir, "kept-${System.nanoTime()}").apply { writeBytes("kept".toByteArray()) }
        val keptSha = FakeDrive.hash("SHA-256", kept.readBytes())
        own.put(kept, keptSha, 4)
        val fetched = File(context.cacheDir, "fetched-${System.nanoTime()}").apply { writeBytes("fetched".toByteArray()) }
        val fetchedSha = FakeDrive.hash("SHA-256", fetched.readBytes())

        assertTrue(fromDrive.has(keptSha, 4))
        assertFalse(fromDrive.has(keptSha, 5))
        assertEquals(own.file(keptSha), fromDrive.find(keptSha))
        fromDrive.put(fetched, fetchedSha, 7)
        assertTrue(fromDrive.file(fetchedSha).isFile)
        assertFalse("the app's own store is never written", own.file(fetchedSha).exists())
        assertNull(own.find(fetchedSha))
    }

    // ---------- a new phone

    @Test
    fun `a new phone sees the old phone's backups, restores one whole, then uploads under its own name and keeps the old phone's`() = runBlocking {
        drive.pageSize = 1000 // many files; pages are tried elsewhere
        val automatic = automatic()
        repeat(3) {
            upload(settings, automatic, phone = "Old phone")
            later(Duration.ofDays(1))
        }
        val oldStems = completeStems()
        val rowsBefore = tables.associateWith { db.openHelper.readableDatabase.rows(it) }

        // A fresh install connects the same Drive (the app finds its folder by name): none of the old phone's files.
        forgetDailyBackups()
        val newPhone = anotherPhone()
        assertNotEquals(settings.installationId(), newPhone.installationId())
        val newAutomatic = automatic(newPhone)
        val backups = listed(restore(newPhone, newAutomatic))
        assertEquals(oldStems.toSet(), backups.map { it.backup.stem }.toSet())
        assertTrue("none of them is this phone's", backups.none { it.thisPhone })
        assertTrue(backups.all { it.phone == "Old phone" })

        val ready = restore(newPhone, newAutomatic).fetch(backups.first()) as DriveFetch.Ready
        repository(newPhone, newAutomatic).stageRestore(ready.check, ready.store)
        assertRestoredWhole(rowsBefore)

        // From now on the new phone uploads under its own name; thinning out never touches the old phone's backups.
        val trashedBefore = drive.all().count { it.trashed }
        repeat(12) {
            val done = upload(newPhone, newAutomatic, phone = "New phone")
            assertTrue(done.stem.endsWith("-" + newPhone.installationId().take(8)))
            later(Duration.ofDays(1))
        }
        val complete = DriveRetention.complete(DriveBackupReader(api).contents("t", folderId, mediaFolder()))
        assertEquals("the old phone's backups are all there, whole", oldStems.toSet(), complete.filter { it.content.device.id == settings.installationId() }.map { it.stem }.toSet())
        assertTrue("the new phone thinned out its own", drive.all().count { it.trashed } > trashedBefore)
        assertTrue(drive.all().filter { it.trashed && it.content != null && !DriveBackupLayout.isMediaName(it.name) }.all { it.appProperties[DriveBackupLayout.DeviceKey] == newPhone.installationId() })
        assertEquals(listOf("New phone", "Old phone"), listed(restore(newPhone, newAutomatic)).map { it.phone }.distinct())
    }

    /** A new installation's database: the starter content and every built-in lesson, no study of mine. */
    private fun newInstallation(): RememberDatabase = runBlocking {
        testDatabase(starterContent = true).also { fresh ->
            LessonInstaller(fresh, DeckRepository(fresh, clock), NoteRepository(fresh, clock), newSettings()).installMissing()
        }
    }

    @Test
    fun `a new installation with only the built-in lessons uploads nothing, so it never puts an empty backup at the top of the list`() = runBlocking {
        val studied = db
        db = newInstallation()
        try {
            assertTrue(db.noteDao().count() > 0)
            val automatic = automatic()
            assertTrue(automatic.backUpNow() is DailyBackupResult.Made)
            assertEquals(false, automatic.list().single().file.let { BackupFormat.manifestOf(it)!!.holdsMyStudy })

            assertEquals(DriveUploadResult.NothingToUpload, uploader(settings, automatic).upload())
            assertTrue(drive.uploaded.isEmpty())
            assertEquals(listOf(folderId), drive.all().map { it.id })
            assertNull(settings.driveStatus.first().problem)
            assertNull(settings.driveStatus.first().lastUploadAt)

            // Connecting asks for an upload at once; with no daily backup yet, one is made, and still nothing is sent.
            folders.daily.deleteRecursively()
            assertEquals(DriveUploadResult.NothingToUpload, uploader(settings, automatic).upload())
            assertEquals(1, automatic.list().size)
            assertTrue(drive.uploaded.isEmpty())
        } finally {
            db.close()
            db = studied
        }
    }

    @Test
    fun `after a restore on a new phone, the first upload carries the restored study, not the backup made before it`() = runBlocking {
        val studied = db
        db = newInstallation() // the new phone, connected to Drive before the restore
        val automatic = automatic()
        assertEquals(DriveUploadResult.NothingToUpload, uploader(settings, automatic).upload())
        val before = automatic.list().single()
        db.close()

        db = studied // what the restore brought
        later(Duration.ofMinutes(5))
        val done = uploader(settings, automatic).upload()

        assertTrue(done.toString(), done is DriveUploadResult.Done)
        val uploaded = listed().single()
        assertTrue(uploaded.thisPhone)
        assertEquals(true, uploaded.backup.content.manifest.holdsMyStudy)
        assertEquals(1, uploaded.counts.reviewLogs)
        assertNotEquals(before.file.name, automatic.list().first().file.name) // a fresh daily backup, made for this upload
    }

    private fun SupportSQLiteDatabase.rows(table: String): List<String> = query("SELECT * FROM $table ORDER BY id").use { cursor ->
        buildList {
            while (cursor.moveToNext()) add((0 until cursor.columnCount).joinToString("|") { "${cursor.getColumnName(it)}=${cursor.getString(it)}" })
        }
    }
}
