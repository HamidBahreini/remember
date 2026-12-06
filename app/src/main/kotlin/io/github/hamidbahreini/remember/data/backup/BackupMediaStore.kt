package io.github.hamidbahreini.remember.data.backup

import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * The pictures and recordings that backups keep apart from their zip ([BackupManifest.separateMedia]): one copy of
 * each, named by its SHA-256 (SPEC §9). The daily backups in the app keep theirs here, so seventeen backups don't
 * hold seventeen copies, and a kept backup stays restorable whatever happens to the media folder later.
 *
 * A store with a [fallback] also finds what the fallback holds: a backup brought from Drive keeps the files it
 * downloaded in a store of its own, and the ones the app had already come from the app's store.
 */
class BackupMediaStore(val folder: File, private val fallback: BackupMediaStore? = null) {
    /** Where the file with this SHA-256 is (or would be). */
    fun file(sha256: String): File {
        require(isSha256(sha256)) { "Not a SHA-256: $sha256" }
        return File(folder, sha256)
    }

    /** Whether the file with this SHA-256 and size is here (or in the fallback). Its content is checked when it is used. */
    fun has(sha256: String, size: Long): Boolean = file(sha256).let { it.isFile && it.length() == size } || fallback?.has(sha256, size) == true

    /** The file with this SHA-256, here or in the fallback; null if neither has it. Its content is checked when it is used. */
    fun find(sha256: String): File? = file(sha256).takeIf { it.isFile } ?: fallback?.find(sha256)

    /**
     * Puts a copy of [source] here, unless the store (or its fallback) already has it. The copy is checked against [sha256] while it is
     * written and only gets its name once it is complete.
     *
     * @throws IOException if [source] can't be read or is not the file with this SHA-256 (any more)
     */
    @Throws(IOException::class)
    fun put(source: File, sha256: String, size: Long) {
        if (has(sha256, size)) return
        folder.mkdirs()
        val target = file(sha256)
        val partial = File(folder, "$sha256.partial")
        try {
            val copied = source.inputStream().use { input -> partial.outputStream().use { output -> input.copyWithHash(output) } }
            if (copied.first != size || copied.second != sha256) throw IOException("${source.name} changed while it was saved")
            if (target.exists() && !target.delete()) throw IOException("Could not replace a damaged copy of ${source.name}")
            if (!partial.renameTo(target)) throw IOException("Could not keep ${source.name}")
        } finally {
            partial.delete()
        }
    }

    /** Removes every file that is not one of [sha256s], and anything left over from an interrupted [put]. */
    fun keepOnly(sha256s: Set<String>) {
        folder.listFiles()?.forEach { file -> if (file.name !in sha256s) file.deleteRecursively() }
    }

    /** All the bytes the store holds. */
    fun bytes(): Long = folder.listFiles()?.sumOf { it.length() } ?: 0L

    companion object {
        private val Sha256 = Regex("[0-9a-f]{64}")

        fun isSha256(text: String): Boolean = Sha256.matches(text)
    }
}

/** Copies the stream to [output] and returns how many bytes it held and their SHA-256. */
internal fun java.io.InputStream.copyWithHash(output: java.io.OutputStream?): Pair<Long, String> {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    var size = 0L
    while (true) {
        val read = read(buffer)
        if (read < 0) break
        size += read
        digest.update(buffer, 0, read)
        output?.write(buffer, 0, read)
    }
    return size to digest.digest().toHex()
}
