package ai.tahadeab.aravision.core.inference

import android.app.ActivityManager
import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlin.math.max

/**
 * On-device AraDegDoc VLM 2B runtime backed by the statically cross-compiled arm64-v8a
 * `libllama_mtmd.so` binary in `nativeLibraryDir` (Android 10-15 W^X compliant).
 *
 * Enforces a strict Single-Model-In-Memory lifecycle: callers provide a `releaseDetector`
 * hook (e.g. `NcnnYoloSegDetector.releaseActive()`) invoked before every VLM process launch
 * so NCNN and llama.cpp never compete for RAM.
 */
class AraDegDocRuntime(
    private val nativeLibDir: File,
    private val modelsDir: File,
    private val cacheDir: File,
    private val timeoutSeconds: Long = 180L,
    private val expectedModelSize: Long = EXPECTED_MODEL_Q4_BYTES,
    private val expectedMmprojSize: Long = EXPECTED_MMPROJ_BYTES,
    private val releaseDetector: () -> Unit = {},
) {
    val binaryFile: File get() = File(nativeLibDir, BINARY_NAME)

    fun isEngineAvailable(): Boolean = binaryFile.isFile && binaryFile.canExecute()

    fun areModelsReady(): Boolean {
        val model = File(modelsDir, MODEL_Q4_FILENAME)
        val mmproj = File(modelsDir, MMPROJ_FILENAME)
        if (!model.isFile || !mmproj.isFile) return false
        if (model.length() != expectedModelSize || mmproj.length() != expectedMmprojSize) return false
        val marker = File(modelsDir, ".verified_sha256")
        if (!marker.isFile || marker.length() !in 1L..4096L) return false
        return runCatching { marker.readText(Charsets.UTF_8) }.getOrNull() ==
            ai.tahadeab.aravision.core.common.VlmManifest.expectedMarker
    }

    fun canRunVlm(): Boolean = isEngineAvailable() && areModelsReady()

    fun runPrompt(imageBytes: ByteArray, prompt: String, maxTokens: Int = 512): String {
        require(imageBytes.isNotEmpty() && maxTokens in 1..4096)
        require(prompt.isNotBlank() && prompt.length <= 16_384 && '\u0000' !in prompt)
        // Instances are created by several screens. A per-instance monitor permits concurrent models.
        if (!inferenceSlot.tryAcquire(timeoutSeconds, TimeUnit.SECONDS)) {
            throw IllegalStateException("Inference queue timeout")
        }
        try {
            return runExclusive(imageBytes, prompt, maxTokens)
        } finally { inferenceSlot.release() }
    }

    // mtmd rejects the completion-only display-prompt switch.
    internal fun mtmdCommand(image: File, prompt: String, tokens: Int, threads: Int) = listOf(
        binaryFile.absolutePath,
        "-m", File(modelsDir, MODEL_Q4_FILENAME).absolutePath,
        "--mmproj", File(modelsDir, MMPROJ_FILENAME).absolutePath,
        "--image", image.absolutePath,
        "--jinja", "--chat-template", DIRECT_TEMPLATE,
        "-p", prompt, "-n", tokens.toString(), "--temp", "0.0", "-t", threads.toString(),
    )

    private fun runExclusive(imageBytes: ByteArray, prompt: String, maxTokens: Int): String {
        check(isEngineAvailable()) { "Native engine ($BINARY_NAME) unavailable" }
        check(areModelsReady()) { "AraDegDoc VLM model pack not verified" }

        // Single-Model-In-Memory: unload active YOLO11n-seg detector before launching VLM process.
        releaseDetector()

        val tmpDir = File(cacheDir, "vlm_infer").apply { mkdirs() }
        val imageFile = File(tmpDir, "page_${System.nanoTime()}.jpg")
        val threads = max(2, minOf(Runtime.getRuntime().availableProcessors() - 1, 6))

        val process = try {
            imageFile.writeBytes(imageBytes)
            ProcessBuilder(mtmdCommand(imageFile, prompt, maxTokens, threads))
                .redirectErrorStream(false)
                .start()
        } catch (e: Exception) {
            imageFile.delete()
            throw e
        }

        return directAnswer(awaitProcess(process, timeoutSeconds, imageFile))
    }

    fun ocr(imageBytes: ByteArray): String = runPrompt(
        imageBytes,
        "Transcribe all visible Arabic and English text faithfully from this document image. Preserve line breaks and reading order.",
        maxTokens = 768,
    )

    fun askDocument(imageBytes: ByteArray, question: String): String {
        require(question.isNotBlank()) { "Question must not be blank" }
        return runPrompt(
            imageBytes,
            "Answer the following question strictly using this document image. Reply in the same language as the question.\nQuestion: $question",
            maxTokens = 384,
        )
    }

    fun summarize(imageBytes: ByteArray, arabic: Boolean): String = runPrompt(
        imageBytes,
        if (arabic) "لخّص هذا المستند في 3 نقاط واضحة ومختصرة باللغة العربية."
        else "Summarize this document in 3 concise, clear bullet points in English.",
        maxTokens = 320,
    )

    fun translate(imageBytes: ByteArray, toArabic: Boolean): String = runPrompt(
        imageBytes,
        if (toArabic) "Translate all visible text in this document into natural, accurate Arabic."
        else "Translate all visible text in this document into natural, accurate English.",
        maxTokens = 640,
    )

    fun extractTableJson(imageBytes: ByteArray): String = runPrompt(
        imageBytes,
        "Extract any table or receipt rows and totals as a valid JSON array of objects only. No markdown fences.",
        maxTokens = 640,
    )

    companion object {
        private val inferenceSlot = java.util.concurrent.Semaphore(1, true)
        const val BINARY_NAME: String = "libllama_mtmd.so"
        const val MODEL_Q4_FILENAME: String = "aradegdoc-vlm-2b-Q4_K_M.gguf"
        const val MMPROJ_FILENAME: String = "mmproj-aradegdoc-vlm-2b-f16.gguf"
        const val EXPECTED_MODEL_Q4_BYTES: Long = 1285213152L
        const val EXPECTED_MMPROJ_BYTES: Long = 668226592L
        const val MIN_RECOMMENDED_RAM_GB: Double = 2.2
        private const val DIRECT_TEMPLATE =
            "{% for m in messages %}<|im_start|>{{ m.role }}\n{{ m.content }}<|im_end|>\n{% endfor %}" +
            "{% if add_generation_prompt %}<|im_start|>assistant\n<think>\n\n</think>\n\n{% endif %}"

        internal fun directAnswer(output: String): String {
            val answer = output.trim()
            check(answer.isNotEmpty() && !answer.startsWith("<think>", ignoreCase = true)) {
                "No direct model answer"
            }
            return answer
        }

        const val MAX_STREAM_BYTES: Int = 256 * 1024

        /**
         * Drains stdout and stderr concurrently on daemon threads with a hard cap (256 KB each)
         * before waiting for exit, preventing pipe deadlocks and enforcing real timeouts.
         */
        fun awaitProcess(
            process: Process,
            timeoutSeconds: Long,
            tempFile: File? = null,
            maxBytes: Int = MAX_STREAM_BYTES,
        ): String {
            val stdoutBuf = ByteArrayOutputStream()
            var outputComplete = false
            val outThread = Thread({ outputComplete = readCapped(process.inputStream, stdoutBuf, maxBytes) }, "vlm-stdout").apply {
                isDaemon = true
                start()
            }
            val errThread = Thread({ readCapped(process.errorStream, null, 0) }, "vlm-stderr").apply {
                isDaemon = true
                start()
            }
            try {
                val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
                if (!finished) {
                    process.destroyForcibly()
                    outThread.join(1000L)
                    errThread.join(1000L)
                    throw IllegalStateException("AraDegDoc VLM timed out after ${timeoutSeconds}s")
                }
                outThread.join(1000L)
                errThread.join(1000L)
                check(!outThread.isAlive && outputComplete) { "Incomplete VLM response" }
                val stdout = stdoutBuf.toString(Charsets.UTF_8.name()).trim()
                // Native stderr can contain document text. Keep it out of exceptions and logs.
                check(process.exitValue() == 0) { "VLM exit ${process.exitValue()}" }
                return stdout
            } catch (e: InterruptedException) {
                process.destroyForcibly()
                outThread.join(500L)
                errThread.join(500L)
                Thread.currentThread().interrupt()
                throw e
            } finally {
                process.destroyForcibly()
                tempFile?.delete()
            }
        }

        // Drain both pipes to EOF even on overflow. Never accept a truncated financial answer.
        private fun readCapped(stream: InputStream, target: ByteArrayOutputStream?, maxBytes: Int): Boolean =
            try {
                stream.use {
                    val buf = ByteArray(8192)
                    var remaining = maxBytes
                    var complete = true
                    while (true) {
                        val n = it.read(buf)
                        if (n < 0) break
                        if (n > remaining) complete = false
                        val copied = minOf(n, remaining.coerceAtLeast(0))
                        if (copied > 0) target?.write(buf, 0, copied)
                        remaining -= copied
                    }
                    complete
                }
            } catch (_: java.io.IOException) {
                false
            }

        fun availableRamGb(context: Context): Double {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 0.0
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            return info.availMem.toDouble() / (1024.0 * 1024.0 * 1024.0)
        }
    }
}
