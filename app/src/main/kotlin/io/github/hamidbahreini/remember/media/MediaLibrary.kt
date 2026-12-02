package io.github.hamidbahreini.remember.media

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.MediaEntity
import io.github.hamidbahreini.remember.data.entities.MediaOrigin
import io.github.hamidbahreini.remember.settings.AppSettings
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.Clock
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** How much space the media folder takes, and what no note uses any more. */
data class MediaUsage(val files: Int, val bytes: Long, val unusedFiles: Int, val unusedBytes: Long)

/**
 * The pictures and recordings of my notes (SPEC §5.5). A note field holds only the file name; the file lives
 * in [MediaFiles.directory] and has a row in the `media` table. The same content is stored once
 * (by its SHA-256), so adding the same picture twice gives the same file name.
 *
 * The row also remembers where a file came from (camera, gallery, clipboard, recording, AI, …). That is how
 * the app knows which pictures are mine: the AI never replaces those without asking (`NoteRepository.updateNote`).
 */
@Singleton
class MediaLibrary @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: RememberDatabase,
    private val files: MediaFiles,
    private val settings: AppSettings,
    private val clock: Clock,
) {
    private val media get() = database.mediaDao()

    /** Stores the picture behind [uri] (camera, gallery or clipboard) and returns its file name. */
    suspend fun addImage(uri: Uri, origin: MediaOrigin): String = addImage(read(uri), origin)

    /** Stores a picture: upright, smaller, as WebP and without any metadata (see [ImageImport]). */
    suspend fun addImage(original: ByteArray, origin: MediaOrigin): String = withContext(Dispatchers.IO) {
        val image = ImageImport.toWebp(original, settings.imageMaxSide.first())
        store(image.bytes, prefix = "img", extension = "webp", mime = "image/webp", origin = origin, width = image.width, height = image.height)
    }

    /** Stores a recording (AAC in an MP4 file) and returns its file name. [recording] is left where it is. */
    suspend fun addRecording(recording: File): String = withContext(Dispatchers.IO) {
        store(recording.readBytes(), prefix = "rec", extension = "m4a", mime = "audio/mp4", origin = MediaOrigin.Recording)
    }

    /**
     * Stores a picture that comes with the app (a lesson's picture) as it is, under [name]. It is not
     * converted: it is made for the app, has no metadata, and stays the same file on every phone.
     * Returns the file name: [name], or the name the same picture already has in my media folder.
     */
    suspend fun addBuiltIn(name: String, bytes: ByteArray): String = withContext(Dispatchers.IO) {
        val size = ImageImport.pngSize(bytes)
        store(bytes, prefix = "", extension = name.substringAfterLast('.'), mime = "image/png", origin = MediaOrigin.Import, width = size?.first, height = size?.second, fixedName = name)
    }

    /** A new, empty place for a file on its way in (a photo from the camera, a recording). */
    fun incomingFile(extension: String): File {
        files.incoming.mkdirs()
        return File.createTempFile("in-", ".$extension", files.incoming)
    }

    suspend fun usage(): MediaUsage = withContext(Dispatchers.IO) {
        val onDisk = storedFiles()
        val unused = unused(onDisk)
        MediaUsage(onDisk.size, onDisk.sumOf { it.length() }, unused.size, unused.sumOf { it.length() })
    }

    /**
     * Deletes the files that no note, no older version of a note, no deck introduction and no note type uses
     * (SPEC §5.5, after a confirmation on screen). Returns how many files were deleted.
     */
    suspend fun deleteUnused(): Int = withContext(Dispatchers.IO) {
        val unused = unused(storedFiles())
        unused.forEach { it.delete() }
        val used = usedNames()
        val rowsWithoutUse = media.all().map { it.fileName }.filter { it !in used }
        rowsWithoutUse.chunked(500).forEach { media.deleteByFileNames(it) }
        unused.size
    }

    private fun storedFiles(): List<File> =
        files.directory.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") }.orEmpty()

    /** Files starting with "_" belong to note types (Anki's convention) and are never "unused". */
    private suspend fun unused(onDisk: List<File>): List<File> {
        val used = usedNames()
        return onDisk.filter { it.name !in used && !it.name.startsWith("_") }
    }

    /** Every file name that something refers to. Kept generous: a false "used" only keeps a file. */
    private suspend fun usedNames(): Set<String> {
        val names = mutableSetOf<String>()
        fun scan(text: String) {
            names += text.trim()
            Reference.findAll(text).forEach { match -> names += match.groupValues.drop(1).first { it.isNotEmpty() }.trim() }
        }
        database.noteDao().all().forEach { note -> note.fields.values.forEach(::scan) }
        // The history keeps old pictures: "Use this version" in the editor must find them again.
        database.noteDao().allVersions().forEach { version -> version.fields.values.forEach(::scan) }
        database.deckDao().all().forEach { scan(it.description) }
        database.noteTypeDao().all().forEach { type ->
            type.templates.forEach { scan(it.front); scan(it.back) }
            scan(type.css)
        }
        return names
    }

    private suspend fun store(
        bytes: ByteArray, prefix: String, extension: String, mime: String, origin: MediaOrigin,
        width: Int? = null, height: Int? = null, fixedName: String? = null,
    ): String {
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val existing = media.bySha256(hash)
        val name = existing?.fileName ?: when {
            fixedName == null -> "$prefix-${hash.take(16)}.$extension"
            // The name is taken by other content (it should never be): this file gets a name of its own.
            media.byFileName(fixedName) != null -> "${fixedName.substringBeforeLast('.')}-${hash.take(8)}.$extension"
            else -> fixedName
        }
        val file = File(files.directory, name)
        if (!file.isFile || file.length() != bytes.size.toLong()) {
            files.directory.mkdirs()
            // Written next to its place and then renamed, so a half-written file never has the real name.
            val partial = File(files.directory, "$name.tmp")
            partial.writeBytes(bytes)
            if (!partial.renameTo(file)) throw IOException("Could not store $name")
        }
        if (existing != null && existing.origin == MediaOrigin.Ai && origin != MediaOrigin.Ai) {
            // The same picture as one the AI made, now added by me: from now on it is mine (the AI may not replace it).
            media.update(existing.copy(origin = origin))
        }
        if (existing == null) {
            media.insert(
                MediaEntity(
                    fileName = name, sha256 = hash, mime = mime, width = width, height = height, origin = origin,
                    createdAt = clock.instant().truncatedTo(ChronoUnit.MILLIS),
                ),
            )
        }
        return name
    }

    /** Reads what [uri] points to, up to [MaxBytes] (a picture larger than that is refused). */
    private suspend fun read(uri: Uri): ByteArray = withContext(Dispatchers.IO) {
        val stream = context.contentResolver.openInputStream(uri) ?: throw IOException("Can't open $uri")
        stream.use { input ->
            val bytes = input.readNBytes(MaxBytes + 1)
            if (bytes.size > MaxBytes) throw IOException("The file is too large")
            bytes
        }
    }

    private companion object {
        const val MaxBytes = 50 * 1024 * 1024

        /** `[sound:file]` and `src="file"` (also with single quotes). */
        val Reference = Regex("""\[sound:([^\]]+)\]|src\s*=\s*"([^"]+)"|src\s*=\s*'([^']+)'""")
    }
}
