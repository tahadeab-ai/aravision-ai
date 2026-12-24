package ai.tahadeab.aravision.core.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Stitches multi-page documents vertically into a single high-resolution JPEG/PNG
 * (optimized for WhatsApp/messaging sharing) with deterministic OOM-safe downscaling.
 */
object LongImageExporter {
    data class Layout(
        val width: Int,
        val totalHeight: Int,
        val pageHeights: List<Int>,
        val gapPx: Int,
        val paddingPx: Int,
    )

    fun computeLayout(
        dimensions: List<Pair<Int, Int>>,
        targetWidth: Int = 1080,
        maxTotalHeight: Int = 16000,
        maxPixels: Long = 20_000_000L,
        gapPx: Int = 16,
        paddingPx: Int = 0,
    ): Layout {
        require(dimensions.isNotEmpty()) { "At least one page is required" }
        require(dimensions.all { it.first > 0 && it.second > 0 }) { "Invalid page dimensions" }
        val baseWidth = targetWidth.coerceIn(240, 2160)
        val contentWidth = max(1, baseWidth - paddingPx * 2)
        val scaledHeights = dimensions.map { (w, h) ->
            max(1, (h.toLong() * contentWidth / w).toInt())
        }
        val gaps = gapPx * max(0, dimensions.size - 1)
        val rawHeight = scaledHeights.sum() + gaps + paddingPx * 2

        val heightFactor = if (rawHeight > maxTotalHeight) maxTotalHeight.toDouble() / rawHeight else 1.0
        val pixelFactor = if (baseWidth.toLong() * rawHeight > maxPixels) {
            kotlin.math.sqrt(maxPixels.toDouble() / (baseWidth.toLong() * rawHeight))
        } else 1.0
        val factor = min(heightFactor, pixelFactor)

        val finalWidth = max(120, (baseWidth * factor).roundToInt())
        val finalPadding = (paddingPx * factor).roundToInt()
        val finalGap = (gapPx * factor).roundToInt()
        val finalContentWidth = max(1, finalWidth - finalPadding * 2)
        val finalHeights = dimensions.map { (w, h) ->
            max(1, (h.toLong() * finalContentWidth / w).toInt())
        }
        val finalTotalHeight = max(1, finalHeights.sum() + finalGap * max(0, finalHeights.size - 1) + finalPadding * 2)
        return Layout(finalWidth, finalTotalHeight, finalHeights, finalGap, finalPadding)
    }

    fun export(
        sources: List<File>,
        output: File,
        png: Boolean = false,
        jpegQuality: Int = 88,
        targetWidth: Int = 1080,
        maxTotalHeight: Int = 16000,
        gapPx: Int = 16,
        decodePage: (File, Int) -> Bitmap,
        active: () -> Unit = {},
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): File {
        require(sources.isNotEmpty()) { "No pages to stitch" }
        require(sources.size <= 30) { "Too many pages for long image export (max 30)" }
        output.parentFile?.mkdirs()

        // First pass: measure page dimensions without keeping all bitmaps in RAM.
        val dims = sources.map { file ->
            active()
            val probe = decodePage(file, 256)
            try { probe.width to probe.height } finally { probe.recycle() }
        }
        val layout = computeLayout(dims, targetWidth = targetWidth, maxTotalHeight = maxTotalHeight, gapPx = gapPx)

        val canvasBitmap = Bitmap.createBitmap(layout.width, layout.totalHeight, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(canvasBitmap)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            var y = layout.paddingPx
            val left = layout.paddingPx
            val right = layout.width - layout.paddingPx
            sources.forEachIndexed { index, file ->
                active()
                onProgress(index + 1, sources.size)
                val pageHeight = layout.pageHeights[index]
                val bitmap = decodePage(file, max(layout.width, pageHeight).coerceIn(640, 2048))
                try {
                    val dst = Rect(left, y, right, y + pageHeight)
                    canvas.drawBitmap(bitmap, null, dst, paint)
                } finally {
                    bitmap.recycle()
                }
                y += pageHeight + layout.gapPx
            }
            active()
            FileOutputStream(output).use { stream ->
                val format = if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                val q = if (png) 100 else jpegQuality.coerceIn(50, 95)
                check(canvasBitmap.compress(format, q, stream)) { "Failed to encode long image" }
                stream.fd.sync()
            }
            return output
        } catch (t: Throwable) {
            output.delete()
            throw t
        } finally {
            canvasBitmap.recycle()
        }
    }
}
