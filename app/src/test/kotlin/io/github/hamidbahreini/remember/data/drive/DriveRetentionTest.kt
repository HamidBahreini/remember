package io.github.hamidbahreini.remember.data.drive

import io.github.hamidbahreini.remember.data.backup.BackupCounts
import io.github.hamidbahreini.remember.data.backup.BackupFile
import io.github.hamidbahreini.remember.data.backup.BackupManifest
import io.github.hamidbahreini.remember.data.backup.BackupRetention
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the app moves to the trash in Drive after an upload (SPEC §9.1). A mistake here destroys backups, so each rule
 * is tried against the files that look most like the ones it may remove.
 */
class DriveRetentionTest {
    private val me = DriveDevice("0123456789abcdef0123456789abcdef", "Phone A")
    private val other = DriveDevice("fedcba9876543210fedcba9876543210", "Phone B")
    private val now = Instant.parse("2026-12-05T18:00:00Z")
    private val zone = ZoneOffset.UTC

    private fun sha(n: Int) = FakeDrive.hash("SHA-256", "media $n".toByteArray())

    private fun md5(n: Int) = FakeDrive.hash("MD5", "media $n".toByteArray())

    /** A folder in Drive, built file by file. */
    private inner class Folder {
        val folder = mutableListOf<DriveItem>()
        val media = mutableListOf<DriveItem>()
        val records = mutableMapOf<String, DriveBackupRecord?>()

        /** The app's files I moved out of the backup folder. */
        val elsewhere = mutableListOf<DriveItem>()
        private var next = 1

        fun contents() = DriveContents("folder", folder.toList(), "media-folder", media.toList(), records.toMap(), elsewhere.toList())

        /** Moves [item] out of the backup folder to another folder of mine, as I can do in Drive. */
        fun moveAway(item: DriveItem) {
            folder.remove(item)
            elsewhere += item.copy(parents = listOf("my-folder"))
        }

        fun item(name: String, parent: String = "folder", size: Long = 10, sha256: String? = "0".repeat(64), md5: String? = "1".repeat(32), created: Instant = now, device: String? = me.id, type: String = "application/zip") =
            DriveItem("f${next++}", name, type, size.toString(), sha256, md5, created.toString(), false, device?.let { mapOf(DriveBackupLayout.DeviceKey to it) }.orEmpty(), listOf(parent))

        fun mediaFile(n: Int, created: Instant = now.minus(Duration.ofDays(30)), name: String = sha(n)): DriveItem =
            item(name, "media-folder", 7, sha(n), md5(n), created, me.id, DriveBackupLayout.MediaType).also { media += it }

        /**
         * A backup of [device] made at [at], needing the media [needs]: its zip and its record, as the app uploads them.
         * [properties] is the installation in the files' properties (the device's own unless a test says otherwise).
         */
        fun backup(
            device: DriveDevice,
            at: Instant,
            needs: List<Int> = emptyList(),
            withZip: Boolean = true,
            withRecord: Boolean = true,
            created: Instant = at,
            properties: String = device.id,
            recordDevice: DriveDevice = device,
            zipSha256: String? = null,
        ): Pair<DriveItem?, DriveItem?> {
            val stem = "remember-daily-" + DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(zone).format(at) + "-" + device.tag
            val zipSum = DriveFileSum("$stem.zip", 100, FakeDrive.hash("SHA-256", stem.toByteArray()), FakeDrive.hash("MD5", stem.toByteArray()))
            val zip = if (withZip) item(zipSum.name, size = 100, sha256 = zipSha256 ?: zipSum.sha256, md5 = zipSum.md5, created = created, device = properties).also { folder += it } else null
            val record = if (withRecord) {
                item("$stem.json", created = created, device = properties, type = DriveBackupLayout.RecordType).also { recordItem ->
                    folder += recordItem
                    records[recordItem.id] = DriveBackupRecord(
                        device = recordDevice,
                        backup = zipSum,
                        media = needs.map { DriveFileSum(sha(it), 7, sha(it), md5(it)) },
                        manifest = BackupManifest(
                            formatVersion = 2, createdAt = at.toString(), appVersion = "test", schemaVersion = 3, counts = BackupCounts(),
                            files = emptyList(), separateMedia = needs.map { BackupFile("media/m$it.webp", 7, sha(it)) },
                        ),
                    )
                }
            } else {
                null
            }
            return record to zip
        }
    }

