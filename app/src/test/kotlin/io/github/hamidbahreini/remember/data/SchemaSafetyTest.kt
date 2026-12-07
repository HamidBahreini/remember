package io.github.hamidbahreini.remember.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hamidbahreini.remember.data.db.Migrations
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/**
 * Guards for CLAUDE.md rule 1 ("never lose my data"). They fail the build when a schema change
 * comes without its schema file or its migration, or when destructive migration is used.
 */
@RunWith(RobolectricTestRunner::class)
class SchemaSafetyTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val schemaFolder = RememberDatabase::class.java.canonicalName!!

    /**
     * The identity hash of every schema version that has been installed on my phone with real data.
     * From then on that version is frozen: Room would silently rewrite its schema file if an entity
     * changed without a new version, and this list catches that.
     *
     * Version 1 is frozen since 2026-11-29: from that day I study in the dev app on my phone
     * (the first built-in lesson), so its database counts as real data (CLAUDE.md, "Testing on my phone").
     *
     * Version 2 (2026-12-01) has the same tables as version 1: its migration only changes the content of
     * French Word notes ("MyPhoto" moves into "Picture"), so the hash is the same.
     *
     * Version 3 (2026-12-01) adds one column to the presets: "mix new cards from sub-decks".
     *
     * Version 4 (2026-12-07, Phase 3) adds the AI tables and a note version's AI model. Frozen from the start, because
     * the dev app on my phone is treated like the real one (CLAUDE.md): a later change needs version 5.
     */
    private val SchemasOnMyPhone: Map<Int, String> = mapOf(
        1 to "3279ef34c5e919979e1d030c3d05d94a",
        2 to "3279ef34c5e919979e1d030c3d05d94a",
        3 to "ef199b6b8d6e03481d57b8c22552c944",
        4 to "133a3dfbd9414c22cdde24bfef407cdf",
    )

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), RememberDatabase::class.java)

    @Test
    fun `there is a committed schema file for every database version`() {
        val files = context.assets.list(schemaFolder).orEmpty().toSet()
        assertEquals((1..RememberDatabase.Version).map { "$it.json" }.toSet(), files)
    }

    @Test
    fun `the schema of a version that is already on my phone has not changed`() {
        for ((version, frozenHash) in SchemasOnMyPhone) {
            val schema = context.assets.open("$schemaFolder/$version.json").bufferedReader().use { it.readText() }
            val hash = Regex("\"identityHash\"\\s*:\\s*\"([0-9a-f]+)\"").find(schema)?.groupValues?.get(1)
            assertEquals(
                "Schema version $version is already in use on my phone and must not change. " +
                    "Undo the change to the entities, or raise RememberDatabase.Version and add a Migration.",
                frozenHash,
                hash,
            )
        }
    }

    @Test
    fun `there is a migration for every step between versions`() {
        val steps = Migrations.All.map { it.startVersion to it.endVersion }
        assertEquals((1 until RememberDatabase.Version).map { it to it + 1 }, steps)
    }

    @Test
    fun `a database made from each schema file opens and migrates to the current version`() {
        for (version in 1..RememberDatabase.Version) {
            val name = "schema-test-v$version.db"
            helper.createDatabase(name, version).close()
            // Room compares the migrated tables with the entities and throws if they differ.
            helper.runMigrationsAndValidate(name, RememberDatabase.Version, true, *Migrations.All).close()

            val db = Room.databaseBuilder(context, RememberDatabase::class.java, name).addMigrations(*Migrations.All).build()
            try {
                assertEquals(RememberDatabase.Version, db.openHelper.readableDatabase.version)
            } finally {
                db.close()
            }
        }
    }

    @Test
    fun `destructive migration is never used in the app code`() {
        // Unit tests run in the app module folder, so the sources can be read directly.
        val sources = File("src/main").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue("No sources found under ${File("src/main").absolutePath}", sources.size > 5)
        val offenders = sources.filter { file -> file.readLines().any { "fallbackToDestructive" in it && !it.trimStart().startsWith("*") && !it.trimStart().startsWith("//") } }
        assertEquals("Destructive migration would delete my data (CLAUDE.md rule 1)", emptyList<File>(), offenders)
    }
}
