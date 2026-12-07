package io.github.hamidbahreini.remember.data.backup

import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.ZipFile
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * The backup file (SPEC §9): a zip that holds
 * - `manifest.json`: what the backup is (format, app and schema version, row counts) and the size and SHA-256 of
 *   every other file in it;
 * - `database/remember.db`: a consistent snapshot of the database;
 * - `media/…`: the pictures and recordings of the cards;
 * - `settings.json`: the settings, never API keys.
 *
 * A backup carries no application ID, so a backup of one variant (dev, real, UI test) restores into another.
 *
 * A daily backup ([SeparateMediaFormatVersion]) has no `media/` in it: its manifest lists the pictures and
 * recordings in [BackupManifest.separateMedia], and they are kept once each, by their SHA-256, in a
 * [BackupMediaStore] (SPEC §9).
 */
object BackupFormat {
    const val Format = "remember-backup"

    /** A complete backup: everything is in the zip. Apps that know only this version can restore it. */
    const val FormatVersion = 1

    /** A backup whose media are kept apart ([BackupManifest.separateMedia]). Older apps refuse it as too new. */
    const val SeparateMediaFormatVersion = 2

    /** The newest format this app reads. */
    const val NewestFormatVersion = SeparateMediaFormatVersion

    const val ManifestPath = "manifest.json"
    const val SettingsPath = "settings.json"
    const val DatabasePath = "database/remember.db"
    const val MediaFolder = "media/"

    val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true // a newer app may add facts; this version reads what it knows
        encodeDefaults = true
    }

    /** The name the file picker suggests: `remember-backup-YYYYMMDD-HHmm.zip`, in the phone's time zone. */
    fun fileName(at: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
        "remember-backup-" + DateTimeFormatter.ofPattern("yyyyMMdd-HHmm").withZone(zone).format(at) + ".zip"

    /**
     * Whether a file at [path] may be in a backup: the fixed files, or a media file with a plain name.
     * Anything else (folders, "..", absolute paths) is refused, so a backup can never write outside its place.
     */
    fun isAllowedPath(path: String): Boolean = when (path) {
        SettingsPath, DatabasePath -> true
        else -> path.startsWith(MediaFolder) && isPlainFileName(path.removePrefix(MediaFolder))
    }

    /** A file name without any folder, as the media folder holds them. */
    fun isPlainFileName(name: String): Boolean =
        name.isNotEmpty() && name != "." && name != ".." && !name.startsWith(".") && PlainName.matches(name)

    private val PlainName = Regex("""[^/\\:*?"<>|\u0000-\u001f]{1,200}""")

    /** The manifest of a backup file, read without checking anything else; null if it has none that can be read. */
    fun manifestOf(file: File): BackupManifest? = try {
        ZipFile(file).use { zip ->
            zip.getEntry(ManifestPath)?.let { entry ->
                zip.getInputStream(entry).use { json.decodeFromString(BackupManifest.serializer(), it.readBytes().decodeToString()) }
            }
        }
    } catch (e: IOException) {
        null
    } catch (e: SerializationException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }
}

/** What a backup is, written as `manifest.json`. */
@Serializable
data class BackupManifest(
    val format: String = BackupFormat.Format,
    val formatVersion: Int = BackupFormat.FormatVersion,
    /** When the backup was made, as an ISO instant ("2026-12-05T14:20:31Z"). */
    val createdAt: String,
    /** The version of the app that made it, e.g. "0.1.0" or "0.1.0-dev". */
    val appVersion: String,
    /** The database schema version of the snapshot (RememberDatabase.Version when it was made). */
    val schemaVersion: Int,
    val counts: BackupCounts,
    /** Every file in the backup except the manifest itself. */
    val files: List<BackupFile>,
    /**
     * The media files the database needs that are not in the zip ([BackupFormat.SeparateMediaFormatVersion] only),
     * each as `media/<name>` with its size and SHA-256: a [BackupMediaStore] holds them by their SHA-256.
     */
    val separateMedia: List<BackupFile> = emptyList(),
    /**
     * Whether the backup holds study of mine (an answer, a note of my own, a change), not only the built-in lessons of
     * a new installation. Null in backups made before it was written (task 2.16). Not a count: a restore checks only
     * the counts.
     */
    val holdsMyStudy: Boolean? = null,
) {
    val created: Instant get() = Instant.parse(createdAt)
}

/** How many rows of each kind the database snapshot holds, and how many media files the backup carries. */
@Serializable
data class BackupCounts(
    val decks: Int = 0,
    val presets: Int = 0,
    val noteTypes: Int = 0,
    val notes: Int = 0,
    val noteVersions: Int = 0,
    val cards: Int = 0,
    /** Answers: the review history. */
    val reviewLogs: Int = 0,
    val mediaRows: Int = 0,
    val mediaFiles: Int = 0,
) {
    /** The same counts without the media files, which are counted in the folder, not in the database. */
    fun databaseOnly(): BackupCounts = copy(mediaFiles = 0)
}

@Serializable
data class BackupFile(val path: String, val size: Long, val sha256: String)