    private fun stem(item: DriveItem?) = DriveBackupLayout.parse(item!!.name)!!.stem

    /** The plan after uploading [current], whose zip is the one its record names (or [sha256]). */
    private fun plan(folder: Folder, current: String, sha256: String? = null, phoneNow: Instant = now): List<DriveItem> {
        val zipSha256 = sha256 ?: folder.records.values.firstOrNull { it?.backup?.name == DriveBackupLayout.zipName(current) }?.backup?.sha256.orEmpty()
        return DriveRetention.plan(folder.contents(), me, current, zipSha256, phoneNow, zone)
    }

    @Test
    fun `nothing is removed unless the backup just uploaded is complete in Drive`() {
        fun old(folder: Folder) = (1..40).forEach { folder.backup(me, now.minus(Duration.ofDays(it * 3L))) }

        // Its record is missing.
        Folder().apply {
            old(this)
            val (_, zip) = backup(me, now, withRecord = false)
            assertEquals(emptyList<DriveItem>(), plan(this, stem(zip)))
        }
        // Its zip is not the file the record names.
        Folder().apply {
            old(this)
            val (record, _) = backup(me, now, zipSha256 = "f".repeat(64))
            assertEquals(emptyList<DriveItem>(), plan(this, stem(record)))
        }
        // A picture it needs is not there.
        Folder().apply {
            old(this)
            mediaFile(1)
            val (record, _) = backup(me, now, needs = listOf(1, 2))
            assertEquals(emptyList<DriveItem>(), plan(this, stem(record)))
        }
        // Its record can't be read.
        Folder().apply {
            old(this)
            val (record, _) = backup(me, now)
            records[record!!.id] = null
            assertEquals(emptyList<DriveItem>(), plan(this, stem(record)))
        }
        // It was made by another phone.
        Folder().apply {
            old(this)
            val (record, _) = backup(other, now)
            assertEquals(emptyList<DriveItem>(), plan(this, stem(record)))
        }
    }

    @Test
    fun `of my complete backups, 7 daily, 4 weekly and 6 monthly stay, the newest always, records before their zips`() {
        val folder = Folder()
        val made = (0 until 200).map { now.minus(Duration.ofDays(it.toLong())).minus(Duration.ofHours(it % 5L)) }
        val parts = made.associateWith { folder.backup(me, it) }
        val current = stem(parts.getValue(made.first()).first)

        val trash = plan(folder, current)

        val kept = BackupRetention.keep(made, { it }, zone)
        assertTrue(kept.size in 11..17)
        val expected = (made - kept).flatMap { listOf(parts.getValue(it).first!!, parts.getValue(it).second!!) }
        assertEquals(expected.map { it.id }.toSet(), trash.map { it.id }.toSet())
        for (at in made - kept) {
            val (record, zip) = parts.getValue(at)
            assertTrue("the record goes before its zip", trash.indexOf(record) < trash.indexOf(zip))
        }
        assertFalse(trash.any { it.id in parts.getValue(made.first()).toList().map { item -> item!!.id } })
    }

    @Test
    fun `the newest complete backup stays even when the one just uploaded is older (a clock set back)`() {
        val folder = Folder()
        val (newestRecord, newestZip) = folder.backup(me, now.plus(Duration.ofDays(3)))
        val (record, zip) = folder.backup(me, now)
        val trash = plan(folder, stem(record))
        assertTrue(trash.none { it.id in setOf(newestRecord!!.id, newestZip!!.id, record!!.id, zip!!.id) })
    }

