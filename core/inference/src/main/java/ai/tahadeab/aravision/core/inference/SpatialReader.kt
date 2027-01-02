package ai.tahadeab.aravision.core.inference

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import android.graphics.Color
import android.icu.text.Bidi
import java.io.File
import java.nio.FloatBuffer
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.roundToInt

/** Opt-in probe. Original OCR remains authoritative. Coordinates use source pixels. */
object SpatialReader {
    data class Match(val label: OfflineText.Line, val value: OfflineText.Line)
    data class Reading(val match: Match, val text: String, val nanos: Long)

    fun pair(lines: List<OfflineText.Line>, labels: Set<String>): List<Match> {
        require(lines.size <= 512)
        fun key(s: String) = s.trim().trimEnd(':', '：').trim().lowercase()
        val names = labels.map(::key).filter(String::isNotEmpty).toSet()
        val (anchors, values) = lines.filter {
            it.text.isNotBlank() && it.left >= 0 && it.top >= 0 &&
                it.left < it.right && it.top < it.bottom
        }.partition { key(it.text) in names }
        val matches = anchors.mapNotNull { a ->
            val height = a.bottom - a.top
            val choices = values.mapNotNull candidate@ { b ->
                val gap = maxOf(a.left - b.right, b.left - a.right)
                val overlap = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
                if (gap < 0 || gap > 24L * height || overlap * 2L < minOf(height, b.bottom - b.top)) return@candidate null
                val offset = abs(a.top.toLong() + a.bottom - b.top - b.bottom)
                if (offset > height) return@candidate null
                if (anchors.any { c -> c != a && c.top < a.bottom && c.bottom > a.top &&
                        c.left >= minOf(a.right, b.right) && c.right <= maxOf(a.left, b.left) }) return@candidate null
                b to (gap + offset)
            }.sortedBy { it.second }
            val best = choices.firstOrNull() ?: return@mapNotNull null
            if (choices.size > 1 && choices[1].second - best.second <= height / 3) null else Match(a, best.first)
        }
        return matches.filter { m -> matches.count { it.value == m.value } == 1 }
    }

    private fun verify(bytes: ByteArray, hash: String) {
        require(MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) } == hash)
    }

    fun probe(root: File, page: Bitmap, lines: List<OfflineText.Line>, labels: Set<String>): List<Reading> {
        val matches = pair(lines, labels).filter { it.value.right <= page.width && it.value.bottom <= page.height }
        if (matches.isEmpty()) return emptyList()
        require(matches.size <= 32)
        val model = File(root, "arabic.onnx").also { require(it.length() == 7998947L) }.readBytes()
        verify(model, "799113ebf267fbe742deb99eb36e8d42c9ddc5291ceacf92add41b4d52a59110")
        val dict = File(root, "arabic.txt").also { require(it.length() in 1L..8192L) }.readBytes()
        verify(dict, "8f239c13f6c8b1bdf15f332a65a05002ddd4d99b9286a4bfaf6f0327c36ebbec")
        val symbols = listOf("") + dict.decodeToString().lines() + " "
        require(symbols.size == 749)
        val env = OrtEnvironment.getEnvironment()
        OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(1)
            options.setInterOpNumThreads(1)
            env.createSession(model, options).use { session ->
                return matches.map { match ->
                    val start = System.nanoTime()
                    val box = match.value
                    val w = box.right - box.left
                    val h = box.bottom - box.top
                    require(w.toLong() * h <= 4000000L)
                    val width = (48.0 * w / h).roundToInt().coerceIn(32, 960)
                    val stride = maxOf(320, width)
                    val crop = Bitmap.createBitmap(page, box.left, box.top, w, h)
                    val pixels = IntArray(width * 48)
                    try {
                        val scaled = Bitmap.createScaledBitmap(crop, width, 48, true)
                        try { scaled.getPixels(pixels, 0, width, 0, 0, width, 48) }
                        finally { if (scaled !== crop) scaled.recycle() }
                    } finally { if (crop !== page) crop.recycle() }
                    val input = FloatArray(stride * 48 * 3)
                    pixels.forEachIndexed { i, color ->
                        val gray = (0.299f * Color.red(color) + 0.587f * Color.green(color) +
                            0.114f * Color.blue(color)) / 127.5f - 1f
                        for (c in 0..2) input[(c * 48 + i / width) * stride + i % width] = gray
                    }
                    val raw = StringBuilder()
                    OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(1, 3, 48, stride.toLong())).use { tensor ->
                        session.run(mapOf(session.inputNames.single() to tensor)).use { result ->
                            val output = result[0] as OnnxTensor
                            val shape = output.info.shape
                            check(shape.size == 3 && shape[0] == 1L && shape[2] == symbols.size.toLong())
                            val scores = output.floatBuffer
                            var last = -1
                            repeat(shape[1].toInt()) {
                                var best = 0
                                var peak = Float.NEGATIVE_INFINITY
                                for (id in symbols.indices) {
                                    val score = scores.get()
                                    if (score > peak) { peak = score; best = id }
                                }
                                if (best != last && best != 0) raw.append(symbols[best])
                                last = best
                            }
                        }
                    }
                    val text = raw.toString().trim()
                    val logical = if (text.any { it in '\u0621'..'\u064a' }) {
                        Bidi(text, Bidi.DIRECTION_RIGHT_TO_LEFT).writeReordered(Bidi.DO_MIRRORING.toInt())
                    } else text
                    Reading(match, logical, System.nanoTime() - start)
                }
            }
        }
    }
}
