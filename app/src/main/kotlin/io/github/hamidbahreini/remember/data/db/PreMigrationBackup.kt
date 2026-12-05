package io.github.hamidbahreini.remember.data.db

import android.annotation.SuppressLint
import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.os.storage.StorageManager
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Copies the database files to `files/safety/` before an app update changes the database schema.
 *
 * This is the safety net of CLAUDE.md rule 1 ("the app makes an automatic backup before a migration runs").
 * It runs before Room opens the database, so the copy is the untouched old database.
 */
/**
 * The safety copy could not be made, so the database must not be opened.
 *
 * @property neededBytes the size of the database files
 * @property freeBytes the free space in the app's storage when the copy was tried
 */
class SafetyCopyFailedException(val neededBytes: Long, val freeBytes: Long, cause: Throwable? = null) :
    IOException("The safety copy of the database could not be made (needs $neededBytes bytes, $freeBytes free)", cause)

object PreMigrationBackup {
    private const val FolderName = "safety"
    private const val CopiesToKeep = 3
    private val Stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC)

    // Besides the main file, SQLite keeps recent changes in "-wal" and its index in "-shm".
    private val Suffixes = listOf("", "-wal", "-shm", "-journal")

    /**
     * Makes a safety copy if the database file on disk has an older schema version than the code.
     * Returns the folder of the copy, or null if no copy was needed.
     *
     * @throws SafetyCopyFailedException if the copy can't be made. The caller must then not open the database.
     */
    fun copyIfUpgradeNeeded(context: Context, databaseName: String, codeVersion: Int, now: Instant): File? {
        val database = context.getDatabasePath(databaseName)
        val diskVersion = schemaVersionOf(database) ?: return null
        // 0 means the file exists but has no schema yet; there is nothing to save.
        if (diskVersion == 0 || diskVersion >= codeVersion) return null

        val sources = Suffixes.map { File(database.path + it) }.filter { it.exists() }
        val neededBytes = sources.sumOf { it.length() }

        val folder = File(File(context.filesDir, FolderName), "remember-v$diskVersion-before-v$codeVersion-${Stamp.format(now)}")
        try {
            if (!folder.mkdirs() && !folder.isDirectory) throw IOException("Can't create the safety folder $folder")
            for (source in sources) {
                val target = File(folder, source.name)
                source.copyTo(target, overwrite = true)
                if (target.length() != source.length()) throw IOException("The safety copy of ${source.name} is incomplete")
            }
        } catch (e: IOException) {
            folder.deleteRecursively() // don't leave half a copy behind
            throw SafetyCopyFailedException(neededBytes, freeBytes(context), e)
        }
        deleteOldCopies(folder.parentFile!!)
        return folder
    }

    /**
     * The schema version SQLite sees in [database], or null if there is no database file.
     *
     * The header of the main file is not enough: SQLite keeps recent changes, a new version number among them, in
     * the "-wal" file until it writes them back, and on a phone that can take long because the app is usually
     * stopped without closing its database. A stale header made a database that was already upgraded look old, so
     * every start made another copy and pushed the real one out (found on 2026-12-01). So the version is asked from
     * SQLite itself, as Room asks it, over a read-only connection that changes nothing. Only if SQLite can't open
     * the file is the header used.
     */
    fun schemaVersionOf(database: File): Int? {
        val header = headerVersionOf(database) ?: return null
        return try {
            SQLiteDatabase.openDatabase(database.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS, KeepTheFile)
                .use { it.version }
        } catch (e: SQLiteException) {
            header
        }
    }

    /**
     * Android's default handler deletes a database file it finds damaged. Reading must never do that to my data:
     * a damaged file is left as it is.
     */
    internal val KeepTheFile = DatabaseErrorHandler { }

    /**
     * The schema version in the header of the main file, read without opening it as a database: SQLite stores it
     * as a 4-byte number at position 60. Null if the file is not a database. It can be older than the real version
     * (see [schemaVersionOf]).
     */
    internal fun headerVersionOf(database: File): Int? {
        if (!database.isFile || database.length() < 100) return null
        RandomAccessFile(database, "r").use { file ->
            val magic = ByteArray(16)
            file.readFully(magic)
            if (!magic.contentEquals("SQLite format 3\u0000".toByteArray(Charsets.US_ASCII))) return null
            file.seek(60)
            return file.readInt()
        }
    }

    /**
     * Free space for the app's files, counting cache that Android can clear on its own.
     * Shown when a safety copy fails, and checked before a restore. Finding it must never fail itself.
     */
    @SuppressLint("UsableSpace") // the plain file-system number is the fallback
    internal fun freeBytes(context: Context): Long =
        try {
            val storage = context.getSystemService(StorageManager::class.java)
            storage.getAllocatableBytes(storage.getUuidForPath(context.filesDir))
        } catch (e: Exception) {
            context.filesDir.usableSpace
        }

    private fun deleteOldCopies(safetyFolder: File) {
        safetyFolder.listFiles { file -> file.isDirectory }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(CopiesToKeep)
            ?.forEach { it.deleteRecursively() }
    }
}
