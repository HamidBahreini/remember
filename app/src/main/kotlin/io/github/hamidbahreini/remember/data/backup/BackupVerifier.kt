package io.github.hamidbahreini.remember.data.backup

import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.settings.SettingsBackup
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipException
import java.util.zip.ZipFile
import kotlinx.serialization.SerializationException

/** The result of checking a backup file. */
sealed interface BackupCheck {
    /** Everything in [file] is as its manifest says, and its database is sound. */
    data class Valid(val file: File, val manifest: BackupManifest) : BackupCheck

    data class Invalid(val problem: BackupProblem) : BackupCheck
}

/** Why a file can't be restored. */
sealed interface BackupProblem {
    /** The chosen file could not be read at all. */
    data object Unreadable : BackupProblem

    /** Not a zip, no manifest, or the manifest is not one of a Remember backup. */
    data object NotABackup : BackupProblem

    /** Made by a newer app: a newer backup format or database version than this app knows. */
    data class TooNew(val schemaVersion: Int) : BackupProblem

    /** A file in the backup is not what the manifest says (size or checksum), or can't be read. */
    data class Damaged(val path: String) : BackupProblem

    /** A file the manifest names is not in the backup. */
    data class Missing(val path: String) : BackupProblem

    /** The backup holds a file it must not hold (not in the manifest, or a name that is not allowed). */
    data class Unexpected(val path: String) : BackupProblem

    /** The database in the backup can't be opened, fails SQLite's check, or has another version than the manifest says. */
    data object DatabaseDamaged : BackupProblem

    /** The database or the media folder holds other numbers than the manifest. */
    data class CountsDiffer(val manifest: BackupCounts, val found: BackupCounts) : BackupProblem
}

/**
 * Checks a backup file completely before anything is restored (SPEC §9): the manifest, that every file is there with
 * its size and SHA-256 and nothing else is, that the database is sound and of a version this app can open, and that
 * its row counts are the ones in the manifest. The media a daily backup keeps apart must be in the store, each with
 * its size and SHA-256.
 */
object BackupVerifier {
    /** A manifest or settings file larger than this is not one the app wrote. */
    private const val MaxSmallFileBytes = 16L * 1024 * 1024

    /**
     * Checks [file]. [workFolder] is where its database is unpacked for the check; it is removed again. [store] holds
     * the media of a backup that keeps them apart ([BackupManifest.separateMedia]); without it, such media count as
     * missing.
     */
    fun check(file: File, workFolder: File, store: BackupMediaStore? = null): BackupCheck = try {
        ZipFile(file).use { zip -> check(file, zip, workFolder, store) }
    } catch (e: ZipException) {
        BackupCheck.Invalid(BackupProblem.NotABackup)
    } catch (e: IOException) {
        BackupCheck.Invalid(BackupProblem.NotABackup)
    } finally {
        workFolder.deleteRecursively()
    }

