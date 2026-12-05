package io.github.hamidbahreini.remember.data.db

import android.content.Context
import io.github.hamidbahreini.remember.media.MediaFiles
import java.io.File
import java.io.IOException

/**
 * A restore that waits for the next start of the app (SPEC §9).
 *
 * The backup is unpacked into [PendingFolder] while the app runs, and [ReadyMarker] is written last
 * (`RestoreStager`). The database can't be swapped while it is open, so the files are put in place at the next start,
 * before anything opens the database ([DatabaseGate]). The settings and the manifest go to [DoneFolder], where
 * `RestoreFinisher` picks them up once the database is open.
 *
 * Every step checks what is already done, so a start that is interrupted half-way finishes the job at the next one.
 * A safety backup of the replaced data was made before the restore was staged.
 */
object PendingRestore {
    const val PendingFolder = "restore-pending"
    const val DoneFolder = "restore-done"
    const val ReadyMarker = "READY"

    /** Inside [PendingFolder]: the same paths as in the backup file. */
    private const val StagedDatabase = "database/remember.db"
    private const val StagedMedia = "media"
    private val ForFinisher = listOf("manifest.json", "settings.json")

    /** Puts a staged restore in place. Returns true if one was applied. Must run before the database is opened. */
    @Throws(IOException::class)
    fun applyIfReady(context: Context, databaseName: String): Boolean {
        val filesDir = context.filesDir
        val pending = File(filesDir, PendingFolder)
        if (!pending.exists()) return false
        if (!File(pending, ReadyMarker).isFile) {
            // Unpacking was interrupted: nothing was replaced yet, and the half-unpacked backup is of no use.
            pending.deleteRecursively()
            return false
        }

        val done = File(filesDir, DoneFolder).apply { mkdirs() }
        for (name in ForFinisher) File(pending, name).takeIf { it.isFile }?.let { move(it, File(done, name)) }

        val staged = File(pending, StagedDatabase)
        if (staged.isFile) {
            val database = context.getDatabasePath(databaseName)
            database.parentFile?.mkdirs()
            for (suffix in listOf("", "-wal", "-shm", "-journal")) {
                val old = File(database.path + suffix)
                if (old.exists() && !old.delete()) throw IOException("Could not remove ${old.name}")
            }
            move(staged, database)
        }

        val stagedMedia = File(pending, StagedMedia)
        val media = File(filesDir, MediaFiles.FolderName)
        val replaced = File(filesDir, MediaFiles.FolderName + "-replaced")
        if (stagedMedia.isDirectory) {
            if (media.exists()) {
                replaced.deleteRecursively()
                move(media, replaced)
            }
            move(stagedMedia, media)
        }
        replaced.deleteRecursively()
        pending.deleteRecursively()
        return true
    }

    /** Moves a file or folder; both are in the app's own storage, so this is a rename. */
    private fun move(from: File, to: File) {
        if (to.exists() && !to.deleteRecursively()) throw IOException("Could not make room for ${to.name}")
        if (!from.renameTo(to)) throw IOException("Could not move ${from.name} into place")
    }
}
