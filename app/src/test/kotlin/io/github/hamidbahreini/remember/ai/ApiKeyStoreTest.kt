package io.github.hamidbahreini.remember.ai

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.hamidbahreini.remember.data.entities.AiProvider
import io.github.hamidbahreini.remember.settings.AppLanguageManager
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.settings.SettingsBackup
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.security.GeneralSecurityException

/** My API keys are kept sealed, apart from the settings, and never end up in a backup (CLAUDE.md rule 2). */
@RunWith(RobolectricTestRunner::class)
class ApiKeyStoreTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val folder get() = File(context.noBackupFilesDir, ApiKeyStore.FolderName)
    private val key = "AIzaTestKey-0123456789abcdWXYZ"

    /** Android Keystore isn't there in host tests, so a stand-in that still changes every byte. */
    private object FakeCipher : SecretCipher {
        override fun seal(plain: ByteArray) = byteArrayOf(42) + plain.map { (it.toInt() xor 0x5A).toByte() }
        override fun open(sealed: ByteArray): ByteArray {
            if (sealed.firstOrNull() != 42.toByte()) throw GeneralSecurityException("not sealed by this cipher")
            return sealed.drop(1).map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
        }
    }

    private fun store() = ApiKeyStore(folder, FakeCipher)

    @Test
    fun `a key is saved sealed, read back, shown only by its last four characters, and removed`() = runBlocking {
        val store = store()
        assertNull(store.key(AiProvider.Gemini))
        store.save(AiProvider.Gemini, "  $key\n")
        assertEquals(key, store.key(AiProvider.Gemini))
        assertEquals(mapOf(AiProvider.Gemini to "WXYZ"), store.keyHints.value)
        // A new store (the next start of the app) reads the same key.
        assertEquals(key, store().key(AiProvider.Gemini))
        // The file doesn't hold the key as text.
        val bytes = File(folder, "gemini.key").readBytes()
        assertFalse(String(bytes, Charsets.ISO_8859_1).contains("AIza"))
        store.remove(AiProvider.Gemini)
        assertNull(store.key(AiProvider.Gemini))
        assertEquals(emptyMap<AiProvider, String>(), store.keyHints.value)
    }

    @Test
    fun `a blank key removes the saved one, and one that can't be opened counts as none`() = runBlocking {
        val store = store()
        store.save(AiProvider.Gemini, key)
        store.save(AiProvider.Gemini, "   ")
        assertNull(store.key(AiProvider.Gemini))
        folder.mkdirs()
        File(folder, "gemini.key").writeBytes(byteArrayOf(1, 2, 3)) // as if the Keystore key were gone
        assertNull(store.key(AiProvider.Gemini))
        assertFalse(File(folder, "gemini.key").exists())
    }

    @Test
    fun `the key is never in the settings that backups carry`() = runBlocking {
        store().save(AiProvider.Gemini, key)
        val settings = AppSettings(PreferenceDataStoreFactory.create { File(context.cacheDir, "settings-${System.nanoTime()}.preferences_pb") })
        settings.setAiPaidTier(true)
        val exported = SettingsBackup(settings, AppLanguageManager(context)).export().decodeToString()
        assertFalse(exported.contains(key))
        assertFalse(exported.contains("WXYZ"))
        // The key's folder is the one Android's own backup leaves out, and not where the app's backups read.
        assertEquals(context.noBackupFilesDir, folder.parentFile)
    }
}
