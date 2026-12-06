package io.github.hamidbahreini.remember.data.drive

import io.github.hamidbahreini.remember.data.backup.BackupRetention
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * What the app found in Drive (SPEC §9.1): the files in the backup folder ([folder], id [folderId]) and in its media
 * folder ([media], id [mediaFolderId]), none of them in the trash; the app's backup files and records I moved
 * somewhere else in my Drive ([elsewhere]); and the records it read, by the id of the record file. A record that
 * could not be read or is not sound maps to null.
 */
data class DriveContents(
    val folderId: String,
    val folder: List<DriveItem>,
    val mediaFolderId: String,
    val media: List<DriveItem>,
    val records: Map<String, DriveBackupRecord?>,
    val elsewhere: List<DriveItem> = emptyList(),
)

/** A complete backup in Drive: its [record] file, its [zip], and what the record says ([content]). */
data class DriveBackup(val record: DriveItem, val zip: DriveItem, val content: DriveBackupRecord) {
    val madeAt: Instant get() = content.madeAt
    val stem: String get() = DriveBackupLayout.parse(record.name)!!.stem
}

/**
 * Which backups in Drive are complete, and what the app moves to the trash after an upload (SPEC §9.1).
 *
 * Deleting is where a mistake destroys backups, so the rules are narrow, and every one must hold:
 * - nothing is removed unless the backup this run uploaded ([plan]'s `current`) is complete in Drive right now;
 * - only files in the app's own two folders, with the app's own names, and never a folder;
 * - a backup is only ever thinned out by the installation that made it (its id in the file's properties, in its name,
 *   and in its record), so one phone never removes another phone's backups;
 * - of this installation's complete backups, 7 daily, 4 weekly and 6 monthly are kept ([BackupRetention]), the
 *   newest always;
 * - a zip without its record, or a record without its zip (an upload that was cut off), is removed only when it is
 *   more than a day old, not the backup being uploaded, and its other half is nowhere in my Drive;
 * - a picture or recording is removed only when no record needs it (of any phone, kept or not yet complete, in the
 *   folder or moved elsewhere in my Drive), it is more than a day old, and every one of those records could be read;
 * - "more than a day old" counts by Drive's clock as well as the phone's, so a phone whose clock runs ahead can't
 *   take what another phone is uploading at the same time;
 * - "removed" means moved to Drive's trash, where it stays for 30 days.
 */
object DriveRetention {
    /** A file must be this old before it counts as left over from an upload that was cut off. */
    val Grace: Duration = Duration.ofDays(1)

    /** The complete backups in the backup folder of [contents], of every installation, newest first. */
    fun complete(contents: DriveContents): List<DriveBackup> {
        val folder = inFolder(contents)
        val mediaByName = inMediaFolder(contents).groupBy { it.name }
        return folder.mapNotNull { item ->
            val name = DriveBackupLayout.parse(item.name) ?: return@mapNotNull null
            if (name.isZip) return@mapNotNull null
            val record = contents.records[item.id]?.takeIf { it.isSound(item.name) } ?: return@mapNotNull null
            val zip = folder.firstOrNull { it.name == record.backup.name && it.matches(record.backup.size, record.backup.sha256, record.backup.md5) }
                ?: return@mapNotNull null
            val mediaThere = record.media.all { needed ->
                mediaByName[needed.name].orEmpty().any { it.matches(needed.size, needed.sha256, needed.md5) }
            }
            if (mediaThere) DriveBackup(item, zip, record) else null
        }.sortedByDescending { it.madeAt }
    }

