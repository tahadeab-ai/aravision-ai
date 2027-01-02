package ai.tahadeab.aravision.core.inference

import java.io.File
import java.io.IOException
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive

/** The dictionary ships with the app. Only the pinned recognizer needs a network transfer. */
object SpatialFiles {
    const val revision = "14aaedcd75825982689ecf5cd64ab33ee083215a"
    const val total = 7998947L
    private const val url = "https://huggingface.co/PaddlePaddle/arabic_PP-OCRv5_mobile_rec_onnx/resolve/$revision/inference.onnx"
    internal const val modelHash = "799113ebf267fbe742deb99eb36e8d42c9ddc5291ceacf92add41b4d52a59110"
    internal const val dictHash = "8f239c13f6c8b1bdf15f332a65a05002ddd4d99b9286a4bfaf6f0327c36ebbec"
    private val names = listOf("arabic.onnx", "arabic.txt")

    private fun file(root: File, name: String): File = File(root.canonicalFile, "tessdata/$name").also {
        require(it.canonicalFile == it.absoluteFile)
    }

    internal fun checkHash(bytes: ByteArray, expected: String) {
        require(MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) } == expected)
    }

    private fun valid(f: File, size: Long, hash: String): Boolean {
        if (!f.isFile || f.length() != size) return false
        val digest = MessageDigest.getInstance("SHA-256")
        f.inputStream().buffered().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) } == hash
    }

    @Synchronized fun verified(root: File): Boolean = try {
        val dict = file(root, "arabic.txt")
        dict.length() in 1L..8192L && valid(dict, dict.length(), dictHash) &&
            valid(file(root, "arabic.onnx"), total, modelHash)
    } catch (_: IOException) { false }
      catch (_: IllegalArgumentException) { false }

    @Synchronized fun present(root: File) = names.any { file(root, it).exists() }

    @Synchronized fun delete(root: File) {
        names.forEach { Files.deleteIfExists(file(root, it).toPath()) }
    }

    @Synchronized fun install(root: File, dictionary: ByteArray, job: Job, progress: (Long) -> Unit) {
        job.ensureActive()
        val bytes = dictionary.decodeToString().replace("\r\n", "\n").removeSuffix("\n").encodeToByteArray()
        checkHash(bytes, dictHash)
        val model = file(root, "arabic.onnx")
        val dict = file(root, "arabic.txt")
        val dir = requireNotNull(model.parentFile)
        check(dir.mkdirs() || dir.isDirectory)
        val staged = File.createTempFile("reader-", ".part", dir)
        try {
            val download = !valid(model, total, modelHash)
            if (download) {
                downloadModel(URL(url), total, staged, job, progress)
                check(valid(staged, total, modelHash))
            }
            job.ensureActive()
            val stagedDict = File.createTempFile("symbols-", ".part", dir)
            try {
                stagedDict.writeBytes(bytes)
                Files.move(stagedDict.toPath(), dict.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
                if (download) Files.move(staged.toPath(), model.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
                progress(total)
            } finally { stagedDict.delete() }
        } finally { staged.delete() }
    }
}
