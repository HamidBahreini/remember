package io.github.hamidbahreini.remember.data.drive

import io.github.hamidbahreini.remember.data.backup.BackupMediaStore
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.SerializationException

/**
 * Reads the app's backups in Drive (SPEC §9.1): what the folder holds, the records, and a whole backup brought back
 * to the phone, every file checked against its record. The upload uses it to check its own work; a restore from Drive
 * uses it to get a backup.
 */
@Singleton
class DriveBackupReader @Inject constructor(private val api: DriveApi) {

    /**
     * The two folders as they are now, the app's backups I moved elsewhere in my Drive, and every record of both read.
     */
    suspend fun contents(token: String, folderId: String, mediaFolderId: String): DriveContents {
        val folder = api.children(token, folderId)
        val media = api.children(token, mediaFolderId)
        val elsewhere = listOf(DriveBackupLayout.RecordKind, DriveBackupLayout.BackupKind)
            .flatMap { kind -> api.withAppProperty(token, DriveBackupLayout.KindKey, kind) }
            .filter { folderId !in it.parents && DriveBackupLayout.parse(it.name) != null }
            .distinctBy { it.id }
        val records = (folder + elsewhere).filter { DriveBackupLayout.parse(it.name)?.isZip == false }.associate { it.id to record(token, it) }
        return DriveContents(folderId, folder, mediaFolderId, media, records, elsewhere)
    }

    /** A record in Drive, or null if it can't be read or is not sound. A network failure is thrown, not null. */
    suspend fun record(token: String, item: DriveItem): DriveBackupRecord? {
        val bytes = try {
            api.downloadBytes(token, item.id, DriveBackupLayout.MaxRecordBytes)
        } catch (e: DriveException) {
            // Gone meanwhile, or not a record the app wrote (too large).
            if (e.code == 404 || e.code == 200) return null else throw e
        }
        return try {
            DriveBackupLayout.json.decodeFromString(DriveBackupRecord.serializer(), bytes.decodeToString()).takeIf { it.isSound(item.name) }
        } catch (e: SerializationException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /**
     * Brings [backup] to the phone: its zip to [target], and the pictures and recordings it needs (from [media], the
     * files of the media folder in Drive) into [store]; those the store already has (or its fallback) are not
     * downloaded again. Each file must be exactly the one the record names; then the zip can be checked and restored
     * like a daily backup of this phone ([io.github.hamidbahreini.remember.data.backup.BackupVerifier]).
     *
     * @throws DriveFileMismatch if a file in Drive is missing or is not the one the record names
     * @throws IOException if a file can't be downloaded (the connection broke off) or saved
     */
    suspend fun download(token: String, backup: DriveBackup, media: List<DriveItem>, target: File, store: BackupMediaStore) {
        val partial = File(target.path + ".partial")
        try {
            api.download(token, backup.zip.id, partial)
            val sum = sums(partial)
            if (sum.size != backup.content.backup.size || sum.sha256 != backup.content.backup.sha256) throw DriveFileMismatch("${backup.zip.name} is not the file its record names")
            if (target.exists() && !target.delete()) throw IOException("Could not replace $target")
            if (!partial.renameTo(target)) throw IOException("Could not keep $target")
        } finally {
            partial.delete()
        }
        for (needed in backup.content.media) {
            if (store.has(needed.sha256, needed.size)) continue
            val item = media.firstOrNull { it.name == needed.name && it.matches(needed.size, needed.sha256, needed.md5) }
                ?: throw DriveFileMismatch("${needed.name} is missing in Drive")
            val download = File(target.parentFile, "media-${needed.sha256}.partial")
            try {
                api.download(token, item.id, download)
                val sum = sums(download)
                if (sum.size != needed.size || sum.sha256 != needed.sha256) throw DriveFileMismatch("${needed.name} is not the file its record names")
                store.put(download, needed.sha256, needed.size) // checks the SHA-256 again while it copies
            } finally {
                download.delete()
            }
        }
    }
}

/** A file of a backup in Drive is missing, or is not the file its record names: the backup can't be brought back. */
class DriveFileMismatch(message: String) : IOException(message)