    /**
     * What to move to the trash after this installation ([device]) uploaded the backup [current] (its stem), whose
     * zip has the SHA-256 [currentSha256]; in this order: records before their zips, so a backup stops counting as
     * complete before its parts go. [now] is the phone's clock.
     */
    fun plan(contents: DriveContents, device: DriveDevice, current: String, currentSha256: String, now: Instant, zone: ZoneId = ZoneId.systemDefault()): List<DriveItem> {
        val folder = inFolder(contents)
        val media = inMediaFolder(contents)
        val complete = complete(contents)
        val mine = complete.filter { isMine(it, device) }
        val uploaded = mine.firstOrNull { it.stem == current && it.content.backup.sha256 == currentSha256 } ?: return emptyList()
        val kept = BackupRetention.keep(mine, { it.madeAt }, zone) + uploaded + mine.first()
        val dropped = mine.filter { it !in kept }
        val keptIds = kept.flatMap { listOf(it.record.id, it.zip.id) }.toSet()
        // The earlier of the phone's clock and Drive's: the files this run just uploaded were made "now" by Drive.
        val driveNow = (folder + media).mapNotNull { it.created }.maxOrNull()
        val oldBefore = (if (driveNow != null && driveNow < now) driveNow else now).minus(Grace)

        // A file a kept backup uses is never removed, even if a dropped one names it too (a record uploaded twice).
        val trash = mutableListOf<DriveItem>()
        dropped.forEach { if (it.record.id !in keptIds) trash += it.record }
        dropped.forEach { if (it.zip.id !in keptIds) trash += it.zip }

        // Left over from an upload that was cut off: one half of a backup of this installation, old enough, whose
        // other half is nowhere in my Drive (not even moved elsewhere by me).
        val seen = (contents.folder + contents.elsewhere).filter { isFile(it) }.distinctBy { it.id }
        val names = seen.map { it.name }.toSet()
        for (item in folder) {
            if (item.id in keptIds || trash.any { it.id == item.id }) continue
            val name = DriveBackupLayout.parse(item.name) ?: continue
            if (name.stem == current || !isMineByProperties(item, name, device) || !isOld(item, oldBefore)) continue
            val otherHalf = if (name.isZip) DriveBackupLayout.recordName(name.stem) else DriveBackupLayout.zipName(name.stem)
            if (otherHalf !in names) trash += item
        }

        // Pictures and recordings no record needs any more, once every record could be read: every record the app
        // saw that stays, in the folder or moved elsewhere by me (a backup I keep aside still needs its pictures).
        val trashed = trash.map { it.id }.toSet()
        val recordFiles = seen.filter { it.id !in trashed && DriveBackupLayout.parse(it.name)?.isZip == false }
        val allRead = recordFiles.all { contents.records[it.id]?.isSound(it.name) == true }
        if (allRead) {
            val needed = recordFiles.flatMap { contents.records.getValue(it.id)!!.media.map { m -> m.sha256 } }.toSet() + uploaded.content.media.map { it.sha256 }
            for (item in media) {
                if (DriveBackupLayout.isMediaName(item.name) && item.name !in needed && isOld(item, oldBefore)) trash += item
            }
        }
        return trash.distinctBy { it.id }
    }

    /** The files in the backup folder itself, not in the trash: the only ones a backup can be made of or removed from. */
    private fun inFolder(contents: DriveContents) = contents.folder.filter { isFile(it) && contents.folderId in it.parents }

    /** The files in the media folder itself, not in the trash. */
    private fun inMediaFolder(contents: DriveContents) = contents.media.filter { isFile(it) && contents.mediaFolderId in it.parents }

    private fun isFile(item: DriveItem) = !item.trashed && item.mimeType != DriveApi.FolderType

    /** Made before [oldBefore]; a file whose time Drive didn't give never counts as old. */
    private fun isOld(item: DriveItem, oldBefore: Instant): Boolean = item.created?.isBefore(oldBefore) ?: false

    /** Made by this installation: its id in the properties of both files, in their names, and in the record. */
    private fun isMine(backup: DriveBackup, device: DriveDevice): Boolean {
        val recordName = DriveBackupLayout.parse(backup.record.name) ?: return false
        val zipName = DriveBackupLayout.parse(backup.zip.name) ?: return false
        return backup.content.device.id == device.id &&
            isMineByProperties(backup.record, recordName, device) &&
            isMineByProperties(backup.zip, zipName, device)
    }

    private fun isMineByProperties(item: DriveItem, name: DriveBackupLayout.Name, device: DriveDevice) =
        item.appProperties[DriveBackupLayout.DeviceKey] == device.id && name.tag == device.tag
}
