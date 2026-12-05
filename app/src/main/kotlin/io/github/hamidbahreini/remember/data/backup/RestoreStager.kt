package io.github.hamidbahreini.remember.data.backup

import io.github.hamidbahreini.remember.data.db.PendingRestore
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * Unpacks a checked backup for [PendingRestore], which puts it in place at the next start of the app.
 *
 * Every file is checked again against the manifest while it is written; the media a daily backup keeps apart come
 * from [store]. The unpacking happens in a folder of its own that only gets its final name, with the ready marker
 * inside, once everything is there.
 */
object RestoreStager {
    @Throws(IOException::class)
    fun stage(backup: BackupCheck.Valid, filesDir: File, store: BackupMediaStore? = null) {
        val pending = File(filesDir, PendingRestore.PendingFolder)
        val partial = File(filesDir, PendingRestore.PendingFolder + ".partial")
        partial.deleteRecursively()
        pending.deleteRecursively()
        // The media folder always exists, so a backup without media replaces the old media with none.
        File(partial, BackupFormat.MediaFolder).mkdirs()
        try {
            ZipFile(backup.file).use { zip ->
                val manifestEntry = zip.getEntry(BackupFormat.ManifestPath) ?: throw IOException("The backup has no manifest")
                zip.getInputStream(manifestEntry).use { input -> File(partial, BackupFormat.ManifestPath).outputStream().use { input.copyTo(it) } }
                for (file in backup.manifest.files) {
                    if (!BackupFormat.isAllowedPath(file.path)) throw IOException("${file.path} may not be restored")
                    val entry = zip.getEntry(file.path) ?: throw IOException("${file.path} is missing")
                    val target = File(partial, file.path)
                    target.parentFile?.mkdirs()
                    val digest = MessageDigest.getInstance("SHA-256")
                    var size = 0L
                    zip.getInputStream(entry).use { input ->
                        target.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                size += read
                                if (size > file.size) throw IOException("${file.path} is larger than the manifest says")
                                digest.update(buffer, 0, read)
                                output.write(buffer, 0, read)
                            }
                        }
                    }
                    if (size != file.size || digest.digest().toHex() != file.sha256) throw IOException("${file.path} changed since it was checked")
                }
            }
            for (file in backup.manifest.separateMedia) {
                if (!file.path.startsWith(BackupFormat.MediaFolder) || !BackupFormat.isAllowedPath(file.path)) throw IOException("${file.path} may not be restored")
                val stored = store?.file(file.sha256)?.takeIf { it.isFile } ?: throw IOException("${file.path} is missing")
                val copied = stored.inputStream().use { input -> File(partial, file.path).outputStream().use { input.copyWithHash(it) } }
                if (copied.first != file.size || copied.second != file.sha256) throw IOException("${file.path} changed since it was checked")
            }
            File(partial, PendingRestore.ReadyMarker).writeText(backup.manifest.createdAt)
            if (!partial.renameTo(pending)) throw IOException("Could not get the restore ready")
        } catch (e: IOException) {
            partial.deleteRecursively()
            throw e
        }
    }
}
