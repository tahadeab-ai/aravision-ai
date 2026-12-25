package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.opencv.DetectorModels
import ai.tahadeab.aravision.core.opencv.NcnnYoloSegDetector
import ai.tahadeab.aravision.core.opencv.Preset
import ai.tahadeab.aravision.core.opencv.QualityAdvisor
import ai.tahadeab.aravision.core.opencv.detectBitmap
import ai.tahadeab.aravision.core.opencv.enhance
import ai.tahadeab.aravision.core.pdf.PdfOptions
import ai.tahadeab.aravision.core.pdf.createPdf
import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.os.Debug
import android.os.SystemClock
import java.io.File

/**
 * On-device performance benchmark harness for real hardware measurements (e.g. Galaxy Note 10).
 * Produces a ready-to-paste Markdown table for `docs/PERFORMANCE.md`.
 */
object OnDeviceBenchmark {
    data class Report(
        val deviceModel: String,
        val abi: String,
        val totalRamMb: Long,
        val processPssMb: Long,
        val eraseHandwritingMs: Long,
        val qualityAdvisorMs: Long,
        val yoloSegMs: Long?,
        val pdf10PageMs: Long,
    ) {
        fun toMarkdown(): String = buildString {
            appendLine("### Device Benchmark — $deviceModel")
            appendLine("| Metric | Value |")
            appendLine("|---|---|")
            appendLine("| ABI | `$abi` |")
            appendLine("| Device RAM | $totalRamMb MiB |")
            appendLine("| Process PSS RAM | $processPssMb MiB |")
            appendLine("| `ERASE_HANDWRITING` (1080p) | $eraseHandwritingMs ms |")
            appendLine("| `QualityAdvisor` (1080p downsampled) | $qualityAdvisorMs ms |")
            appendLine("| `YOLO11n-seg v1.1.0` NCNN | ${yoloSegMs?.let { "$it ms" } ?: "Not downloaded"} |")
            appendLine("| 10-page PDF generation | $pdf10PageMs ms |")
        }
    }

    suspend fun run(context: Context): Report {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        val totalRamMb = memInfo.totalMem / (1024L * 1024L)

        // Create a synthetic 1080p page (1080x1920)
        val synthetic = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(synthetic)
        canvas.drawColor(Color.WHITE)
        val paint = Paint().apply { color = Color.DKGRAY; textSize = 36f }
        for (y in 80 until 1840 step 90) {
            canvas.drawLine(80f, y.toFloat(), 1000f, y.toFloat(), paint)
        }

        val workDir = File(context.cacheDir, "bench").apply { mkdirs() }
        try {
            // 1. ERASE_HANDWRITING
            val eraseStart = SystemClock.elapsedRealtime()
            val erased = enhance(synthetic, Preset.ERASE_HANDWRITING)
            val eraseMs = SystemClock.elapsedRealtime() - eraseStart
            erased.recycle()

            // 2. QualityAdvisor
            val qaStart = SystemClock.elapsedRealtime()
            QualityAdvisor.analyzeBitmap(synthetic)
            val qaMs = SystemClock.elapsedRealtime() - qaStart

            // 3. YOLO11n-seg NCNN (only if detector weights are downloaded)
            val yoloMs: Long? = runCatching {
                if (DetectorModels.status(context.filesDir).active) {
                    val detector = NcnnYoloSegDetector(context.filesDir, DetectorModels)
                    if (detector.isReady()) {
                        try {
                            val small = Bitmap.createScaledBitmap(synthetic, 320, 320, true)
                            try {
                                val yStart = SystemClock.elapsedRealtime()
                                detector.detectBitmap(small)
                                SystemClock.elapsedRealtime() - yStart
                            } finally {
                                small.recycle()
                            }
                        } finally {
                            detector.release()
                        }
                    } else null
                } else null
            }.getOrNull()

            // 4. 10-page PDF generation
            val sampleImg = File(workDir, "sample.jpg")
            sampleImg.outputStream().use { synthetic.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            val pdfOut = File(workDir, "bench10.pdf").apply { delete() }
            val sources = List(10) { sampleImg }
            val pdfStart = SystemClock.elapsedRealtime()
            createPdf(
                target = pdfOut,
                sources = sources,
                options = PdfOptions(),
                decode = { f, _ -> android.graphics.BitmapFactory.decodeFile(f.path) },
            )
            val pdfMs = SystemClock.elapsedRealtime() - pdfStart

            val pssMb = Debug.getPss() / 1024L

            return Report(
                deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
                abi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty(),
                totalRamMb = totalRamMb,
                processPssMb = pssMb,
                eraseHandwritingMs = eraseMs,
                qualityAdvisorMs = qaMs,
                yoloSegMs = yoloMs,
                pdf10PageMs = pdfMs,
            )
        } finally {
            synthetic.recycle()
            workDir.deleteRecursively()
        }
    }
}
