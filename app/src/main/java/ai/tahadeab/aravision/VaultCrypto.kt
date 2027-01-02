package ai.tahadeab.aravision

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import kotlinx.coroutines.sync.withLock
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts and decrypts vaulted document files using AES/GCM/NoPadding (256-bit key, random
 * 12-byte IV prepended to ciphertext, 128-bit GCM authentication tag).
 *
 * Production calls use Android Keystore; JVM unit tests pass a local [SecretKey] overload.
 */
object VaultCrypto {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "aravision_vault_aes256_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val MAGIC_HEADER_LEN = 4
    private val MAGIC_HEADER = byteArrayOf('A'.code.toByte(), 'V'.code.toByte(), 'V'.code.toByte(), '1'.code.toByte())

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        gen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return gen.generateKey()
    }

    fun isEncrypted(file: File): Boolean {
        if (!file.isFile || file.length() < MAGIC_HEADER_LEN + IV_BYTES + 16) return false
        return file.inputStream().use { input ->
            val buf = ByteArray(MAGIC_HEADER_LEN)
            input.read(buf) == MAGIC_HEADER_LEN && buf.contentEquals(MAGIC_HEADER)
        }
    }

    fun encryptFile(input: File, output: File, key: SecretKey? = null) {
        val secretKey = key ?: getOrCreateKey()
        val iv = ByteArray(IV_BYTES)
        if (key != null) SecureRandom().nextBytes(iv)

        val cipher = Cipher.getInstance(TRANSFORMATION)
        if (key != null) {
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(TAG_BITS, iv))
        } else {
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        }
        val actualIv = cipher.iv
        require(actualIv.size == IV_BYTES) { "Unexpected GCM IV length: ${actualIv.size}" }

        val parent = requireNotNull(output.parentFile) { "Output must have a parent directory" }
        parent.mkdirs()
        val tmp = File.createTempFile("vault-enc-", ".part", parent)
        try {
            val plaintext = input.readBytes()
            val ciphertext = cipher.doFinal(plaintext)
            plaintext.fill(0)
            tmp.outputStream().use { out ->
                out.write(MAGIC_HEADER)
                out.write(actualIv)
                out.write(ciphertext)
                out.fd.sync()
            }
            Files.move(tmp.toPath(), output.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            tmp.delete()
        }
    }

    fun decryptFile(input: File, output: File, key: SecretKey? = null) {
        val secretKey = key ?: getOrCreateKey()
        val raw = input.readBytes()
        require(raw.size >= MAGIC_HEADER_LEN + IV_BYTES + 16) { "Encrypted file truncated" }
        val header = raw.copyOfRange(0, MAGIC_HEADER_LEN)
        require(header.contentEquals(MAGIC_HEADER)) { "Invalid vault file header" }
        val iv = raw.copyOfRange(MAGIC_HEADER_LEN, MAGIC_HEADER_LEN + IV_BYTES)
        val ciphertext = raw.copyOfRange(MAGIC_HEADER_LEN + IV_BYTES, raw.size)

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(TAG_BITS, iv))
        val plaintext = cipher.doFinal(ciphertext)

        val parent = requireNotNull(output.parentFile) { "Output must have a parent directory" }
        parent.mkdirs()
        val tmp = File.createTempFile("vault-dec-", ".part", parent)
        try {
            tmp.outputStream().use { out ->
                out.write(plaintext)
                out.fd.sync()
            }
            Files.move(tmp.toPath(), output.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            plaintext.fill(0)
            tmp.delete()
        }
    }

    /** Securely wipes and removes ephemeral decrypted vault files. */
    fun wipeDirectory(dir: File) {
        if (!dir.exists()) return
        dir.walkBottomUp().forEach { file ->
            if (file.isFile) {
                runCatching {
                    val zeros = ByteArray(minOf(file.length().toInt(), 65536).coerceAtLeast(1))
                    file.outputStream().use { it.write(zeros) }
                }
            }
            file.delete()
        }
    }

    /** Encrypts vaulted file in place on disk (atomic replace). */
    fun encryptInPlace(file: File, key: SecretKey? = null) {
        if (!file.isFile || isEncrypted(file)) return
        val tmp = File.createTempFile("vault-", ".enc", file.parentFile)
        try {
            encryptFile(file, tmp, key)
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { tmp.delete() }
    }

    /** Decrypts vaulted file in place on disk when moved back out of Vault. */
    fun decryptInPlace(file: File, key: SecretKey? = null) {
        if (!file.isFile || !isEncrypted(file)) return
        val tmp = File.createTempFile("vault-", ".dec", file.parentFile)
        try {
            decryptFile(file, tmp, key)
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { tmp.delete() }
    }

    /** Decrypts a vaulted file into an ephemeral cache file for unlocked viewing. */
    fun decryptToEphemeral(source: File, cacheDir: File, key: SecretKey? = null): File {
        if (!isEncrypted(source)) return source
        val dir = File(cacheDir, "vault_open").apply { mkdirs() }
        val ext = source.extension.ifBlank { "jpg" }
        val out = File(dir, "${source.nameWithoutExtension}.$ext")
        if (!out.isFile || out.lastModified() < source.lastModified()) {
            decryptFile(source, out, key)
        }
        return out
    }
}

internal val vaultTransition = kotlinx.coroutines.sync.Mutex()

/** Remain hidden on any interruption. A retry handles a mix of sealed and unsealed pages. */
internal suspend fun moveVaultDocuments(
    context: android.content.Context,
    dao: ai.tahadeab.aravision.core.database.LibraryDao,
    ids: Set<String>,
    seal: Boolean,
) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    vaultTransition.withLock {
        require(ids.isNotEmpty())
        val prefs = context.getSharedPreferences("workspace", 0)
        val hidden = prefs.getStringSet("private_ids", emptySet()).orEmpty().toSet()
        if (!seal) require(hidden.containsAll(ids))
        val root = File(context.filesDir, "scans")
        val files = ids.flatMap { id ->
            val pages = dao.pages(id)
            check(pages.isNotEmpty())
            pages.flatMap { page -> listOfNotNull(page.originalPath, page.processedPath) }
        }.distinct().map { checkedSource(root, it) }
        if (seal) {
            val mini = ai.tahadeab.aravision.core.inference.MiniFiles
            synchronized(mini) {
                mini.clearIndex(mini.root(context.noBackupFilesDir))
                check(prefs.edit().putStringSet("private_ids", hidden + ids).commit())
            }
        }
        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
            try {
                files.forEach { file ->
                    if (seal) VaultCrypto.encryptInPlace(file) else VaultCrypto.decryptInPlace(file)
                    check(file.isFile && VaultCrypto.isEncrypted(file) == seal)
                }
                if (!seal) check(prefs.edit().putStringSet("private_ids", hidden - ids).commit())
            } finally {
                VaultCrypto.wipeDirectory(File(context.cacheDir, "vault_open"))
            }
        }
    }
}