    @Test
    fun `another phone's backups are never removed, however old or many`() {
        val folder = Folder()
        val theirs = (1..120).flatMap { folder.backup(other, now.minus(Duration.ofDays(it.toLong()))).toList() }
        // Files that look like mine in one way but are not mine in another:
        val myTagTheirProperties = folder.backup(me, now.minus(Duration.ofDays(400)), properties = other.id).toList()
        val myPropertiesTheirTag = folder.backup(other, now.minus(Duration.ofDays(401)), properties = me.id).toList()
        val theirRecordContent = folder.backup(me, now.minus(Duration.ofDays(402)), recordDevice = other).toList()
        val orphansOfTheirs = listOf(
            folder.backup(other, now.minus(Duration.ofDays(403)), withRecord = false).second,
            folder.backup(other, now.minus(Duration.ofDays(404)), withZip = false).first,
        )
        (1..30).forEach { folder.backup(me, now.minus(Duration.ofDays(it * 10L))) }
        val (record, _) = folder.backup(me, now)

        val trash = plan(folder, stem(record)).map { it.id }.toSet()

        assertTrue("my old ones do go", trash.isNotEmpty())
        val untouchable = (theirs + myTagTheirProperties + myPropertiesTheirTag + theirRecordContent + orphansOfTheirs).map { it!!.id }
        assertEquals(emptySet<String>(), trash.intersect(untouchable.toSet()))
    }

    @Test
    fun `files that are not the app's, or not in its folders, are never touched`() {
        val folder = Folder()
        val old = now.minus(Duration.ofDays(900))
        val strangers = listOf(
            folder.item("notes.txt", created = old),
            folder.item("remember-daily-20200101-000000.zip", created = old), // no installation in the name
            folder.item("remember-daily-20200101-000000-0123456.zip", created = old), // a tag one character short
            folder.item("Remember-daily-20200101-000000-01234567.zip", created = old),
            folder.item("remember-daily-20200101-000000-01234567.zip.bak", created = old),
            folder.item("remember-daily-20200101-000000-01234567.zip", created = old, type = DriveApi.FolderType), // a folder
            folder.item("remember-daily-20200102-000000-01234567.zip", parent = "elsewhere", created = old), // not in the folder
        )
        folder.folder += strangers
        val mediaStrangers = listOf(
            folder.item("photo.jpg", "media-folder", created = old),
            folder.item(sha(9).uppercase(), "media-folder", created = old),
            folder.item(sha(8), "elsewhere", created = old),
            folder.item(sha(7), "media-folder", created = old, type = DriveApi.FolderType),
        )
        folder.media += mediaStrangers
        (1..40).forEach { folder.backup(me, now.minus(Duration.ofDays(it * 7L))) }
        val (record, _) = folder.backup(me, now)

        val trash = plan(folder, stem(record)).map { it.id }.toSet()

        assertTrue(trash.isNotEmpty())
        assertEquals(emptySet<String>(), trash.intersect((strangers + mediaStrangers).map { it.id }.toSet()))
        assertTrue(trash.all { id -> folder.folder.any { it.id == id && "folder" in it.parents } || folder.media.any { it.id == id && "media-folder" in it.parents } })
    }

    @Test
    fun `half an upload is removed only when it is mine, more than a day old, and not the one being uploaded`() {
        val folder = Folder()
        val oldZip = folder.backup(me, now.minus(Duration.ofDays(5)), withRecord = false).second!!
        val oldRecord = folder.backup(me, now.minus(Duration.ofDays(6)), withZip = false).first!!
        val youngZip = folder.backup(me, now.minus(Duration.ofHours(20)), withRecord = false).second!!
        val theirOldZip = folder.backup(other, now.minus(Duration.ofDays(5)), withRecord = false).second!!
        val noAge = folder.item("remember-daily-20261101-000000-${me.tag}.zip").copy(createdTime = null).also { folder.folder += it }
        // Both halves there, but the zip is not what its record names: never complete, never removed by itself.
        val mismatched = folder.backup(me, now.minus(Duration.ofDays(7)), zipSha256 = "e".repeat(64)).toList()
        val (record, _) = folder.backup(me, now)

        val trash = plan(folder, stem(record)).map { it.id }

        assertEquals(listOf(oldZip.id, oldRecord.id).sorted(), trash.sorted())
        assertFalse(youngZip.id in trash || theirOldZip.id in trash || noAge.id in trash || mismatched.any { it!!.id in trash })
    }