    private fun check(file: File, zip: ZipFile, workFolder: File, store: BackupMediaStore?): BackupCheck {
        fun invalid(problem: BackupProblem) = BackupCheck.Invalid(problem)

        // The names in the zip: each at most once, and no folders other than the two the format has.
        val names = LinkedHashSet<String>()
        for (entry in zip.entries()) {
            if (entry.isDirectory && entry.name in setOf(BackupFormat.MediaFolder, "database/")) continue
            if (entry.isDirectory || !names.add(entry.name)) return invalid(BackupProblem.Unexpected(entry.name))
        }
        val manifestEntry = zip.getEntry(BackupFormat.ManifestPath) ?: return invalid(BackupProblem.NotABackup)
        val manifest = try {
            val bytes = zip.getInputStream(manifestEntry).use { it.readAtMost(MaxSmallFileBytes) } ?: return invalid(BackupProblem.NotABackup)
            BackupFormat.json.decodeFromString(BackupManifest.serializer(), bytes.decodeToString())
        } catch (e: SerializationException) {
            return invalid(BackupProblem.NotABackup)
        } catch (e: IllegalArgumentException) {
            return invalid(BackupProblem.NotABackup)
        }
        if (manifest.format != BackupFormat.Format || manifest.schemaVersion < 1 || manifest.formatVersion < 1) return invalid(BackupProblem.NotABackup)
        if (manifest.formatVersion > BackupFormat.NewestFormatVersion || manifest.schemaVersion > RememberDatabase.Version) {
            return invalid(BackupProblem.TooNew(manifest.schemaVersion))
        }
        if (runCatching { manifest.created }.isFailure) return invalid(BackupProblem.NotABackup)

        // The manifest names each allowed file once; the zip holds exactly those files.
        val listed = manifest.files.associateBy { it.path }
        if (listed.size != manifest.files.size) return invalid(BackupProblem.NotABackup)
        listed.keys.firstOrNull { !BackupFormat.isAllowedPath(it) }?.let { return invalid(BackupProblem.Unexpected(it)) }
        (names - BackupFormat.ManifestPath).firstOrNull { it !in listed }?.let { return invalid(BackupProblem.Unexpected(it)) }
        for (required in listOf(BackupFormat.DatabasePath, BackupFormat.SettingsPath)) {
            if (required !in listed) return invalid(BackupProblem.Missing(required))
        }
        for (expected in manifest.files) {
            val entry = zip.getEntry(expected.path) ?: return invalid(BackupProblem.Missing(expected.path))
            val matches = try {
                zip.getInputStream(entry).use { it.hasSizeAndHash(expected.size, expected.sha256) }
            } catch (e: IOException) {
                false
            }
            if (!matches) return invalid(BackupProblem.Damaged(expected.path))
        }

        // Media kept apart: each named once, only by a backup of the format that has them, and each in the store.
        val separate = manifest.separateMedia
        if (separate.isNotEmpty() && manifest.formatVersion < BackupFormat.SeparateMediaFormatVersion) return invalid(BackupProblem.NotABackup)
        if (separate.map { it.path }.toSet().size != separate.size || separate.any { it.path in listed }) return invalid(BackupProblem.NotABackup)
        for (expected in separate) {
            if (!expected.path.startsWith(BackupFormat.MediaFolder) || !BackupFormat.isAllowedPath(expected.path)) return invalid(BackupProblem.Unexpected(expected.path))
            if (!BackupMediaStore.isSha256(expected.sha256)) return invalid(BackupProblem.NotABackup)
            val stored = store?.file(expected.sha256)?.takeIf { it.isFile } ?: return invalid(BackupProblem.Missing(expected.path))
            val matches = try {
                stored.inputStream().use { it.hasSizeAndHash(expected.size, expected.sha256) }
            } catch (e: IOException) {
                false
            }
            if (!matches) return invalid(BackupProblem.Damaged(expected.path))
        }

        val settings = zip.getInputStream(zip.getEntry(BackupFormat.SettingsPath)).use { it.readAtMost(MaxSmallFileBytes) }
        if (settings == null || SettingsBackup.parse(settings) == null) return invalid(BackupProblem.Damaged(BackupFormat.SettingsPath))

        // The database is unpacked and asked by SQLite itself.
        workFolder.mkdirs()
        val database = File(workFolder, "check.db")
        zip.getInputStream(zip.getEntry(BackupFormat.DatabasePath)).use { input -> database.outputStream().use { input.copyTo(it) } }
        val inspection = BackupDatabase.inspect(database) ?: return invalid(BackupProblem.DatabaseDamaged)
        if (!inspection.intact || inspection.version != manifest.schemaVersion) return invalid(BackupProblem.DatabaseDamaged)
        val found = inspection.counts.copy(mediaFiles = listed.keys.count { it.startsWith(BackupFormat.MediaFolder) } + separate.size)
        if (found != manifest.counts) return invalid(BackupProblem.CountsDiffer(manifest.counts, found))

        return BackupCheck.Valid(file, manifest)
    }

    /** Reads the stream, or returns null if it holds more than [limit] bytes. */
    private fun InputStream.readAtMost(limit: Long): ByteArray? {
        val bytes = readNBytes((limit + 1).toInt())
        return if (bytes.size > limit) null else bytes
    }

    /** Whether the stream holds exactly [size] bytes with this SHA-256. Stops reading as soon as it is longer. */
    private fun InputStream.hasSizeAndHash(size: Long, sha256: String): Boolean {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            total += read
            if (total > size) return false
            digest.update(buffer, 0, read)
        }
        return total == size && digest.digest().toHex() == sha256
    }
}

internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

/** The SHA-256 of a file, as 64 hexadecimal digits. */
internal fun File.sha256(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().toHex()
}
