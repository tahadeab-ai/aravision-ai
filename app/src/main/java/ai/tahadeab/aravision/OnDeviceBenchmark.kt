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

import android.os.PowerManager
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import kotlin.math.ceil

internal fun nearestRank(samples: List<Long>, percentile: Int): Long {
    require(samples.isNotEmpty() && percentile in 1..100)
    return samples.sorted()[ceil(percentile * samples.size / 100.0).toInt() - 1]
}

/** All fixture bytes and intermediate PDFs stay in a private, per-run cache directory. */
object OnDeviceBenchmark {
    data class Report(val markdown: String) {
        fun toMarkdown() = markdown
    }

    private class Memory {
        var pss = 0L
        var native = 0L
        var heap = 0L
        @Synchronized fun sample() {
            pss = maxOf(pss, Debug.getPss())
            native = maxOf(native, Debug.getNativeHeapAllocatedSize() / 1024)
            val runtime = Runtime.getRuntime()
            heap = maxOf(heap, (runtime.totalMemory() - runtime.freeMemory()) / 1024)
        }
    }

    suspend fun run(context: Context, uri: android.net.Uri? = null): Report = coroutineScope {
        val job = currentCoroutineContext()
        val started = SystemClock.elapsedRealtime()
        val dir = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "bench-").toFile()
        val memory = Memory()
        val sampler = launch {
            while (true) {
                memory.sample()
                delay(250)
            }
        }
        fun thermal() = if (Build.VERSION.SDK_INT >= 29)
            context.getSystemService(PowerManager::class.java)?.currentThermalStatus else null
        val initial = thermal()
        try {
            val page = if (uri == null) {
                Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888).also {
                    val canvas = Canvas(it)
                    canvas.drawColor(Color.WHITE)
                    val paint = Paint().apply { color = Color.DKGRAY; textSize = 36f }
                    for (y in 80 until 1840 step 90) canvas.drawLine(80f, y.toFloat(), 1000f, y.toFloat(), paint)
                }
            } else {
                val source = File(dir, "source")
                requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                    source.outputStream().use { output ->
                        check(transferBytes(input, output, 32L * 1024 * 1024) { job.ensureActive() } > 0)
                    }
                }
                ai.tahadeab.aravision.feature.scanner.decode(source, 1920)
            }
            try {
                val ram = ActivityManager.MemoryInfo()
                context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(ram)
                val report = StringBuilder()
                report.appendLine("### " + Build.MANUFACTURER + " " + Build.MODEL + " / API " + Build.VERSION.SDK_INT)
                report.appendLine("ABI " + Build.SUPPORTED_ABIS.firstOrNull() + " / RAM " + ram.totalMem / 1048576 + " MiB")
                report.appendLine(if (uri == null) "Synthetic lines" else "User-selected image")
                report.appendLine("One warm-up per row. Nearest-rank latency in ms.")
                report.appendLine("| Operation | n | p50 | p95 | p99 |")
                report.appendLine("|---|---:|---:|---:|---:|")
                suspend fun measure(label: String, count: Int, block: suspend () -> Unit) {
                    val times = mutableListOf<Long>()
                    repeat(count + 1) { i ->
                        job.ensureActive()
                        val start = SystemClock.elapsedRealtimeNanos()
                        block()
                        val elapsed = SystemClock.elapsedRealtimeNanos() - start
                        if (i > 0) times.add(elapsed)
                    }
                    val ranks = listOf(50,95,99).joinToString(" | ") {
                        String.format(java.util.Locale.ROOT, "%.2f", nearestRank(times,it) / 1e6)
                    }
                    report.appendLine("| $label | $count | $ranks |")
                }
                val detector = if (DetectorModels.status(context.filesDir).active) {
                    val start = SystemClock.elapsedRealtime()
                    NcnnYoloSegDetector(context.filesDir, DetectorModels).also {
                        report.appendLine("| NCNN init | 1 | " + (SystemClock.elapsedRealtime()-start) + " | - | - |")
                    }
                } else null
                try {
                    for (factor in listOf(2, 1)) {
                        val image = if (factor == 1) page else Bitmap.createScaledBitmap(page,
                            maxOf(1,page.width/2), maxOf(1,page.height/2),true)
                        try {
                            val size = "${image.width}x${image.height}"
                            measure("Quality $size", 10) { QualityAdvisor.analyzeBitmap(image) }
                            measure("Erase $size", 5) { enhance(image, Preset.ERASE_HANDWRITING).recycle() }
                            if (detector != null && detector.isReady()) {
                                measure("NCNN $size", 5) { detector.detectBitmap(image) }
                            }
                        } finally { if (image !== page) image.recycle() }
                    }
                } finally { detector?.release() }
                val sample = File(dir,"page.jpg")
                sample.outputStream().use { check(page.compress(Bitmap.CompressFormat.JPEG,85,it)) }
                val output = File(dir,"pages.pdf")
                measure("10-page PDF", 5) {
                    try {
                        createPdf(output,List(10) { sample },PdfOptions(),
                            { f, _ -> android.graphics.BitmapFactory.decodeFile(f.path) }, { job.ensureActive() })
                    } finally { output.delete() }
                }
                sampler.cancelAndJoin()
                memory.sample()
                report.appendLine()
                report.appendLine("Sampled peaks (KiB, 250 ms interval) PSS ${memory.pss}, native ${memory.native}, Java ${memory.heap}")
                report.appendLine("Thermal status start/end ${initial ?: "N/A"} / ${thermal() ?: "N/A"}")
                report.appendLine("Total elapsed ${SystemClock.elapsedRealtime()-started} ms")
                Report(report.toString())
            } finally { page.recycle() }
        } finally {
            sampler.cancel()
            dir.deleteRecursively()
        }
    }
}
