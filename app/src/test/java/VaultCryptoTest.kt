package ai.tahadeab.aravision

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator

class VaultCryptoTest {
    private fun generateTestKey() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test
    fun roundTripEncryptAndDecryptMatchesOriginalBytes() {
        val key = generateTestKey()
        val plain = File.createTempFile("vault-plain-", ".bin")
        val enc = File.createTempFile("vault-enc-", ".bin")
        val dec = File.createTempFile("vault-dec-", ".bin")
        try {
            val data = "Confidential passport scan bytes 1234567890".toByteArray()
            plain.writeBytes(data)

            VaultCrypto.encryptFile(plain, enc, key)
            assertTrue(VaultCrypto.isEncrypted(enc))
            assertFalse(enc.readBytes().contentEquals(data))

            VaultCrypto.decryptFile(enc, dec, key)
            assertArrayEquals(data, dec.readBytes())
        } finally {
            plain.delete()
            enc.delete()
            dec.delete()
        }
    }

    @Test(expected = AEADBadTagException::class)
    fun tamperedCiphertextThrowsAeadBadTagException() {
        val key = generateTestKey()
        val plain = File.createTempFile("vault-plain-", ".bin")
        val enc = File.createTempFile("vault-enc-", ".bin")
        val dec = File.createTempFile("vault-dec-", ".bin")
        try {
            plain.writeBytes("Top secret vault document payload".toByteArray())
            VaultCrypto.encryptFile(plain, enc, key)

            val bytes = enc.readBytes()
            bytes[bytes.lastIndex] = (bytes[bytes.lastIndex].toInt() xor 0xFF).toByte()
            enc.writeBytes(bytes)

            VaultCrypto.decryptFile(enc, dec, key)
        } finally {
            plain.delete()
            enc.delete()
            dec.delete()
        }
    }

    @Test fun retryingTransitionPreservesOriginalBytes() {
        val key = generateTestKey()
        val source = File.createTempFile("vault-retry-", ".jpg")
        try {
            val original = "sample document".toByteArray()
            source.writeBytes(original)
            repeat(2) { VaultCrypto.encryptInPlace(source, key) }
            assertTrue(VaultCrypto.isEncrypted(source))
            repeat(2) { VaultCrypto.decryptInPlace(source, key) }
            assertArrayEquals(original, source.readBytes())
        } finally { source.delete() }
    }
}
