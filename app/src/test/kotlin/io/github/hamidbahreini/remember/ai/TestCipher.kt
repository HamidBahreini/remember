package io.github.hamidbahreini.remember.ai

import java.security.GeneralSecurityException

/** Android Keystore isn't there in host tests, so a stand-in that still changes every byte. */
internal object TestCipher : SecretCipher {
    override fun seal(plain: ByteArray) = byteArrayOf(42) + plain.map { (it.toInt() xor 0x5A).toByte() }

    override fun open(sealed: ByteArray): ByteArray {
        if (sealed.firstOrNull() != 42.toByte()) throw GeneralSecurityException("not sealed by this cipher")
        return sealed.drop(1).map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
    }
}