    @Test
    fun `a picture or recording is removed only when no record needs it, it is old, and every record could be read`() {
        fun setUp(): Pair<Folder, String> {
            val folder = Folder()
            (1..9).forEach { folder.mediaFile(it) }
            folder.mediaFile(10, created = now.minus(Duration.ofHours(23))) // young
            folder.mediaFile(11, name = "not-a-sha256") // not the app's name
            // My old backups, dropped by retention: they alone need 1 and 2.
            folder.backup(me, now.minus(Duration.ofDays(400)), needs = listOf(1, 2))
            folder.backup(me, now.minus(Duration.ofDays(401)), needs = listOf(1))
            // Another phone's backup needs 3; another phone's upload in progress (record there, zip not yet) needs 4.
            folder.backup(other, now.minus(Duration.ofDays(500)), needs = listOf(3))
            folder.backup(other, now.minus(Duration.ofDays(2)), needs = listOf(4), withZip = false)
            // My kept backup from yesterday needs 5; the one just uploaded needs 6. A backup for every day of the last
            // 200 days, so the retention drops the two old ones above.
            folder.backup(me, now.minus(Duration.ofDays(1)), needs = listOf(5))
            (2..200).forEach { folder.backup(me, now.minus(Duration.ofDays(it.toLong()))) }
            val (record, _) = folder.backup(me, now, needs = listOf(6))
            // 7, 8, 9 and 10 are needed by nobody.
            return folder to stem(record)
        }

        val (folder, current) = setUp()
        val trashedMedia = plan(folder, current).filter { it in folder.media }.map { it.name }.toSet()
        assertEquals(setOf(sha(1), sha(2), sha(7), sha(8), sha(9)), trashedMedia)

        // One record that can't be read: it might need any picture, so none goes.
        val (unreadable, current2) = setUp()
        unreadable.backup(other, now.minus(Duration.ofDays(30))).first!!.let { unreadable.records[it.id] = null }
        assertTrue(plan(unreadable, current2).none { it in unreadable.media })
    }

    @Test
    fun `a record uploaded twice never takes the zip of a kept backup with it`() {
        val folder = Folder()
        val (first, zip) = folder.backup(me, now.minus(Duration.ofDays(1)))
        // The same record again (an upload whose answer was lost, sent once more).
        val again = first!!.copy(id = "again").also { folder.folder += it }
        folder.records[again.id] = folder.records.getValue(first.id)
        val (record, _) = folder.backup(me, now)

        val trash = plan(folder, stem(record))

        assertFalse("the shared zip stays", zip!!.id in trash.map { it.id })
        assertTrue("at most the extra record goes", trash.map { it.id }.toSet() in setOf(emptySet(), setOf(first.id), setOf(again.id)))
        assertEquals(2, DriveRetention.complete(folder.contents().copy(folder = folder.folder.filter { it.id !in trash.map { t -> t.id } })).size)
    }

    @Test
    fun `Drive's MD5 decides where it reports no SHA-256, and a file with neither never counts`() {
        val folder = Folder()
        folder.mediaFile(1)
        val (record, zip) = folder.backup(me, now, needs = listOf(1))
        fun withZip(item: DriveItem) = folder.contents().copy(folder = folder.folder.map { if (it.id == zip!!.id) item else it })

        assertEquals(1, DriveRetention.complete(withZip(zip!!.copy(sha256Checksum = null))).size)
        assertEquals(0, DriveRetention.complete(withZip(zip.copy(sha256Checksum = null, md5Checksum = "0".repeat(32)))).size)
        assertEquals(0, DriveRetention.complete(withZip(zip.copy(sha256Checksum = null, md5Checksum = null))).size)
        assertEquals(0, DriveRetention.complete(withZip(zip.copy(size = "101"))).size)
        assertEquals(stem(record), DriveRetention.complete(folder.contents()).single().stem)
    }

