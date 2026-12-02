package io.github.hamidbahreini.remember.data

import android.database.sqlite.SQLiteDatabase
import io.github.hamidbahreini.remember.data.db.DatabaseGate
import io.github.hamidbahreini.remember.data.db.DatabaseStartup
import io.github.hamidbahreini.remember.data.db.PreMigrationBackup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
class PreMigrationBackupTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val now = Instant.parse("2026-03-10T10:00:00Z")

    /** Creates a real database file with [version] and one row, as an older app version would leave it. */
    private fun oldDatabase(name: String, version: Int): File {
        val file = context.getDatabasePath(name)
        file.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE card (id INTEGER PRIMARY KEY, word TEXT)")
            db.execSQL("INSERT INTO card (word) VALUES ('la pomme')")
            db.version = version
        }
        return file
    }

    @Test
    fun `the schema version is read from the file`() {
        assertEquals(7, PreMigrationBackup.schemaVersionOf(oldDatabase("v7.db", 7)))
        assertNull(PreMigrationBackup.schemaVersionOf(File(context.filesDir, "missing.db")))
        val notADatabase = File(context.filesDir, "text.db").apply { writeText("x".repeat(500)) }
        assertNull(PreMigrationBackup.schemaVersionOf(notADatabase))
    }

    @Test
    fun `a newer version still in the wal file counts, so an upgraded database is not copied again`() {
        val file = context.getDatabasePath("wal.db").apply { parentFile!!.mkdirs() }
        // An app that is stopped without closing its database leaves its last changes in "-wal".
        val app = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            app.enableWriteAheadLogging()
            app.execSQL("CREATE TABLE card (id INTEGER PRIMARY KEY, word TEXT)")
            app.version = 1
            app.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() } // version 1 is in the main file
            app.version = 2 // only in -wal, like an upgrade that SQLite has not written back yet
            app.execSQL("INSERT INTO card (word) VALUES ('la pomme')")
            assertEquals("the main file still says 1", 1, PreMigrationBackup.headerVersionOf(file))
            assertTrue(File(file.path + "-wal").length() > 0)

            assertEquals(2, PreMigrationBackup.schemaVersionOf(file))
            assertNull(PreMigrationBackup.copyIfUpgradeNeeded(context, "wal.db", codeVersion = 2, now = now))
            assertNull(File(context.filesDir, "safety").listFiles()?.firstOrNull())

            // The next upgrade is copied, with its -wal file, so the copy holds the newest data.
            val folder = PreMigrationBackup.copyIfUpgradeNeeded(context, "wal.db", codeVersion = 3, now = now)!!
            assertEquals("remember-v2-before-v3-20260310-100000", folder.name)
            assertTrue(File(folder, "wal.db-wal").isFile)
            SQLiteDatabase.openDatabase(File(folder, "wal.db").path, null, SQLiteDatabase.OPEN_READONLY).use { copy ->
                assertEquals(2, copy.version)
                copy.rawQuery("SELECT word FROM card", null).use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals("la pomme", cursor.getString(0))
                }
            }
            // Reading the version changed nothing: the app's own connection goes on as before.
            app.execSQL("INSERT INTO card (word) VALUES ('le pain')")
            assertEquals(2, app.version)
        } finally {
            app.close()
        }
    }

    @Test
    fun `an older database is copied before it is upgraded, and the copy can be opened`() {
        val original = oldDatabase("old.db", version = 1)

        val folder = PreMigrationBackup.copyIfUpgradeNeeded(context, "old.db", codeVersion = 2, now = now)

        assertNotNull(folder)
        assertEquals(File(context.filesDir, "safety/remember-v1-before-v2-20260310-100000"), folder)
        val copy = File(folder, "old.db")
        assertEquals(original.length(), copy.length())
        SQLiteDatabase.openDatabase(copy.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            assertEquals(1, db.version)
            db.rawQuery("SELECT word FROM card", null).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("la pomme", cursor.getString(0))
            }
        }
    }

    @Test
    fun `no copy is made when there is nothing to upgrade`() {
        oldDatabase("same.db", version = 2)
        assertNull(PreMigrationBackup.copyIfUpgradeNeeded(context, "same.db", codeVersion = 2, now = now))
        assertNull(PreMigrationBackup.copyIfUpgradeNeeded(context, "same.db", codeVersion = 1, now = now))
        assertNull(PreMigrationBackup.copyIfUpgradeNeeded(context, "not-there.db", codeVersion = 2, now = now))
    }

    @Test
    fun `when the copy cannot be made, the gate reports it and the database stays closed`() {
        val original = oldDatabase("blocked.db", version = 1)
        val sizeBefore = original.length()
        // A plain file where the safety folder should be makes the copy fail, like a full or broken storage would.
        File(context.filesDir, "safety").writeText("in the way")
        val gate = DatabaseGate(context, TestClock)

        val state = gate.prepare(databaseName = "blocked.db", codeVersion = 2)

        assertTrue(state is DatabaseStartup.SafetyCopyFailed)
        state as DatabaseStartup.SafetyCopyFailed
        assertEquals(sizeBefore, state.neededBytes)
        assertTrue(state.detail.isNotBlank())
        assertEquals(sizeBefore, original.length()) // the old database is untouched
        assertEquals(1, PreMigrationBackup.schemaVersionOf(original))

        // After the cause is removed, trying again works.
        File(context.filesDir, "safety").delete()
        assertEquals(DatabaseStartup.Ready, gate.prepare(databaseName = "blocked.db", codeVersion = 2))
        assertTrue(File(context.filesDir, "safety").listFiles()!!.single().resolve("blocked.db").isFile)
    }

    @Test
    fun `the gate is ready at once when there is no older database`() {
        val gate = DatabaseGate(context, TestClock)
        assertEquals(DatabaseStartup.Ready, gate.prepare())
        gate.requireReady()
    }

    @Test
    fun `only the three newest safety copies are kept`() {
        oldDatabase("many.db", version = 1)
        val folders = (0L..4L).map { i ->
            PreMigrationBackup.copyIfUpgradeNeeded(context, "many.db", codeVersion = 2, now = now.plusSeconds(i))!!
                .also { it.setLastModified(1_000_000_000_000 + i * 1000) }
        }
        // The newest copy is always kept, even while the older ones are removed.
        PreMigrationBackup.copyIfUpgradeNeeded(context, "many.db", codeVersion = 2, now = now.plusSeconds(10))
        val kept = File(context.filesDir, "safety").listFiles()!!.map { it.name }.toSet()
        assertEquals(3, kept.size)
        assertTrue("remember-v1-before-v2-20260310-100010" in kept)
        assertTrue(folders.take(3).none { it.name in kept })
    }
}
