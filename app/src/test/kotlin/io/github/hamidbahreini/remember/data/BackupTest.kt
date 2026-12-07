package io.github.hamidbahreini.remember.data

import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.hamidbahreini.remember.data.backup.AutomaticBackups
import io.github.hamidbahreini.remember.data.backup.BackupCheck
import io.github.hamidbahreini.remember.data.backup.BackupCounts
import io.github.hamidbahreini.remember.data.backup.BackupDatabase
import io.github.hamidbahreini.remember.data.backup.BackupFile
import io.github.hamidbahreini.remember.data.backup.BackupFolders
import io.github.hamidbahreini.remember.data.backup.BackupFormat
import io.github.hamidbahreini.remember.data.backup.BackupManifest
import io.github.hamidbahreini.remember.data.backup.BackupMediaStore
import io.github.hamidbahreini.remember.data.backup.BackupProblem
import io.github.hamidbahreini.remember.data.backup.BackupRepository
import io.github.hamidbahreini.remember.data.backup.BackupRetention
import io.github.hamidbahreini.remember.data.backup.BackupVerifier
import io.github.hamidbahreini.remember.data.backup.BackupWriter
import io.github.hamidbahreini.remember.data.backup.DailyBackupResult
import io.github.hamidbahreini.remember.data.backup.RestoreFinisher
import io.github.hamidbahreini.remember.data.backup.RestoreStager
import io.github.hamidbahreini.remember.data.db.DatabaseGate
import io.github.hamidbahreini.remember.data.db.DatabaseStartup
import io.github.hamidbahreini.remember.data.db.Migrations
import io.github.hamidbahreini.remember.data.db.PendingRestore
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.ChangedBy
import io.github.hamidbahreini.remember.data.entities.MediaEntity
import io.github.hamidbahreini.remember.data.entities.MediaOrigin
import io.github.hamidbahreini.remember.data.entities.NoteVersionEntity
import io.github.hamidbahreini.remember.data.entities.ReviewLogEntity
import io.github.hamidbahreini.remember.media.MediaFiles
import io.github.hamidbahreini.remember.settings.AppLanguageManager
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.settings.SettingsBackup
import io.github.hamidbahreini.remember.settings.ThemeChoice
import io.github.hamidbahreini.remember.srs.CardState
import io.github.hamidbahreini.remember.srs.Rating
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Backups (SPEC §9): what goes in, the checks before a restore, and a restore into a fresh app. */
@RunWith(RobolectricTestRunner::class)
class BackupTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private lateinit var db: RememberDatabase
    private lateinit var media: MediaFiles
    private lateinit var settings: AppSettings
    private lateinit var settingsBackup: SettingsBackup
    private lateinit var folders: BackupFolders
    private lateinit var writer: BackupWriter
    private val work get() = File(context.cacheDir, "test-check-${System.nanoTime()}")

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), RememberDatabase::class.java)

    private fun newSettings() = AppSettings(PreferenceDataStoreFactory.create { File(context.cacheDir, "settings-${System.nanoTime()}.preferences_pb") })

    @Before fun setUp() = runBlocking {
        db = testDatabase(starterContent = true)
        media = MediaFiles(context)
        media.directory.deleteRecursively()
        media.directory.mkdirs()
        settings = newSettings()
        settingsBackup = SettingsBackup(settings, AppLanguageManager(context))
        folders = BackupFolders(context)
        writer = BackupWriter(db, media, settingsBackup, TestClock, folders)

        // Studied cards with their history, a note's history, and pictures and a recording with their rows.
        val fixture = db.insertFixture()
        db.cardDao().update(db.cardDao().byId(fixture.cardId)!!.copy(state = CardState.Review, stability = 12.5, difficulty = 4.25, reps = 3, lastReview = TestNow))
        repeat(3) { i ->
            db.reviewLogDao().insert(ReviewLogEntity(cardId = fixture.cardId, rating = Rating.Good, reviewedAt = TestNow.plusSeconds(i * 60L), durationMs = 4200, stateBefore = CardState.New, stabilityAfter = 2.0, difficultyAfter = 5.0, scheduledDays = 1))
        }
        db.noteDao().insertVersion(NoteVersionEntity(noteId = fixture.noteId, fields = mapOf("Front" to "la pomme"), changedBy = ChangedBy.User, at = TestNow))
        for ((name, bytes) in mediaFiles) {
            File(media.directory, name).writeBytes(bytes)
            db.mediaDao().insert(MediaEntity(fileName = name, sha256 = name, mime = "image/webp", origin = MediaOrigin.Camera, createdAt = TestNow))
        }
        File(media.directory, "half-written.webp.tmp").writeText("not finished") // never part of a backup

        settings.setExamDate(LocalDate.parse("2027-06-15"))
        settings.markLessonInstalled("fr-g01:3")
        settings.setDayStartHour(3)
        settings.setLastBackupAt(Instant.parse("2026-01-01T00:00:00Z")) // this installation's own
    }

    @After fun tearDown() {
        db.close()
        context.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        context.getDatabasePath("restored.db").parentFile?.deleteRecursively()
    }

    private val mediaFiles = mapOf("img-photo.webp" to ByteArray(3000) { (it % 251).toByte() }, "rec-voice.m4a" to "voice".toByteArray(), "lesson-fr-v01-pain.png" to "png".toByteArray())

    /** What the daily job was told: on or off. */
    private val scheduled = mutableListOf<Boolean>()

    private fun automatic(clock: Clock = TestClock, writer: BackupWriter = this.writer) = AutomaticBackups(
        DatabaseGate(context, clock), { writer }, { RestoreFinisher(folders, db, media, settingsBackup) }, folders, settings, { scheduled += it }, clock,
    )

    private fun repository(automatic: AutomaticBackups = automatic()) =
        BackupRepository(context, writer, folders, RestoreFinisher(folders, db, media, settingsBackup), media, settings, automatic, TestClock)

    private fun sha256(bytes: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun backup(): Pair<File, BackupManifest> = runBlocking {
        val file = File(context.cacheDir, "backup-${System.nanoTime()}.zip")
        file to writer.write(file)
    }

    /** Every row of [table], to compare two databases. */
    private fun SupportSQLiteDatabase.rows(table: String): List<String> = query("SELECT * FROM $table ORDER BY id").use { cursor ->
        buildList {
            while (cursor.moveToNext()) add((0 until cursor.columnCount).joinToString("|") { "${cursor.getColumnName(it)}=${cursor.getString(it)}" })
        }
    }

    private val tables = listOf("deck_config", "deck", "note_type", "note", "note_version", "card", "review_log", "media")

    // ---------- writing

    @Test
    fun `a backup holds the database, every media file and the settings, with a manifest of sizes and checksums`() {
        val (file, manifest) = backup()
        assertEquals(BackupFormat.Format, manifest.format)
        assertEquals(RememberDatabase.Version, manifest.schemaVersion)
        assertEquals(Instant.parse("2026-03-10T10:00:00Z"), manifest.created)
        with(manifest.counts) {
            assertEquals(listOf(1, 1, 3, 1, 3, 3), listOf(notes, noteVersions, reviewLogs, cards, mediaRows, mediaFiles))
            assertEquals(3, presets) // the two starter presets and the fixture's
        }
        ZipFile(file).use { zip ->
            val names = zip.entries().toList().map { it.name }
            assertEquals(
                listOf(BackupFormat.ManifestPath, BackupFormat.SettingsPath, BackupFormat.DatabasePath, "media/img-photo.webp", "media/lesson-fr-v01-pain.png", "media/rec-voice.m4a"),
                names,
            )
            for (entry in manifest.files) {
                val bytes = zip.getInputStream(zip.getEntry(entry.path)).readBytes()
                assertEquals(entry.path, entry.size, bytes.size.toLong())
            }
            assertTrue(mediaFiles.getValue("img-photo.webp").contentEquals(zip.getInputStream(zip.getEntry("media/img-photo.webp")).readBytes()))
            val settingsJson = zip.getInputStream(zip.getEntry(BackupFormat.SettingsPath)).readBytes().decodeToString()
            assertTrue(settingsJson.contains("installed_lessons") && settingsJson.contains("fr-g01:3") && settingsJson.contains("2027-06-15"))
            assertFalse("this installation's own setting stays out", settingsJson.contains("last_backup_at"))
        }
        assertTrue(BackupVerifier.check(file, work) is BackupCheck.Valid)
        assertTrue("no temporary files are left", folders.work.listFiles().orEmpty().isEmpty())
    }

    // ---------- restoring into a fresh app

    @Test
    fun `a backup restores into a fresh app with the same rows, media and settings, and a report that everything arrived`() = runBlocking {
        val (file, manifest) = backup()
        val check = BackupVerifier.check(file, work) as BackupCheck.Valid

        // The app that receives it has other media, and its own settings.
        media.directory.listFiles()!!.forEach { it.delete() }
        File(media.directory, "other-app.webp").writeText("not in the backup")

        RestoreStager.stage(check, context.filesDir)
        assertTrue(File(context.filesDir, "${PendingRestore.PendingFolder}/${PendingRestore.ReadyMarker}").isFile)
        assertTrue(PendingRestore.applyIfReady(context, "restored.db"))
        assertFalse("applied once", PendingRestore.applyIfReady(context, "restored.db"))

        val restored = Room.databaseBuilder(context, RememberDatabase::class.java, "restored.db").allowMainThreadQueries().build()
        try {
            for (table in tables) assertEquals(table, db.openHelper.readableDatabase.rows(table), restored.openHelper.readableDatabase.rows(table))
            assertEquals(mediaFiles.keys, media.directory.list()!!.toSet())
            for ((name, bytes) in mediaFiles) assertTrue(name, bytes.contentEquals(File(media.directory, name).readBytes()))

            val freshSettings = newSettings()
            freshSettings.setLastBackupAt(Instant.parse("2026-12-05T08:00:00Z"))
            freshSettings.markLessonInstalled("fr-v01:3") // installed by the fresh app; the backup's list replaces it
            val finisher = RestoreFinisher(folders, restored, media, SettingsBackup(freshSettings, AppLanguageManager(context)))
            finisher.finishIfNeeded()
            val report = finisher.report.value!!
            assertTrue(report.complete)
            assertEquals(manifest.counts, report.arrived)
            assertEquals(LocalDate.parse("2027-06-15"), freshSettings.examDate.first())
            assertEquals(setOf("fr-g01:3"), freshSettings.installedLessons.first())
            assertEquals(3, freshSettings.dayStartHour.first())
            assertEquals(Instant.parse("2026-12-05T08:00:00Z"), freshSettings.lastBackupAt.first())
            assertFalse(File(context.filesDir, PendingRestore.DoneFolder).exists())

            // The report stays until I close it.
            val again = RestoreFinisher(folders, restored, media, SettingsBackup(freshSettings, AppLanguageManager(context)))
            again.finishIfNeeded()
            assertEquals(report, again.report.value)
            again.dismiss()
            assertNull(again.report.value)
        } finally {
            restored.close()
        }
    }

    @Test
    fun `a restore that was interrupted finishes at the next start, and one that was never ready changes nothing`() {
        val (file, _) = backup()
        val check = BackupVerifier.check(file, work) as BackupCheck.Valid

        // Unpacking stopped before the end: no marker, so the next start throws it away and leaves the data alone.
        File(context.filesDir, "${PendingRestore.PendingFolder}/media").mkdirs()
        File(context.filesDir, "${PendingRestore.PendingFolder}/settings.json").writeText("{}")
        val before = media.directory.list()!!.toSet()
        assertFalse(PendingRestore.applyIfReady(context, "restored.db"))
        assertFalse(File(context.filesDir, PendingRestore.PendingFolder).exists())
        assertEquals(before, media.directory.list()!!.toSet())
        assertFalse(context.getDatabasePath("restored.db").exists())

        // Putting it in place stopped after the database: the next start does the rest.
        RestoreStager.stage(check, context.filesDir)
        val pending = File(context.filesDir, PendingRestore.PendingFolder)
        val database = context.getDatabasePath("restored.db").apply { parentFile!!.mkdirs() }
        File(pending, "database/remember.db").renameTo(database)
        File(media.directory, "left-over.webp").writeText("x")
        assertTrue(PendingRestore.applyIfReady(context, "restored.db"))
        assertEquals(mediaFiles.keys, media.directory.list()!!.toSet())
        assertTrue(database.isFile)
        assertTrue(File(context.filesDir, "${PendingRestore.DoneFolder}/manifest.json").isFile)
    }

    @Test
    fun `the gate puts a waiting restore in place before the database opens`() {
        val (file, _) = backup()
        RestoreStager.stage(BackupVerifier.check(file, work) as BackupCheck.Valid, context.filesDir)
        val gate = DatabaseGate(context, TestClock)
        assertEquals(DatabaseStartup.Ready, gate.prepare(databaseName = "restored.db"))
        assertTrue(context.getDatabasePath("restored.db").isFile)
        assertFalse(File(context.filesDir, PendingRestore.PendingFolder).exists())
    }

    // ---------- the checks before a restore

    /** Copies the backup and changes it on the way: [change] returns the new content of an entry (null drops it). */
    private fun changed(file: File, extra: Map<String, ByteArray> = emptyMap(), change: (String, ByteArray) -> ByteArray? = { _, b -> b }): File {
        val target = File(context.cacheDir, "changed-${System.nanoTime()}.zip")
        ZipFile(file).use { zip ->
            ZipOutputStream(target.outputStream()).use { out ->
                for (entry in zip.entries()) {
                    val bytes = change(entry.name, zip.getInputStream(entry).readBytes()) ?: continue
                    out.putNextEntry(ZipEntry(entry.name)); out.write(bytes); out.closeEntry()
                }
                for ((name, bytes) in extra) { out.putNextEntry(ZipEntry(name)); out.write(bytes); out.closeEntry() }
            }
        }
        return target
    }

    private fun manifestChanged(file: File, edit: (BackupManifest) -> BackupManifest) = changed(file) { name, bytes ->
        if (name != BackupFormat.ManifestPath) bytes
        else BackupFormat.json.encodeToString(BackupManifest.serializer(), edit(BackupFormat.json.decodeFromString(BackupManifest.serializer(), bytes.decodeToString()))).toByteArray()
    }

    private fun problem(file: File): BackupProblem? = (BackupVerifier.check(file, work) as? BackupCheck.Invalid)?.problem

    @Test
    fun `a file that is not complete, not intact or not a backup is refused before anything changes`() {
        val (file, manifest) = backup()
        assertEquals(BackupProblem.NotABackup, problem(File(context.cacheDir, "text.zip").apply { writeText("hello") }))
        assertEquals(BackupProblem.NotABackup, problem(changed(file) { name, bytes -> bytes.takeIf { name != BackupFormat.ManifestPath } }))
        assertEquals(BackupProblem.NotABackup, problem(manifestChanged(file) { it.copy(format = "something-else") }))
        assertEquals(BackupProblem.TooNew(RememberDatabase.Version + 1), problem(manifestChanged(file) { it.copy(schemaVersion = RememberDatabase.Version + 1) }))
        assertEquals(BackupProblem.TooNew(manifest.schemaVersion), problem(manifestChanged(file) { it.copy(formatVersion = BackupFormat.NewestFormatVersion + 1) }))

        // A picture changed after the backup was made, or is missing.
        assertEquals(BackupProblem.Damaged("media/img-photo.webp"), problem(changed(file) { name, bytes -> if (name == "media/img-photo.webp") bytes.copyOf().also { it[10] = 99 } else bytes }))
        assertEquals(BackupProblem.Missing("media/rec-voice.m4a"), problem(changed(file) { name, bytes -> bytes.takeIf { name != "media/rec-voice.m4a" } }))
        // Files that are not on the list, or would land outside the media folder.
        assertEquals(BackupProblem.Unexpected("media/extra.png"), problem(changed(file, extra = mapOf("media/extra.png" to "x".toByteArray()))))
        assertEquals(BackupProblem.Unexpected("../outside.txt"), problem(changed(file, extra = mapOf("../outside.txt" to "x".toByteArray()))))
        val escaping = manifestChanged(file) { it.copy(files = it.files + it.files.last().copy(path = "media/../../evil")) }
        assertEquals(BackupProblem.Unexpected("media/../../evil"), problem(escaping))
    }

    @Test
    fun `a backup whose database is damaged or holds other numbers than its manifest is refused`() {
        val (file, manifest) = backup()
        val garbage = ByteArray(8192) { 7 }
        val damaged = changed(file) { name, bytes -> if (name == BackupFormat.DatabasePath) garbage else bytes }
        val relisted = manifestChanged(damaged) { m ->
            m.copy(files = m.files.map { if (it.path == BackupFormat.DatabasePath) it.copy(size = garbage.size.toLong(), sha256 = java.security.MessageDigest.getInstance("SHA-256").digest(garbage).joinToString("") { b -> "%02x".format(b) }) else it })
        }
        assertEquals(BackupProblem.DatabaseDamaged, problem(relisted))

        val counts = manifest.counts.copy(reviewLogs = manifest.counts.reviewLogs + 1)
        assertEquals(BackupProblem.CountsDiffer(counts, manifest.counts), problem(manifestChanged(file) { it.copy(counts = counts) }))
    }

    // ---------- the app's safety backups

    @Test
    fun `a restore makes a safety backup first, three are kept, and an old one can itself be restored`() = runBlocking {
        val repository = repository()
        val (file, _) = backup()
        val check = BackupVerifier.check(file, work) as BackupCheck.Valid

        val first = repository.stageRestore(check)
        assertTrue(first.name.startsWith("remember-before-restore-"))
        assertTrue(BackupVerifier.check(first, work) is BackupCheck.Valid)
        assertTrue(File(context.filesDir, "${PendingRestore.PendingFolder}/${PendingRestore.ReadyMarker}").isFile)

        // More restores: each makes a safety backup (named by the time), the oldest go.
        val oldest = File(folders.safety, "remember-before-restore-20260101-000000.zip").also { first.copyTo(it) }
        val saved = repository.safetyBackups()
        assertEquals(setOf(first, oldest), saved.map { it.file }.toSet())
        assertEquals(listOf(1, 1), saved.map { it.counts?.notes })

        // Restoring the oldest one keeps it until it is unpacked, even though it is beyond the three kept.
        File(folders.safety, "remember-before-restore-20260201-000000.zip").also { first.copyTo(it) }
        File(folders.safety, "remember-before-restore-20260301-000000.zip").also { first.copyTo(it) }
        val restoringOldest = repository.check(saved.single { it.file == oldest }) as BackupCheck.Valid
        repository.stageRestore(restoringOldest)
        assertTrue(File(context.filesDir, "${PendingRestore.PendingFolder}/${PendingRestore.ReadyMarker}").isFile)
        assertEquals(3, folders.safety.listFiles()!!.size)
        assertFalse(oldest.exists())
    }

    @Test
    fun `back up now writes the file I chose and reads it back`() = runBlocking {
        val repository = repository()
        val chosen = File(context.cacheDir, "chosen-place/remember-backup.zip").apply { parentFile!!.mkdirs(); writeText("an older file in that place") }
        val manifest = repository.backUpTo(Uri.fromFile(chosen))
        val check = BackupVerifier.check(chosen, work) as BackupCheck.Valid
        assertEquals(manifest, check.manifest)
        assertEquals(TestNow, settings.lastBackupAt.first())
        assertEquals("remember-backup-20260310-1000.zip", BackupFormat.fileName(TestNow, java.time.ZoneOffset.UTC))
    }

    // ---------- older backups and the settings file

    /**
     * A backup file as an older app made it: a database of [version] filled by [fill], with the settings and a manifest.
     * Returns the file.
     */
    private fun olderBackup(version: Int, fill: (SupportSQLiteDatabase) -> Unit): File {
        val name = "old-v$version.db"
        val old = helper.createDatabase(name, version).use { db ->
            fill(db)
            context.getDatabasePath(name)
        }
        val settingsBytes = """{"appLanguage": "en", "settings": [{"key": "day_start_hour", "type": "int", "value": "5"}]}""".toByteArray()
        val counts = BackupDatabase.inspect(old)!!.counts
        val file = File(context.cacheDir, "old-backup-v$version.zip")
        fun entry(path: String, bytes: ByteArray) = BackupFile(path, bytes.size.toLong(), sha256(bytes))
        val database = old.readBytes()
        val manifest = BackupManifest(createdAt = "2026-12-01T22:00:00Z", appVersion = "0.1.0-dev", schemaVersion = version, counts = counts, files = listOf(entry(BackupFormat.SettingsPath, settingsBytes), entry(BackupFormat.DatabasePath, database)))
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((path, bytes) in listOf(BackupFormat.ManifestPath to BackupFormat.json.encodeToString(BackupManifest.serializer(), manifest).toByteArray(), BackupFormat.SettingsPath to settingsBytes, BackupFormat.DatabasePath to database)) {
                zip.putNextEntry(ZipEntry(path)); zip.write(bytes); zip.closeEntry()
            }
        }
        return file
    }

    /** Checks and stages [file], lets the gate put it in place under [databaseName] and opens the result with Room. */
    private fun restoreOlder(file: File, fromVersion: Int, databaseName: String): RememberDatabase {
        val check = BackupVerifier.check(file, work) as BackupCheck.Valid
        assertEquals(fromVersion, check.manifest.schemaVersion)
        RestoreStager.stage(check, context.filesDir)
        // The gate puts it in place, then sees an older database and makes its usual safety copy before Room upgrades it.
        assertEquals(DatabaseStartup.Ready, DatabaseGate(context, TestClock).prepare(databaseName = databaseName))
        assertTrue(File(context.filesDir, "safety").listFiles()!!.single().name.startsWith("remember-v$fromVersion-before-v${RememberDatabase.Version}"))
        return Room.databaseBuilder(context, RememberDatabase::class.java, databaseName).addMigrations(*Migrations.All).allowMainThreadQueries().build()
    }

    private fun SupportSQLiteDatabase.onePreset() {
        execSQL(
            "INSERT INTO deck_config (id, name, newPerDay, reviewsPerDay, desiredRetention, learningSteps, relearningSteps, maxIntervalDays, fuzz, burySiblings, leechThreshold, leechSuspend, newCardOrder) " +
                "VALUES (1, 'Français', 15, 200, 0.9, '[60,600]', '[600]', 36500, 1, 1, 8, 0, 'added')",
        )
        execSQL("INSERT INTO deck (id, name, language, configId, description, createdAt) VALUES (1, 'Français', 'fr', 1, '', 1790000000000)")
    }

    @Test
    fun `a backup made with an older database version restores and is brought up to date`() {
        // A version 2 database as the dev app had it, with one preset (before "mix new cards from sub-decks").
        val file = olderBackup(2) { it.onePreset() }
        val restored = restoreOlder(file, fromVersion = 2, databaseName = "restored-old.db")
        try {
            val preset = runBlocking { restored.deckConfigDao().all() }.single()
            assertEquals("Français" to true, preset.name to preset.mixSubDecks)
            assertEquals(RememberDatabase.Version, restored.openHelper.readableDatabase.version)
            assertEquals(emptyList<String>(), media.directory.list()!!.toList()) // a backup without media leaves none
        } finally {
            restored.close()
        }
    }

    @Test
    fun `a version 3 backup with my study restores into version 4 with everything kept and the AI tables empty`() {
        // Version 3 is what the real app had before Phase 3: a studied note with its history and an answer.
        val file = olderBackup(3) { db ->
            db.onePreset()
            db.execSQL(
                "INSERT INTO note_type (id, name, kind, fields, templates, css, builtInKey, builtInVersion) VALUES (1, 'Basic', 'standard', ?, ?, '', 'basic', 1)",
                arrayOf<Any>("""[{"name":"Front"},{"name":"Back"}]""", """[{"ord":0,"name":"Front → Back","front":"{{Front}}","back":"{{Back}}","enabled":true}]"""),
            )
            db.execSQL("INSERT INTO note (id, guid, noteTypeId, fieldsJson, tags, source, createdAt, updatedAt) VALUES (1, 'g1', 1, '{\"Front\":\"le livre\",\"Back\":\"the book\"}', '', 'manual', 1790000000000, 1790000000000)")
            db.execSQL("INSERT INTO note_version (noteId, fieldsJson, changedBy, at) VALUES (1, '{\"Front\":\"le livre\",\"Back\":\"the book\"}', 'user', 1790000000000)")
            db.execSQL("INSERT INTO card (id, noteId, ord, deckId, state, step, due, stability, difficulty, lastReview, reps, lapses, suspended, flag) VALUES (1, 1, 0, 1, 2, NULL, 1790086400000, 3.5, 5.0, 1790000000000, 1, 0, 0, 0)")
            db.execSQL("INSERT INTO review_log (cardId, rating, reviewedAt, durationMs, stateBefore, stabilityAfter, difficultyAfter, scheduledDays) VALUES (1, 3, 1790000000000, 3000, 0, 3.5, 5.0, 1)")
        }
        val restored = restoreOlder(file, fromVersion = 3, databaseName = "restored-v3.db")
        try {
            assertEquals(RememberDatabase.Version, restored.openHelper.readableDatabase.version)
            val note = runBlocking { restored.noteDao().byId(1) }!!
            assertEquals(mapOf("Front" to "le livre", "Back" to "the book"), note.fields)
            val version = runBlocking { restored.noteDao().versionsOf(1) }.single()
            assertEquals(ChangedBy.User to null, version.changedBy to version.aiModel)
            assertEquals(1, runBlocking { restored.reviewLogDao().count() })
            assertEquals(3.5, runBlocking { restored.cardDao().byId(1) }!!.stability!!, 0.0)
            // The AI tables are there and empty, and they work.
            assertEquals(emptyList<Any>(), runBlocking { restored.usageDao().since(Instant.EPOCH) })
            assertEquals(null, runBlocking { restored.promptOverrideDao().byName("ask_ai") })
        } finally {
            restored.close()
        }
    }

    @Test
    fun `settings come back with their types, and settings that are not in the backup go back to their defaults`() = runBlocking {
        val exported = settingsBackup.export()
        val fresh = newSettings()
        fresh.setTheme(ThemeChoice.Dark) // set in the receiving app, not in the backup
        SettingsBackup(fresh, AppLanguageManager(context)).import(exported)
        assertEquals(ThemeChoice.System, fresh.theme.first())
        assertEquals(3, fresh.dayStartHour.first())
        assertEquals(setOf("fr-g01:3"), fresh.installedLessons.first())
        assertEquals(LocalDate.parse("2027-06-15"), fresh.examDate.first())
        assertNull(fresh.lastBackupAt.first())
        assertEquals(settings.backupValues(), fresh.backupValues())

        // A value of a type the settings never use is skipped; a file that is not a settings file is refused.
        val odd = """{"settings": [{"key": "theme", "type": "colour", "value": "blue"}, {"key": "goal_minutes", "type": "int", "value": "20"}]}"""
        SettingsBackup(fresh, AppLanguageManager(context)).import(odd.toByteArray())
        assertEquals(mapOf<String, Any>("goal_minutes" to 20), fresh.backupValues())
        assertNull(SettingsBackup.parse("not json".toByteArray()))
    }

    // ---------- daily backups: media kept apart, once each

    @Test
    fun `a daily backup keeps its media apart, once each by SHA-256, and restores like a complete one`() {
        val store = BackupMediaStore(File(context.filesDir, "store"))
        val file = File(context.cacheDir, "daily-${System.nanoTime()}.zip")
        val manifest = runBlocking { writer.write(file, store) }

        assertEquals(BackupFormat.SeparateMediaFormatVersion, manifest.formatVersion)
        assertEquals(listOf(BackupFormat.SettingsPath, BackupFormat.DatabasePath), manifest.files.map { it.path })
        assertEquals(listOf("media/img-photo.webp", "media/lesson-fr-v01-pain.png", "media/rec-voice.m4a"), manifest.separateMedia.map { it.path })
        assertEquals(3, manifest.counts.mediaFiles)
        ZipFile(file).use { zip -> assertEquals(listOf(BackupFormat.ManifestPath, BackupFormat.SettingsPath, BackupFormat.DatabasePath), zip.entries().toList().map { it.name }) }
        for ((name, bytes) in mediaFiles) assertTrue(name, bytes.contentEquals(store.file(sha256(bytes)).readBytes()))

        // A second backup adds nothing to the store: the same pictures are there already.
        val before = store.folder.listFiles()!!.associate { it.name to it.lastModified() }
        runBlocking { writer.write(File(context.cacheDir, "daily-2.zip"), store) }
        assertEquals(before, store.folder.listFiles()!!.associate { it.name to it.lastModified() })

        // Checked with the store, it is valid; without it, its media are missing.
        val check = BackupVerifier.check(file, work, store) as BackupCheck.Valid
        assertEquals(BackupProblem.Missing("media/img-photo.webp"), problem(file))

        // Restored: the media come from the store, whatever the media folder holds by then.
        media.directory.listFiles()!!.forEach { it.delete() }
        RestoreStager.stage(check, context.filesDir, store)
        assertTrue(PendingRestore.applyIfReady(context, "restored.db"))
        assertEquals(mediaFiles.keys, media.directory.list()!!.toSet())
        for ((name, bytes) in mediaFiles) assertTrue(name, bytes.contentEquals(File(media.directory, name).readBytes()))
        val restored = Room.databaseBuilder(context, RememberDatabase::class.java, "restored.db").allowMainThreadQueries().build()
        try {
            for (table in tables) assertEquals(table, db.openHelper.readableDatabase.rows(table), restored.openHelper.readableDatabase.rows(table))
        } finally {
            restored.close()
        }
    }

    @Test
    fun `a daily backup whose media changed or went missing in the store is refused`() {
        val store = BackupMediaStore(File(context.filesDir, "store"))
        val file = File(context.cacheDir, "daily-${System.nanoTime()}.zip")
        runBlocking { writer.write(file, store) }
        val photo = store.file(sha256(mediaFiles.getValue("img-photo.webp")))

        photo.writeBytes(photo.readBytes().also { it[10] = 99 })
        assertEquals(BackupProblem.Damaged("media/img-photo.webp"), (BackupVerifier.check(file, work, store) as BackupCheck.Invalid).problem)
        photo.delete()
        assertEquals(BackupProblem.Missing("media/img-photo.webp"), (BackupVerifier.check(file, work, store) as BackupCheck.Invalid).problem)

        // Media kept apart in a backup of the first format, or named twice: not a backup this app made.
        val (complete, _) = backup()
        val apart = BackupFile("media/elsewhere.webp", 3, sha256("abc".toByteArray()))
        assertEquals(BackupProblem.NotABackup, problem(manifestChanged(complete) { it.copy(separateMedia = listOf(apart)) }))
        assertEquals(BackupProblem.NotABackup, problem(manifestChanged(complete) { it.copy(formatVersion = 2, separateMedia = listOf(apart, apart)) }))
        assertEquals(BackupProblem.Unexpected("media/../evil"), problem(manifestChanged(complete) { it.copy(formatVersion = 2, separateMedia = listOf(apart.copy(path = "media/../evil"))) }))
    }

    // ---------- daily backups: the job

    /** A clock the test moves by hand. */
    private class MovingClock(var now: Instant) : Clock() {
        override fun instant(): Instant = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?): Clock = this
    }

    @Test
    fun `the daily job makes a backup when none is younger than 20 hours, and none while they are off`() = runBlocking {
        val clock = MovingClock(Instant.parse("2026-12-05T18:00:00Z"))
        val automatic = automatic(clock, BackupWriter(db, media, settingsBackup, clock, folders))

        val first = automatic.runIfDue() as DailyBackupResult.Made
        assertEquals("remember-daily-" + java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneId.systemDefault()).format(clock.now) + ".zip", first.file.name)
        assertEquals(first.file.parentFile, folders.daily)
        clock.now = clock.now.plus(Duration.ofHours(19))
        assertEquals(DailyBackupResult.NotDue, automatic.runIfDue())
        clock.now = clock.now.plus(Duration.ofHours(1))
        assertTrue(automatic.runIfDue() is DailyBackupResult.Made)
        assertEquals(2, automatic.list().size)
        assertEquals(listOf(clock.now, clock.now.minus(Duration.ofHours(20))), automatic.list().map { it.madeAt })

        automatic.setEnabled(false)
        assertEquals(listOf(false), scheduled)
        clock.now = clock.now.plus(Duration.ofDays(2))
        assertEquals(DailyBackupResult.Off, automatic.runIfDue())
        automatic.setEnabled(true)
        automatic.ensureScheduled()
        assertEquals(listOf(false, true, true), scheduled)
        assertTrue(automatic.runIfDue() is DailyBackupResult.Made)
    }

    @Test
    fun `daily backups are thinned out to 7 daily, 4 weekly and 6 monthly, and the store keeps only what they need`() = runBlocking {
        val clock = MovingClock(Instant.parse("2026-09-01T18:00:00Z"))
        val automatic = automatic(clock, BackupWriter(db, media, settingsBackup, clock, folders))
        val made = mutableListOf<Instant>()
        val photo = File(media.directory, "img-photo.webp")
        val photoHash = sha256(mediaFiles.getValue("img-photo.webp"))
        var photoGone = Instant.MAX
        repeat(100) { day ->
            // On day 10 the photo leaves the media folder (a cleanup): the backups that hold it keep it in the store.
            if (day == 10) photo.delete().also { photoGone = clock.now }
            assertTrue(automatic.runIfDue() is DailyBackupResult.Made)
            made += clock.now
            val kept = BackupRetention.keep(made, { it }, ZoneId.systemDefault())
            assertEquals("day $day", kept.sortedDescending(), automatic.list().map { it.madeAt })
            // The photo stays in the store exactly as long as a kept backup needs it.
            assertEquals("day $day", kept.any { it < photoGone }, store(automatic).file(photoHash).isFile)
            clock.now = clock.now.plus(Duration.ofDays(1))
        }
        assertTrue(automatic.list().size in 11..17)

        // Every kept backup can still be checked and restored, the oldest included.
        val oldest = automatic.list().last()
        assertTrue(repository(automatic).check(oldest) is BackupCheck.Valid)
    }

    private fun store(automatic: AutomaticBackups) = automatic.store

    @Test
    fun `a daily backup that fails is remembered until one succeeds`() = runBlocking {
        val clock = MovingClock(Instant.parse("2026-12-05T18:00:00Z"))
        val automatic = automatic(clock, BackupWriter(db, media, settingsBackup, clock, folders))
        // The folder for the daily backups can't be made: a file is in its way.
        folders.daily.parentFile!!.mkdirs()
        folders.daily.writeText("in the way")
        val failed = automatic.runIfDue() as DailyBackupResult.Failed
        assertEquals(clock.now, settings.automaticBackupFailure.first()!!.at)
        assertEquals(failed.detail, settings.automaticBackupFailure.first()!!.detail)
        assertFalse("not in a backup", settingsBackup.export().decodeToString().contains("automatic_backup_fail"))

        folders.daily.delete()
        assertTrue(automatic.runIfDue() is DailyBackupResult.Made)
        assertNull(settings.automaticBackupFailure.first())
    }

    @Test
    fun `a daily backup restores through the screen's repository, with a safety backup first`() = runBlocking {
        val automatic = automatic()
        val made = automatic.backUpNow() as DailyBackupResult.Made
        val repository = repository(automatic)
        val check = repository.check(automatic.list().single()) as BackupCheck.Valid
        assertEquals(made.manifest, check.manifest)
        val safety = repository.stageRestore(check)
        assertTrue("the safety backup is a complete one", (BackupVerifier.check(safety, work) as BackupCheck.Valid).manifest.separateMedia.isEmpty())
        val staged = File(context.filesDir, PendingRestore.PendingFolder)
        assertEquals(mediaFiles.keys, File(staged, "media").list()!!.toSet())
        assertTrue(File(staged, PendingRestore.ReadyMarker).isFile)
    }
}
