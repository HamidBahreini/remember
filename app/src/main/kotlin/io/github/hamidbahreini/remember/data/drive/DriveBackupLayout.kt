package io.github.hamidbahreini.remember.data.drive

import io.github.hamidbahreini.remember.data.backup.BackupManifest
import io.github.hamidbahreini.remember.data.backup.BackupMediaStore
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * How the backups lie in my Drive (SPEC §9.1), in the app's folder ("Remember backups"):
 * - `remember-daily-YYYYMMDD-HHmmss-TAG.zip`: a daily backup as the app keeps it on the phone (database, settings and
 *   its manifest), TAG being the first 8 characters of the id of the installation that made it;
 * - `remember-daily-YYYYMMDD-HHmmss-TAG.json`: its record ([DriveBackupRecord]), uploaded last. A backup counts as
 *   complete only when its record is there and Drive's checksums of the zip and of every picture and recording it
 *   needs are the ones the record names;
 * - `media/<SHA-256>`: each picture and recording once, shared by all backups and all phones of this account.
 *
 * Every file the app makes also carries its kind and its installation in its `appProperties`, which only the app sees.
 */
object DriveBackupLayout {
    const val MediaFolderName = "media"

    /** The keys of the app's own properties on its files. */
    const val KindKey = "remember"
    const val DeviceKey = "device"
    const val BackupKind = "backup"
    const val RecordKind = "record"
    const val MediaKind = "media"

    const val ZipType = "application/zip"
    const val RecordType = "application/json"
    const val MediaType = "application/octet-stream"

    /** A record takes about 250 bytes per picture or recording; one this large (over 100,000 of them) is not the app's. */
    const val MaxRecordBytes = 32 * 1024 * 1024

    private val BackupName = Regex("""(remember-daily-\d{8}-\d{6}-([0-9a-f]{8}))\.(zip|json)""")
    private val LocalName = Regex("""(remember-daily-\d{8}-\d{6})\.zip""")
    private val DeviceId = Regex("[0-9a-f]{32}")

    /** "remember-daily-20261205-221530-1a2b3c4d" for the daily backup `remember-daily-20261205-221530.zip` of [device]. */
    fun stem(localFileName: String, device: DriveDevice): String {
        val match = requireNotNull(LocalName.matchEntire(localFileName)) { "Not a daily backup: $localFileName" }
        return match.groupValues[1] + "-" + device.tag
    }

    fun zipName(stem: String) = "$stem.zip"

    fun recordName(stem: String) = "$stem.json"

    /** A name of a backup file or record the app made: its stem, the tag of its installation, and whether it is the zip. */
    data class Name(val stem: String, val tag: String, val isZip: Boolean)

    fun parse(name: String): Name? = BackupName.matchEntire(name)?.let { Name(it.groupValues[1], it.groupValues[2], it.groupValues[3] == "zip") }

    /** A picture or recording in the media folder is named by its SHA-256 and nothing else. */
    fun isMediaName(name: String): Boolean = BackupMediaStore.isSha256(name)

    fun isDeviceId(id: String): Boolean = DeviceId.matches(id)

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
}

/** This installation of the app: a random [id] made once (never in a backup), and the phone's [name] for my lists. */
@Serializable
data class DriveDevice(val id: String, val name: String) {
    /** The part of the id in file names. */
    val tag: String get() = id.take(8)
}

/** A file's size and checksums, as Drive should report them. */
@Serializable
data class DriveFileSum(val name: String, val size: Long, val sha256: String, val md5: String)

/** The record of a backup in Drive, uploaded after everything it names (see [DriveBackupLayout]). */
@Serializable
data class DriveBackupRecord(
    val format: String = Format,
    val formatVersion: Int = FormatVersion,
    /** The installation that made the backup: only it ever thins out its backups. */
    val device: DriveDevice,
    /** The zip next to the record. */
    val backup: DriveFileSum,
    /** The pictures and recordings the backup needs, in the media folder, each named by its SHA-256. */
    val media: List<DriveFileSum>,
    /** The manifest inside the zip: when it was made, by which app version, what it holds. */
    val manifest: BackupManifest,
) {
    val madeAt: Instant get() = manifest.created

    /** Whether the record is one this app wrote and can trust the names in. */
    fun isSound(recordName: String): Boolean {
        val name = DriveBackupLayout.parse(recordName) ?: return false
        if (name.isZip || format != Format || formatVersion !in 1..FormatVersion) return false
        if (!DriveBackupLayout.isDeviceId(device.id) || device.tag != name.tag) return false
        if (backup.name != DriveBackupLayout.zipName(name.stem) || !BackupMediaStore.isSha256(backup.sha256)) return false
        if (media.any { !DriveBackupLayout.isMediaName(it.name) || it.name != it.sha256 }) return false
        if (media.map { it.sha256 }.toSet() != manifest.separateMedia.map { it.sha256 }.toSet()) return false
        return runCatching { manifest.created }.isSuccess
    }

    companion object {
        const val Format = "remember-drive-backup"
        const val FormatVersion = 1
    }
}
