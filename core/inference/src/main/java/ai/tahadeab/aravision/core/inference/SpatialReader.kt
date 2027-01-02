package ai.tahadeab.aravision.core.inference

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import android.graphics.Color
import android.icu.text.Bidi
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.roundToInt

/** Optional suggestions. Original OCR remains authoritative. Coordinates use source pixels. */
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
            fun sameRow(b: OfflineText.Line): Boolean {
                val overlap = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
                return overlap * 2L >= minOf(height, b.bottom - b.top) &&
                    abs(a.top.toLong() + a.bottom - b.top - b.bottom) <= height
            }
            // In alternating columns the nearest word can belong to the previous cell.
            // Infer direction from both row edges only for a complete alternating row.
            val row = (anchors.filter(::sameRow) + values.filter(::sameRow)).sortedBy { it.left }
            val index = row.indexOf(a)
            if (row.size >= 4 && row.size % 2 == 0 &&
                row.zipWithNext().all { (l, r) ->
                    l.right <= r.left && (key(l.text) in names) != (key(r.text) in names)
                }) {
                val neighbor = row[index xor 1]
                val gap = maxOf(neighbor.left - a.right, a.left - neighbor.right)
                if (gap <= 24L * height) return@mapNotNull Match(a, neighbor)
            }
            // A header row can have a separate, vertically aligned value row.
            if (values.none(::sameRow)) {
                val below = values.filter { b ->
                    b.top >= a.bottom && b.top - a.bottom <= 2L * height &&
                        abs(b.left - a.left) <= height && minOf(a.right, b.right) > maxOf(a.left, b.left) &&
                        anchors.none { c -> c.top >= a.bottom && c.top < b.top &&
                            minOf(a.right, c.right) > maxOf(a.left, c.left) }
                }
                return@mapNotNull below.singleOrNull()?.let { Match(a, it) }
            }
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

    /** Single-token fields only. Retain the full transcript even when pairing abstains. */
    data class PageResult(val original: String, val suggestions: List<Reading>)

    fun readPage(root: File, page: Bitmap, labels: Set<String>): PageResult {
        val words = OfflineText.withSession(root) { it.words(page) }
        val dir = File(root, "tessdata")
        if (words.lines.size > 512 || !File(dir, "arabic.onnx").isFile ||
            !File(dir, "arabic.txt").isFile) return PageResult(words.text, emptyList())
        val padded = words.lines.map {
            it.copy(left = maxOf(0, it.left - 6), top = maxOf(0, it.top - 6),
                right = minOf(page.width, it.right + 6), bottom = minOf(page.height, it.bottom + 6))
        }
        val results = try {
            val regular = pair(padded, labels)
            val alternate = if (regular.size < 16 && regular.size * 2 < padded.size + 1)
                sparse(dir, page, labels) else emptyList()
            if (alternate.size >= 2 && alternate.size >= regular.size) alternate
            else probe(dir, page, padded, labels)
        } catch (_: IllegalArgumentException) {
            emptyList()
        } catch (_: ai.onnxruntime.OrtException) {
            emptyList()
        } catch (_: java.io.IOException) {
            emptyList()
        } catch (_: LinkageError) {
            emptyList()
        }
        return PageResult(words.text, results)
    }

    fun probe(root: File, page: Bitmap, lines: List<OfflineText.Line>, labels: Set<String>): List<Reading> {
        val matches = pair(lines, labels).filter { it.value.right <= page.width && it.value.bottom <= page.height }
        if (matches.isEmpty()) return emptyList()
        return infer(root, page, matches.take(32))
    }

    // Estimate a small page tilt from horizontal ink projections. Only sparse, separated
    // rows qualify. Dense paragraphs and photographs retain the word-based path.
    private fun sparse(root: File, page: Bitmap, labels: Set<String>): List<Reading> {
        val w = page.width
        val h = page.height
        if (w !in 240..3200 || h !in 160..3200 || w.toLong() * h > 4200000L) return emptyList()
        val row = IntArray(w)
        val tone = ByteArray(w * h)
        var ink = 0
        for (y in 0 until h) {
            page.getPixels(row, 0, w, 0, y, w, 1)
            for (start in 0 until w step 96) {
                val end = minOf(start + 96, w)
                var light = 0
                for (x in start until end) light = maxOf(light, Color.green(row[x]))
                for (x in start until end) {
                    val gray = minOf(255, Color.green(row[x]) * 255 / maxOf(80, light))
                    tone[y * w + x] = gray.toByte()
                    if (gray < 145) ink++
                }
            }
        }
        if (ink !in 150..(w * h / 7)) return emptyList()
        val pad = w / 12 + 4
        val slopes = listOf(0, -9, 9, -17, 17, -26, 26, -35, 35, -44, 44, -52, 52)
        val slope = slopes.maxBy { k ->
            val bins = IntArray(h + 2 * pad)
            for (y in 0 until h step 2) for (x in 0 until w step 3) {
                if ((tone[y * w + x].toInt() and 255) < 145) bins[y + pad - (x - w / 2) * k / 1000]++
            }
            bins.sumOf { it.toLong() * it }
        }
        fun pixel(x: Int, y: Int): Int {
            val sourceY = y + (x - w / 2) * slope / 1000
            return if (sourceY in 0 until h) tone[sourceY * w + x].toInt() and 255 else 255
        }
        fun bands(counts: IntArray, gap: Int): List<IntRange> {
            val out = mutableListOf<IntRange>()
            var first = -1
            var last = -1
            for (i in counts.indices) if (counts[i] >= 2) {
                if (first < 0 || i - last > gap) {
                    if (first >= 0) out.add(first..last)
                    first = i
                }
                last = i
            }
            if (first >= 0) out.add(first..last)
            return out
        }
        val rows = IntArray(h)
        for (y in 0 until h) for (x in 0 until w) if (pixel(x, y) < 145) rows[y]++
        val spans = bands(rows, 9).filter { it.last - it.first >= 10 }
        if (spans.size !in 2..10) return emptyList()
        val boxes = mutableListOf<OfflineText.Line>()
        for (span in spans) {
            val cols = IntArray(w)
            for (y in span) for (x in 0 until w) if (pixel(x, y) < 145) cols[x]++
            val parts = bands(cols, maxOf(14, (span.last - span.first) / 2))
            if (parts.size !in 2..8) continue
            for (part in parts) {
                val ys = span.filter { y -> part.any { x -> pixel(x, y) < 145 } }
                if (ys.isEmpty()) continue
                boxes.add(OfflineText.Line("?", maxOf(0, part.first - 6), maxOf(0, ys.first() - 6),
                    minOf(w, part.last + 7), minOf(h, ys.last() + 7)))
            }
        }
        if (boxes.size !in 4..32) return emptyList()
        val image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val g = pixel(x, y)
                    row[x] = Color.rgb(g, g, g)
                }
                image.setPixels(row, 0, w, 0, y, w, 1)
            }
            val reads = infer(root, image, boxes.map { Match(it, it) })
            val lines = reads.map { it.match.value.copy(text = it.text.trim().trimEnd(':')) }
            fun original(b: OfflineText.Line): OfflineText.Line {
                val dy = ((b.left + b.right) / 2 - w / 2) * slope / 1000
                return b.copy(top = maxOf(0, b.top + dy), bottom = minOf(h, b.bottom + dy))
            }
            return pair(lines, labels).map { m ->
                val r = reads[lines.indexOf(m.value)]
                r.copy(match = Match(original(m.label), original(m.value)))
            }
        } finally { image.recycle() }
    }

    private fun infer(root: File, page: Bitmap, matches: List<Match>): List<Reading> {
        require(matches.size in 1..32)
        val model = File(root, "arabic.onnx").also { require(it.length() == SpatialFiles.total) }.readBytes()
        SpatialFiles.checkHash(model, SpatialFiles.modelHash)
        val dict = File(root, "arabic.txt").also { require(it.length() in 1L..8192L) }.readBytes()
        SpatialFiles.checkHash(dict, SpatialFiles.dictHash)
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
                    val source = Bitmap.createBitmap(page, box.left, box.top, w, h)
                    fun recognize(crop: Bitmap): String {
                        val w = crop.width
                        val h = crop.height
                        val width = (48.0 * w / h).roundToInt().coerceIn(32, 960)
                        val stride = maxOf(320, width)
                        val pixels = IntArray(width * 48)
                        try {
                            val scaled = Bitmap.createScaledBitmap(crop, width, 48, true)
                            try { scaled.getPixels(pixels, 0, width, 0, 0, width, 48) }
                            finally { if (scaled !== crop) scaled.recycle() }
                        } finally { if (crop !== source) crop.recycle() }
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
                        return if (text.any { it in '\u0621'..'\u064a' }) {
                            Bidi(text, Bidi.DIRECTION_RIGHT_TO_LEFT).writeReordered(Bidi.DO_MIRRORING.toInt())
                        } else text
                    }
                    val logical = try {
                        val whole = recognize(source)
                        // Recover a dropped script only across a clear two-word gap.
                        val hasArabic = whole.any { it in '\u0621'..'\u064a' }
                        val hasLatin = whole.any { it in 'A'..'Z' || it in 'a'..'z' }
                        if (hasArabic == hasLatin || w < h * 2 || w > 4096) whole else {
                            val row = IntArray(w)
                            val occupied = BooleanArray(w)
                            for (y in 0 until h) {
                                source.getPixels(row, 0, w, 0, y, w, 1)
                                for (x in row.indices) if (Color.green(row[x]) < 150) occupied[x] = true
                            }
                            val gaps = mutableListOf<IntRange>()
                            var prev = -1
                            for (x in occupied.indices) if (occupied[x]) {
                                if (prev >= 0 && x - prev - 1 >= maxOf(4, h / 6)) gaps.add(prev + 1 until x)
                                prev = x
                            }
                            val gap = gaps.maxByOrNull { it.last - it.first }
                            if (gap == null || gap.first < h / 2 || w - gap.last < h / 2) whole else {
                                val cut = (gap.first + gap.last) / 2
                                val left = recognize(Bitmap.createBitmap(source, 0, 0, cut, h))
                                val right = recognize(Bitmap.createBitmap(source, cut, 0, w - cut, h))
                                val arabic = Regex("[\u0621-\u064a]+")
                                val latin = Regex("[a-zA-Z]+")
                                when {
                                    whole != left && whole != right -> whole
                                    arabic.matches(right) && latin.matches(left) -> "$right $left"
                                    latin.matches(right) && arabic.matches(left) -> "$left $right"
                                    else -> whole
                                }
                            }
                        }
                    } finally { if (source !== page) source.recycle() }
                    Reading(match, logical, System.nanoTime() - start)
                }
            }
        }
    }
}
