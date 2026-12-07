package io.github.hamidbahreini.remember.data

import io.github.hamidbahreini.remember.data.backup.BackupCheck
import io.github.hamidbahreini.remember.data.backup.BackupVerifier
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Checks a backup file on the computer with the very check a restore runs first ([BackupVerifier]: every file with its
 * size and SHA-256, SQLite's integrity check, the schema version, the row counts against the manifest):
 *
 * `REMEMBER_CHECK_BACKUP=/path/to/backup.zip ./gradlew :app:testDebugUnitTest --tests '*BackupFileCheckTest*' --rerun`
 *
 * Without the variable the test is skipped. The file is only read. The result and the manifest's counts are printed to
 * the test's output (in `app/build/test-results/`); the phone's name is not. A backup that keeps its media apart (a
 * daily backup) needs its media store, so this is for backups saved with "Back up now".
 */
@RunWith(RobolectricTestRunner::class)
class BackupFileCheckTest {
    @Test
    fun `the backup named by REMEMBER_CHECK_BACKUP passes the check a restore runs`() {
        val path = System.getenv("REMEMBER_CHECK_BACKUP")
        assumeTrue("REMEMBER_CHECK_BACKUP is not set", !path.isNullOrBlank())
        val file = File(path!!)
        val work = Files.createTempDirectory("backup-check").toFile()

        val check = BackupVerifier.check(file, work)

        if (check is BackupCheck.Valid) {
            val manifest = check.manifest
            println("backup check: valid")
            println("created ${manifest.createdAt} with ${manifest.appVersion}; schema ${manifest.schemaVersion}, format ${manifest.formatVersion}")
            println("counts ${manifest.counts}")
        } else {
            println("backup check: $check")
        }
        assertTrue("the backup does not pass the check: $check", check is BackupCheck.Valid)
    }
}
