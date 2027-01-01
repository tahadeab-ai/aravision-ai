package ai.tahadeab.aravision.core.inference

import java.io.File
import java.io.IOException
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive

/** Optional MiniLM assets. Only fully verified files are ever made available for ranking. */
object MiniFiles {
    const val revision = "e8f8c211226b894fcb81acc59f3b34ba3efd5f42"
    private const val base = "https://huggingface.co/sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2/resolve/$revision/"
    private data class Pin(val local: String, val remote: String, val size: Long, val sha: String)
    private val pins = listOf(
        Pin("tokenizer.json", "tokenizer.json", 9081518L,
            "2c3387be76557bd40970cec13153b3bbf80407865484b209e655e5e4729076b8"),
        Pin("model.onnx", "onnx/model_qint8_arm64.onnx", 118412398L,
            "783fea82d71a58179b830a4dbd2d58447e640609e98eedf9ffa12622d375a672")
    )
    val total = pins.sumOf { it.size }
    private val writer = this
    @Volatile private var writing = false

    fun root(noBackupFilesDir: File) = File(noBackupFilesDir.canonicalFile, "mini")

    private fun path(root: File, name: String): File = File(root, name).also {
        check(it.canonicalFile == it.absoluteFile)
    }

    fun bytes(root: File) = pins.sumOf {
        maxOf(path(root, it.local).length(), path(root, it.local + ".part").length())
    }

    private fun valid(file: File, pin: Pin, job: Job?): Boolean {
        if (!file.isFile || file.length() != pin.size) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(131072)
            while (true) {
                job?.ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) } == pin.sha
    }

    fun verified(root: File): Boolean = !writing && try {
        pins.all { valid(path(root, it.local), it, null) } && !writing
    } catch (_: IOException) {
        false
    } catch (_: IllegalStateException) {
        false
    }

    fun clearIndex(root: File) = synchronized(writer) {
        for (suffix in listOf("", "-journal", "-wal", "-shm")) {
            Files.deleteIfExists(path(root, "index.db" + suffix).toPath())
        }
    }

    fun delete(root: File) = synchronized(writer) {
        writing = true
        try {
            clearIndex(root)
            for (pin in pins) for (suffix in listOf("", ".part")) {
                Files.deleteIfExists(path(root, pin.local + suffix).toPath())
            }
        } finally { writing = false }
    }

    fun install(root: File, job: Job, progress: (Long) -> Unit) = synchronized(writer) {
        job.ensureActive()
        check(root.canonicalFile == root.absoluteFile)
        check(root.mkdirs() || root.isDirectory)
        writing = true
        try {
            var done = 0L
            for (pin in pins) {
                job.ensureActive()
                val file = path(root, pin.local)
                val part = path(root, pin.local + ".part")
                if (!valid(file, pin, job)) {
                    if (part.length() > pin.size) Files.delete(part.toPath())
                    if (part.length() < pin.size) download(pin, part, job) { progress(done + it) }
                    if (part.length() != pin.size) throw IOException("Incomplete download")
                    if (!valid(part, pin, job)) {
                        Files.delete(part.toPath())
                        error("Invalid MiniLM asset digest")
                    }
                    job.ensureActive()
                    Files.move(part.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING)
                } else Files.deleteIfExists(part.toPath())
                done += pin.size
                progress(done)
            }
        } finally { writing = false }
    }

    private fun download(pin: Pin, part: File, job: Job, progress: (Long) -> Unit) {
        var location = URL(base + pin.remote)
        val offset = part.length()
        repeat(8) {
            job.ensureActive()
            if (location.protocol != "https" || location.userInfo != null) throw IOException("Invalid redirect")
            val connection = location.openConnection() as HttpsURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = 15000
                connection.readTimeout = 30000
                connection.setRequestProperty("Accept-Encoding", "identity")
                if (offset > 0) connection.setRequestProperty("Range", "bytes=$offset-")
                when (val code = connection.responseCode) {
                    301, 302, 303, 307, 308 -> location = URL(location,
                        connection.getHeaderField("Location") ?: throw IOException("Missing redirect"))
                    200, 206 -> {
                        val append = code == 206
                        if (append && connection.getHeaderField("Content-Range") !=
                            "bytes $offset-${pin.size - 1}/${pin.size}") throw IOException("Unexpected range")
                        var count = if (append) offset else 0L
                        connection.inputStream.use { input ->
                            java.io.FileOutputStream(part, append).use { output ->
                                val buffer = ByteArray(131072)
                                while (true) {
                                    job.ensureActive()
                                    val n = input.read(buffer)
                                    if (n < 0) break
                                    count += n
                                    check(count <= pin.size)
                                    output.write(buffer, 0, n)
                                    progress(count)
                                }
                                output.fd.sync()
                            }
                        }
                        return
                    }
                    else -> throw IOException("MiniLM HTTP $code")
                }
            } finally { connection.disconnect() }
        }
        throw IOException("Redirect limit")
    }
}
