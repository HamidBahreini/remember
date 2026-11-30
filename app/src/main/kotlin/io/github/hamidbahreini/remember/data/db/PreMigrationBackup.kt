package io.github.hamidbahreini.remember.data.db

import android.annotation.SuppressLint
import android.content.Context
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
     * Reads the schema version from the file itself, without opening it as a database.
     * SQLite stores it as a 4-byte number at position 60 of the file. Returns null if there is no database file.
     */
    fun schemaVersionOf(database: File): Int? {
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
     * This number is only shown in an error message, so finding it must never fail itself.
     */
    @SuppressLint("UsableSpace") // the plain file-system number is the fallback
    private fun freeBytes(context: Context): Long =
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
