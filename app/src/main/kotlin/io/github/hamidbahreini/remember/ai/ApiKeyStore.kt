package io.github.hamidbahreini.remember.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.hamidbahreini.remember.data.entities.AiProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/** Seals and opens small secrets. */
interface SecretCipher {
    fun seal(plain: ByteArray): ByteArray

    /** Throws [GeneralSecurityException] if [sealed] can't be opened (for example the key is gone). */
    fun open(sealed: ByteArray): ByteArray
}

/**
 * AES-GCM with a key that lives in Android Keystore and never leaves it (CLAUDE.md rule 2). The sealed form is the
 * 12-byte IV followed by the ciphertext.
 */
class KeystoreCipher(private val alias: String = "remember-api-keys") : SecretCipher {
    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(Provider).apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, Provider)
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    override fun seal(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(Transformation).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return cipher.iv + cipher.doFinal(plain)
    }

    override fun open(sealed: ByteArray): ByteArray {
        if (sealed.size <= IvBytes) throw GeneralSecurityException("too short")
        val cipher = Cipher.getInstance(Transformation)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, IvBytes))
        return cipher.doFinal(sealed, IvBytes, sealed.size - IvBytes)
    }

    private companion object {
        const val Provider = "AndroidKeyStore"
        const val Transformation = "AES/GCM/NoPadding"
        const val IvBytes = 12
    }
}

/**
 * My API keys for the AI providers (SPEC §6.1), typed or pasted in Settings → AI.
 *
 * Each key is sealed with [SecretCipher] (Android Keystore) and kept in the app's no-backup folder, apart from the
 * settings file: backups never read it, and neither does Android's own backup (CLAUDE.md rule 2). A key is never
 * logged. A key that can no longer be opened (Keystore cleared) counts as no key, so I just type it again.
 */
@Singleton
class ApiKeyStore(private val folder: File, private val cipher: SecretCipher) {

    @Inject
    constructor(@ApplicationContext context: Context) : this(File(context.noBackupFilesDir, FolderName), KeystoreCipher())

    private val hints = MutableStateFlow<Map<AiProvider, String>?>(null)

    /** For each provider with a key: its last four characters, to show which key is saved. Null until read. */
    val keyHints: StateFlow<Map<AiProvider, String>?> = hints.asStateFlow()

    /** The key for [provider], or null if none is saved. */
    suspend fun key(provider: AiProvider): String? = withContext(Dispatchers.IO) {
        val file = fileOf(provider)
        if (!file.isFile) return@withContext null
        try {
            cipher.open(file.readBytes()).decodeToString()
        } catch (_: GeneralSecurityException) {
            file.delete()
            null
        } catch (_: IOException) {
            null
        }
    }

    /** Saves [key] for [provider] (surrounding spaces and line breaks are removed). Blank removes it. */
    suspend fun save(provider: AiProvider, key: String) {
        val clean = key.trim()
        if (clean.isEmpty()) return remove(provider)
        withContext(Dispatchers.IO) {
            folder.mkdirs()
            val file = fileOf(provider)
            val partial = File(folder, file.name + ".new")
            partial.writeBytes(cipher.seal(clean.toByteArray()))
            if (!partial.renameTo(file)) {
                partial.delete()
                throw IOException("Could not save the key")
            }
        }
        refresh()
    }

    suspend fun remove(provider: AiProvider) {
        withContext(Dispatchers.IO) { fileOf(provider).delete() }
        refresh()
    }

    /** Reads which keys are saved into [keyHints]. */
    suspend fun refresh() {
        hints.value = AiProvider.entries.mapNotNull { provider -> key(provider)?.let { provider to hintOf(it) } }.toMap()
    }

    private fun fileOf(provider: AiProvider) = File(folder, "${provider.code}.key")

    companion object {
        const val FolderName = "api-keys"

        /** The last four characters of [key], the only part of it the app ever shows. */
        fun hintOf(key: String): String = key.takeLast(4)
    }
}
