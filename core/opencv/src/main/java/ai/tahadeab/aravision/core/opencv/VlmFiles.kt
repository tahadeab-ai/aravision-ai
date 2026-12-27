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
    const val revision = "a0c8d4df"
    const val MODEL_Q4_FILENAME = ai.tahadeab.aravision.core.common.VlmManifest.MODEL_Q4_FILENAME
    const val MMPROJ_FILENAME = ai.tahadeab.aravision.core.common.VlmManifest.MMPROJ_FILENAME
    const val LORA_FILENAME = ai.tahadeab.aravision.core.common.VlmManifest.LORA_FILENAME
    const val MODEL_Q4_BYTES = ai.tahadeab.aravision.core.common.VlmManifest.MODEL_Q4_BYTES
    const val MMPROJ_BYTES = ai.tahadeab.aravision.core.common.VlmManifest.MMPROJ_BYTES
    const val LORA_BYTES = ai.tahadeab.aravision.core.common.VlmManifest.LORA_BYTES
    private const val VERIFIED_MARKER = ".verified_sha256"

    private const val BASE = "https://huggingface.co/tahadhiab/aradegdoc-vlm-gguf/resolve/a0c8d4df9b79db569781b8d1e9b368a4b6dc7457/"
    private val pins = ai.tahadeab.aravision.core.common.VlmManifest.pins
    private val expectedMarker = ai.tahadeab.aravision.core.common.VlmManifest.expectedMarker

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

    private fun valid(file: File, pin: ai.tahadeab.aravision.core.common.VlmManifest.Pin, job: Job): Boolean {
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

    /** Local-only recheck. Never fetch or replace a model as a side effect of verification. */
    @Synchronized fun verify(root: File, job: Job): Boolean {
        val dir = modelsDir(root)
        val marker = File(dir, VERIFIED_MARKER)
        for (pin in pins) {
            job.ensureActive()
            if (!valid(File(dir, pin.name), pin, job)) {
                Files.deleteIfExists(marker.toPath())
                return false
            }
        }
        job.ensureActive()
        writeMarker(dir)
        return isVerifiedInstalled(root)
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
        job.ensureActive()
        writeMarker(dir)
    }

    private fun writeMarker(dir: File) {
        val markerStage = File(dir, ".tmp-$VERIFIED_MARKER")
        check(markerStage.canonicalFile == markerStage.absoluteFile)
        markerStage.writeText(expectedMarker, Charsets.UTF_8)
        publish(markerStage, File(dir, VERIFIED_MARKER))
    }
}