    @Test
    fun `the check is tied to the zip this run uploaded, not only to its name`() {
        val folder = Folder()
        (1..40).forEach { folder.backup(me, now.minus(Duration.ofDays(it * 3L))) }
        val (record, _) = folder.backup(me, now)
        // A complete backup with the same name but another zip (two local backups named alike): nothing goes.
        assertEquals(emptyList<DriveItem>(), plan(folder, stem(record), sha256 = "a".repeat(64)))
        assertTrue(plan(folder, stem(record)).isNotEmpty())
    }

    @Test
    fun `a phone whose clock runs ahead takes nothing another phone is uploading right now`() {
        val folder = Folder()
        // By Drive's clock: another phone's upload in progress (its pictures there, its record not yet), half an
        // upload of mine from 3 hours ago, and one picture nobody needs since 25 hours.
        folder.mediaFile(1, created = now.minus(Duration.ofMinutes(5)))
        folder.mediaFile(2, created = now.minus(Duration.ofHours(3)))
        val unneeded = folder.mediaFile(3, created = now.minus(Duration.ofHours(25)))
        val myHalf = folder.backup(me, now.minus(Duration.ofHours(3)), withRecord = false).second!!
        (1..40).forEach { folder.backup(me, now.minus(Duration.ofDays(it * 3L))) }
        val (record, _) = folder.backup(me, now) // just uploaded: Drive made it "now"

        for (phoneNow in listOf(now, now.plus(Duration.ofDays(3)), now.plus(Duration.ofDays(400)))) {
            val trash = plan(folder, stem(record), phoneNow = phoneNow).map { it.id }
            val young = folder.media.filter { it.name == sha(1) || it.name == sha(2) }.map { it.id } + myHalf.id
            assertTrue("phone at $phoneNow", young.none { it in trash })
            assertTrue("phone at $phoneNow", unneeded.id in trash)
        }
        // A phone clock behind Drive's only makes files look younger: nothing more goes.
        val behind = plan(folder, stem(record), phoneNow = now.minus(Duration.ofDays(2))).map { it.id }
        assertFalse(unneeded.id in behind)
    }

    @Test
    fun `a backup I moved out of the folder keeps its pictures, and a half left behind is not taken for a cut-off upload`() {
        val folder = Folder()
        (1..6).forEach { folder.mediaFile(it) }
        // An old backup of mine that I moved, record and zip, to a folder of my own to keep it: it needs 1 and 2.
        val (keptRecord, keptZip) = folder.backup(me, now.minus(Duration.ofDays(300)), needs = listOf(1, 2))
        folder.moveAway(keptRecord!!)
        folder.moveAway(keptZip!!)
        // Of another old one I moved only the record; its zip stays in the backup folder. It needs 3.
        val (movedRecord, zipLeft) = folder.backup(me, now.minus(Duration.ofDays(310)), needs = listOf(3))
        folder.moveAway(movedRecord!!)
        // A record Drive lists in the folder but with other parents (an odd answer): it still protects 4.
        folder.backup(me, now.minus(Duration.ofDays(320)), needs = listOf(4)).first!!.let { odd ->
            folder.folder[folder.folder.indexOf(odd)] = odd.copy(parents = listOf("somewhere"))
        }
        (1..200).forEach { folder.backup(me, now.minus(Duration.ofDays(it.toLong()))) }
        val (record, _) = folder.backup(me, now)

        val trash = plan(folder, stem(record)).map { it.id }

        assertTrue(trash.isNotEmpty())
        assertFalse(zipLeft!!.id in trash)
        assertEquals(setOf(sha(5), sha(6)), folder.media.filter { it.id in trash }.map { it.name }.toSet())
        assertTrue(folder.elsewhere.none { it.id in trash })
        assertTrue(trash.all { id -> folder.folder.any { it.id == id && "folder" in it.parents } || folder.media.any { it.id == id && "media-folder" in it.parents } })

        // A moved record that can't be read: no picture or recording is removed at all.
        folder.records[movedRecord.id] = null
        val unread = plan(folder, stem(record)).map { it.id }
        assertTrue(folder.media.none { it.id in unread })
    }
}
