package ai.tahadeab.aravision.core.opencv

import android.graphics.Bitmap

/**
 * Pure deterministic capture quality metrics computed without extra native dependencies.
 */
object QualityAdvisor {
    data class QualityReport(
        val blurScore: Double,
        val glareRatio: Double,
        val meanLuminance: Double,
        val isBlurry: Boolean,
        val hasGlare: Boolean,
        val isLowLight: Boolean,
        val hasShadow: Boolean,
    ) {
        val isSharp: Boolean get() = !isBlurry && !hasGlare && !isLowLight && !hasShadow
    }

    const val DEFAULT_BLUR_THRESHOLD = 120.0
    const val DEFAULT_GLARE_THRESHOLD = 0.08
    const val DEFAULT_LOW_LIGHT_THRESHOLD = 65.0

    data class Lighting(val clipping: Double, val shadow: Boolean, val localizedGlare: Boolean)

    // A 16x16 page-only sample is shared with the motion gate. Estimate paper tone
    // from the upper quartile in each tile to suppress thin dark glyphs and lines.
    fun lighting(samples: IntArray): Lighting {
        require(samples.size == 256)
        val tile = IntArray(16)
        val paper = IntArray(16)
        var saturated = 0
        var clippedTiles = 0
        for (block in 0 until 16) {
            val start = (block / 4) * 64 + (block % 4) * 4
            var clipped = 0
            for (i in tile.indices) {
                val y = samples[start + (i / 4) * 16 + i % 4]
                tile[i] = y
                if (y >= 248) clipped++
            }
            saturated += clipped
            if (clipped >= 10) clippedTiles++
            tile.sort()
            paper[block] = tile[11]
        }
        paper.sort()
        val shadow = paper[13] >= 145 && paper[13] - paper[2] >= 72 && paper[2] < 140
        // Uniform white stationery alone is not evidence of a reflection.
        val glare = clippedTiles > 0 && paper[2] <= 222 && saturated >= 16
        return Lighting(saturated / 256.0, shadow, glare)
    }

    fun analyze(
        pixels: IntArray,
        width: Int,
        height: Int,
        blurThreshold: Double = DEFAULT_BLUR_THRESHOLD,
        glareThreshold: Double = DEFAULT_GLARE_THRESHOLD,
        lowLightThreshold: Double = DEFAULT_LOW_LIGHT_THRESHOLD,
    ): QualityReport {
        require(width >= 3 && height >= 3) { "Image must be at least 3x3" }
        require(width <= pixels.size / height) { "Pixel buffer too small" }

        val count = width * height
        val luma = DoubleArray(count)
        var sumLuma = 0.0
        var glareCount = 0

        for (i in 0 until count) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val y = 0.299 * r + 0.587 * g + 0.114 * b
            luma[i] = y
            sumLuma += y
            if (r >= 248 && g >= 248 && b >= 248) glareCount++
        }

        val meanLuma = sumLuma / count
        val glareRatio = glareCount.toDouble() / count

        // Discrete 3x3 Laplacian variance: L = 4*center - top - bottom - left - right
        var lapSum = 0.0
        var lapSqSum = 0.0
        var lapCount = 0
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val idx = row + x
                val lap = 4.0 * luma[idx] -
                    luma[idx - width] -
                    luma[idx + width] -
                    luma[idx - 1] -
                    luma[idx + 1]
                lapSum += lap
                lapSqSum += lap * lap
                lapCount++
            }
        }
        val lapMean = if (lapCount > 0) lapSum / lapCount else 0.0
        val blurScore = if (lapCount > 0) (lapSqSum / lapCount) - (lapMean * lapMean) else 0.0

        val light = lighting(IntArray(256) { i ->
            val x = ((i % 16 + 0.5) * width / 16).toInt()
            val y = ((i / 16 + 0.5) * height / 16).toInt()
            luma[y * width + x].toInt()
        })
        return QualityReport(
            blurScore = blurScore.coerceAtLeast(0.0),
            glareRatio = glareRatio,
            meanLuminance = meanLuma,
            isBlurry = blurScore < blurThreshold,
            hasGlare = glareRatio >= glareThreshold && (light.localizedGlare || glareRatio > 0.98),
            hasShadow = light.shadow,
            isLowLight = meanLuma < lowLightThreshold,
        )
    }

    fun analyzeBitmap(bitmap: Bitmap, maxEdge: Int = 320): QualityReport {
        val scale = minOf(1f, maxEdge.toFloat() / maxOf(bitmap.width, bitmap.height).coerceAtLeast(1))
        val w = (bitmap.width * scale).toInt().coerceAtLeast(3)
        val h = (bitmap.height * scale).toInt().coerceAtLeast(3)
        val scaled = if (w == bitmap.width && h == bitmap.height) bitmap
        else Bitmap.createScaledBitmap(bitmap, w, h, true)
        try {
            val pixels = IntArray(w * h)
            scaled.getPixels(pixels, 0, w, 0, 0, w, h)
            return analyze(pixels, w, h)
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }
}
