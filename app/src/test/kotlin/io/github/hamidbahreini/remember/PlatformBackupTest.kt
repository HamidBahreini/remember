package io.github.hamidbahreini.remember

import android.content.pm.ApplicationInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.xmlpull.v1.XmlPullParser

/**
 * Platform backup must stay off (SPEC §3): the app makes its own backups, and API keys must
 * never leave the device (CLAUDE.md rule 2).
 */
@RunWith(RobolectricTestRunner::class)
class PlatformBackupTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun `allowBackup is false in the manifest`() {
        assertEquals(0, context.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
    }

    @Test
    fun `extraction rules exclude every storage area for cloud backup and device transfer`() {
        val expectedDomains = setOf(
            "root", "file", "database", "sharedpref", "external",
            "device_root", "device_file", "device_database", "device_sharedpref",
        )
        val excluded = mutableMapOf<String, MutableSet<String>>()
        val parser = context.resources.getXml(R.xml.data_extraction_rules)
        var section: String? = null
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                "cloud-backup", "device-transfer" -> section = parser.name
                "exclude" -> {
                    assertEquals(".", parser.getAttributeValue(null, "path"))
                    excluded.getOrPut(section!!) { mutableSetOf() } += parser.getAttributeValue(null, "domain")
                }
                "include" -> throw AssertionError("The extraction rules must not include anything")
            }
        }
        assertEquals(setOf("cloud-backup", "device-transfer"), excluded.keys)
        assertTrue(excluded.values.all { it == expectedDomains })
    }
}
