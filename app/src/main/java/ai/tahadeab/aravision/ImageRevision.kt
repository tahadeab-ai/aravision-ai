package ai.tahadeab.aravision

import java.io.File
import java.security.MessageDigest

/** Path and mtime are insufficient when an editor overwrites a page in place. */
internal class ImageRevision private constructor(private val digest: ByteArray, val text: String) {
    fun textFor(file: File): String? = text.takeIf { MessageDigest.isEqual(digest, hash(file)) }

    companion object {
        internal fun hash(file: File): ByteArray {
            val sha = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    sha.update(buffer, 0, n)
                }
            }
            return sha.digest()
        }

        fun recognize(file: File, read: (File) -> String): ImageRevision {
            val before = hash(file)
            val result = ImageRevision(before, read(file))
            check(result.textFor(file) != null) { "Image changed during recognition" }
            return result
        }
    }
}
