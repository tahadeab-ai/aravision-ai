package ai.tahadeab.aravision.core.inference

import android.app.ActivityManager
import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.max

/**
 * On-device AraDegDoc VLM 2B runtime backed by the statically cross-compiled arm64-v8a
 * `libllama_mtmd.so` binary in `nativeLibraryDir` (Android 10-15 W^X compliant).
 *
 * Enforces a strict Single-Model-In-Memory lifecycle: callers provide a `releaseDetector`
 * hook invoked before every VLM process launch so NCNN and llama.cpp never compete for RAM.
 */
class AraDegDocRuntime(
    private val nativeLibDir: File,
    private val modelsDir: File,
    private val cacheDir: File,
    private val timeoutSeconds: Long = 180L,
    private val releaseDetector: () -> Unit = {},
) {
    val binaryFile: File get() = File(nativeLibDir, BINARY_NAME)

    fun isEngineAvailable(): Boolean = binaryFile.isFile && binaryFile.canExecute()

    fun areModelsReady(): Boolean =
        File(modelsDir, MODEL_Q4_FILENAME).let { it.isFile && it.length() > 0L } &&
            File(modelsDir, MMPROJ_FILENAME).let { it.isFile && it.length() > 0L }

    fun canRunVlm(): Boolean = isEngineAvailable() && areModelsReady()

    @Synchronized
    fun runPrompt(imageBytes: ByteArray, prompt: String, maxTokens: Int = 512): String {
        check(isEngineAvailable()) { "Native engine ($BINARY_NAME) unavailable" }
        val modelFile = File(modelsDir, MODEL_Q4_FILENAME)
        val mmprojFile = File(modelsDir, MMPROJ_FILENAME)
        check(modelFile.isFile && mmprojFile.isFile) { "AraDegDoc VLM model pack not verified" }

        // Single-Model-In-Memory: unload YOLO11n-seg detector before launching VLM process.
        releaseDetector()

        val tmpDir = File(cacheDir, "vlm_infer").apply { mkdirs() }
        val imageFile = File(tmpDir, "page_${System.currentTimeMillis()}.jpg")
        imageFile.writeBytes(imageBytes)
        val threads = max(2, minOf(Runtime.getRuntime().availableProcessors() - 1, 6))

        val process = try {
            ProcessBuilder(
                binaryFile.absolutePath,
                "-m", modelFile.absolutePath,
                "--mmproj", mmprojFile.absolutePath,
                "--image", imageFile.absolutePath,
                "-p", prompt,
                "-n", maxTokens.toString(),
                "--temp", "0.0",
                "-t", threads.toString(),
                "--no-display-prompt",
            )
                .redirectErrorStream(false)
                .start()
        } catch (e: Exception) {
            imageFile.delete()
            throw e
        }

        try {
            val stdout = process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                throw IllegalStateException("AraDegDoc VLM timed out after ${timeoutSeconds}s")
            }
            if (process.exitValue() != 0 && stdout.isBlank()) {
                val stderr = process.errorStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                throw IllegalStateException("VLM exit ${process.exitValue()}: ${stderr.take(240)}")
            }
            return stdout.trim()
        } finally {
            process.destroyForcibly()
            imageFile.delete()
        }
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
        const val BINARY_NAME: String = "libllama_mtmd.so"
        const val MODEL_Q4_FILENAME: String = "aradegdoc-vlm-2b-Q4_K_M.gguf"
        const val MMPROJ_FILENAME: String = "mmproj-aradegdoc-vlm-2b-f16.gguf"
        const val MIN_RECOMMENDED_RAM_GB: Double = 2.2

        fun availableRamGb(context: Context): Double {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 0.0
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            return info.availMem.toDouble() / (1024.0 * 1024.0 * 1024.0)
        }
    }
}
