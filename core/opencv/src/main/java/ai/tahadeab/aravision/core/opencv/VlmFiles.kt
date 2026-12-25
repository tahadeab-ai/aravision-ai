package ai.tahadeab.aravision.core.opencv

import java.io.File
import java.io.IOException
import java.net.URL
import java.nio.file.Files
import java.security.MessageDigest
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive

internal class RangeIgnored : IOException()

object VlmFiles {
    const val MODEL_Q4_FILENAME = "aradegdoc-vlm-2b-Q4_K_M.gguf"
    const val MMPROJ_FILENAME = "mmproj-aradegdoc-vlm-2b-f16.gguf"
    const val LORA_FILENAME = "aradegdoc-vlm-2b-lora-f16.gguf"
    const val MODEL_Q4_BYTES = 1285213152L
    const val MMPROJ_BYTES = 668226592L
    const val LORA_BYTES = 21837184L
    private const val VERIFIED_MARKER = ".verified_sha256"

    private const val BASE = "https://huggingface.co/tahadhiab/aradegdoc-vlm-gguf/resolve/a0c8d4df9b79db569781b8d1e9b368a4b6dc7457/"
    private data class Pin(val name: String, val size: Long, val hash: String)
    private val pins = listOf(
        Pin(MODEL_Q4_FILENAME, MODEL_Q4_BYTES, "8ff02f88297a98277fcdd1e24de189a2dc4374ab64f7a30d8d6e8e8523de0839"),
        Pin(MMPROJ_FILENAME, MMPROJ_BYTES, "b556f18de1239d806dd91fea86df385d17951a682e6455e5b1e75554c7eb1bf2"),
        Pin(LORA_FILENAME, LORA_BYTES, "61f3a0abcfd73453395ae7f91afa4645cdab778f361d21833ebd74c166f32426"),
    )
    private val expectedMarker: String = pins.joinToString("\n") { "${it.name}:${it.size}:${it.hash}" }

    val total = pins.sumOf { it.size }

    /** Canonical single source of truth for AraDegDoc VLM weight storage. */
    fun modelsDir(root: File): File = File(root.canonicalFile, "models/aradegdoc").also {
        check(it.canonicalFile == it.absoluteFile)
    }

    /** Fast integrity check using exact pinned file sizes + verified SHA-256 marker. */
    fun isVerifiedInstalled(root: File): Boolean {
        val dir = runCatching { modelsDir(root) }.getOrNull() ?: return false
        val marker = File(dir, VERIFIED_MARKER)
        if (!marker.isFile || runCatching { marker.readText(Charsets.UTF_8) }.getOrNull() != expectedMarker) {
            return false
        }
        return pins.all { pin ->
            val f = File(dir, pin.name)
            f.isFile && f.length() == pin.size && f.canonicalFile == f.absoluteFile
        }
    }

    @Synchronized fun bytes(root: File): Long {
        val dir = modelsDir(root)
        return pins.sumOf { maxOf(File(dir, it.name).length(), File(dir, ".tmp-" + it.name).length()) }
    }

    @Synchronized fun delete(root: File) {
        val dir = modelsDir(root)
        Files.deleteIfExists(File(dir, VERIFIED_MARKER).toPath())
        for (pin in pins) for (prefix in listOf("", ".tmp-")) {
            Files.deleteIfExists(File(dir, prefix + pin.name).toPath())
        }
    }

    private fun valid(file: File, pin: Pin, job: Job): Boolean {
        if (file.length() != pin.size || file.canonicalFile != file.absoluteFile) return false
        val sha = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(131072)
            while (true) {
                job.ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                sha.update(buffer, 0, n)
            }
        }
        return sha.digest().joinToString("") { "%02x".format(it) } == pin.hash
    }

    @Synchronized fun install(root: File, job: Job, progress: (Long) -> Unit) {
        val dir = modelsDir(root)
        check(dir.mkdirs() || dir.isDirectory)
        var done = 0L
        for (pin in pins) {
            job.ensureActive()
            val target = File(dir, pin.name)
            if (!valid(target, pin, job)) {
                val stage = File(dir, ".tmp-" + pin.name)
                check(stage.canonicalFile == stage.absoluteFile)
                if (stage.length() > pin.size) Files.delete(stage.toPath())
                fun resume() {
                    var count = stage.length()
                    if (count == pin.size) return
                    fetch(URL(BASE + pin.name), count) { input ->
                        java.io.FileOutputStream(stage, true).use { out ->
                            val buffer = ByteArray(131072)
                            while (true) {
                                job.ensureActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                count += n
                                check(count <= pin.size)
                                out.write(buffer, 0, n)
                                progress(done + count)
                            }
                            out.fd.sync()
                        }
                    }
                }
                try { resume() } catch (_: RangeIgnored) {
                    Files.delete(stage.toPath())
                    resume()
                }
                if (stage.length() != pin.size) throw IOException()
                if (!valid(stage, pin, job)) {
                    Files.delete(stage.toPath())
                    error("SHA-256")
                }
                publish(stage, target)
            }
            done += pin.size
            progress(done)
        }
        val markerStage = File(dir, ".tmp-$VERIFIED_MARKER")
        markerStage.writeText(expectedMarker, Charsets.UTF_8)
        publish(markerStage, File(dir, VERIFIED_MARKER))
    }
}
