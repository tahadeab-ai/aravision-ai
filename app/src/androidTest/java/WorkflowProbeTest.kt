package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.inference.OfflineText
import ai.tahadeab.aravision.core.inference.SpatialReader
import ai.tahadeab.aravision.core.opencv.Preset
import ai.tahadeab.aravision.core.opencv.TextModels
import ai.tahadeab.aravision.core.opencv.enhance
import ai.tahadeab.aravision.core.pdf.PdfTextExtractor
import ai.tahadeab.aravision.core.pdf.SearchablePdfExporter
import android.graphics.*
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile

class WorkflowProbeTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(ctx.noBackupFilesDir, "ocr")

    private fun fixture(vararg lines: String): Bitmap {
        check(ctx.packageName.endsWith(".emulator"))
        return Bitmap.createBitmap(1500, 500, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
            val canvas = Canvas(this)
            val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 58f; color = Color.BLACK }
            lines.forEachIndexed { i, text -> canvas.drawText(text, 65f, 100f + i * 112f, ink) }
        }
    }

    private fun prepareReader() {
        val dir = File(root, "tessdata")
        InstrumentationRegistry.getInstrumentation().context.assets.open("arabic.txt").bufferedReader().use {
            File(dir, "arabic.txt").writeText(it.readLines().joinToString("\n"))
        }
        check(File(dir, "arabic.onnx").length() == 7998947L)
    }

    @Test fun columnBenchmark() {
        prepareReader()
        check(ctx.packageName.endsWith(".emulator"))
        val labels = setOf("Total", "Date", "Count", "Price")
        var hits = 0
        var count = 0
        for (variant in 0 until 24) {
            val columns = 2 + variant % 2
            val stacked = variant % 4 >= 2
            val cell = if (variant < 12) 640 else 710
            val step = if (stacked) 210 else 138
            val page = Bitmap.createBitmap(columns * cell, 220 + 4 * step, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(page)
                canvas.drawColor(Color.WHITE)
                val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 44f + variant % 3 * 3 }
                canvas.drawText("Order summary", 65f, 72f, ink)
                val expected = mutableMapOf<Pair<Int, Int>, Pair<String, String>>()
                for (col in 0 until columns) for (row in 0..3) {
                    val label = labels.elementAt((row + col + variant) % 4)
                    val value = (12000 + (variant * 793 + col * 213 + row * 97) % 87000).toString()
                    val x = col * cell + 50 + (variant * 13 + col * 7) % 36
                    val y = 165 + row * step + if (variant < 12) 0 else (col * 5 + row * 3) % 11
                    val reverse = variant % 12 >= 8 && !stacked
                    canvas.drawText(label, (x + if (reverse) 375 else 0).toFloat(), y.toFloat(), ink)
                    canvas.drawText(value, (x + if (stacked || reverse) 0 else 375).toFloat(),
                        (y + if (stacked) 76 else 0).toFloat(), ink)
                    expected[col to row] = label to value
                }
                val start = System.nanoTime()
                val result = SpatialReader.readPage(root, page, labels)
                if (variant < 4) Log.i("AraWorkflow", "fixture $variant transcript=" + result.original.lines().joinToString("|"))
                val ms = (System.nanoTime() - start) / 1000000
                val remaining = expected.toMutableMap()
                var correct = 0
                for (reading in result.suggestions) {
                    val a = reading.match.label
                    val key = a.left / cell to ((a.top + a.bottom) / 2 - 100) / step
                    if (remaining[key] == (a.text to reading.text)) {
                        remaining.remove(key)
                        correct++
                    }
                }
                hits += correct
                count += expected.size
                Log.i("AraWorkflow", "columns page=$variant n=${expected.size} predicted=${result.suggestions.size} correct=$correct ms=$ms")
                Log.i("AraWorkflow", "fixture $variant " + result.suggestions.joinToString { it.match.label.text + "=" + it.text })
                check(result.original.isNotBlank() && !page.isRecycled)
            } finally { page.recycle() }
        }
        check(count == 240 && hits * 10 >= count * 9) { "Column exact matches $hits/$count" }
    }

    @Test fun spatialReading() {
        prepareReader()
        check(ctx.packageName.endsWith(".emulator"))
        val dir = File(root, "tessdata")
        val page = Bitmap.createBitmap(1200, 480, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(page)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 48f; color = Color.BLACK }
            val labels = setOf("ID", "Vendor", "Name", "Mixed")
            val values = listOf("73124", "North", "النور", "النور ABC")
            val lines = mutableListOf<OfflineText.Line>()
            values.forEachIndexed { i, value ->
                val y = 75 + i * 112
                val label = labels.elementAt(i)
                val x = if (i < 2) 410 else 110
                val anchor = if (i < 2) 60 else 790
                canvas.drawText(label, anchor.toFloat(), y.toFloat(), paint)
                // Layout performs bidi shaping for mixed text, unlike a single LTR drawText run.
                val textPaint = android.text.TextPaint(paint)
                val width = kotlin.math.ceil(textPaint.measureText(value)).toInt() + 4
                val layout = android.text.StaticLayout.Builder.obtain(value, 0, value.length, textPaint, width)
                    .setTextDirection(android.text.TextDirectionHeuristics.FIRSTSTRONG_LTR)
                    .setIncludePad(false).build()
                check(layout.lineCount == 1)
                canvas.save()
                canvas.translate(x.toFloat(), (y - layout.getLineBaseline(0)).toFloat())
                layout.draw(canvas)
                canvas.restore()
                lines.add(OfflineText.Line(label, anchor, y - 54, anchor + 190, y + 18))
                lines.add(OfflineText.Line("unknown", x - 6, y - 54, x + paint.measureText(value).toInt() + 7, y + 18))
            }
            check(SpatialReader.pair(lines.reversed(), labels).size == 4)
            check(SpatialReader.pair(lines + lines[1].copy(text = "competing"), labels).size == 3)
            val start = System.nanoTime()
            val readings = SpatialReader.probe(dir, page, lines, labels)
            val elapsed = (System.nanoTime() - start) / 1000000
            val exact = readings.mapIndexed { i, reading -> reading.text == values[i] }
            Log.i("AraWorkflow", "spatial exact=$exact totalMs=$elapsed cropMs=${readings.map { it.nanos / 1000000 }}")
            check(readings.size == 4 && exact.all { it }) { "Synthetic readings: ${readings.map { it.text }}" }
            check(!page.isRecycled)
            val form = fixture("Total        73124", "Date         2027")
            try {
                val result = SpatialReader.readPage(root, form, setOf("Total", "Date"))
                val pairs = result.suggestions.map { it.match.label.text to it.text }
                Log.i("AraWorkflow", "automatic synthetic fields=$pairs")
                check(result.original.contains("73124") && pairs.toSet() == setOf("Total" to "73124", "Date" to "2027")) {
                    "Synthetic form: ${result.original} / $pairs"
                }
            } finally { form.recycle() }
        } finally { page.recycle() }
    }

    @Test fun examRoundTrip() {
        runBlocking(Dispatchers.IO) {
            TextModels.prepare(root, coroutineContext.job)
            val source = fixture("Science examination", "Question number 731", "Write the correct answer")
            val cleaned = try { enhance(source, Preset.ERASE_HANDWRITING) } finally { source.recycle() }
            val jpg = File.createTempFile("exam-", ".jpg", ctx.cacheDir)
            val output = File(ctx.cacheDir, jpg.name + ".pdf")
            try {
                jpg.outputStream().use { check(cleaned.compress(Bitmap.CompressFormat.JPEG, 92, it)) }
                val digest = ImageRevision.hash(jpg)
                val input = OfflineText.withSession(root) { RecognizedPdfPage(jpg, it, 1600) }.verifiedInput()
                check(input.ocrText.orEmpty().contains("731")) { "Missing OCR marker" }
                PdfTextExtractor.init(ctx)
                SearchablePdfExporter.export(listOf(input), output)
                check(PdfTextExtractor.extract(output).contains("731"))
                check(digest.contentEquals(ImageRevision.hash(jpg)))
                Log.i("AraWorkflow", "exam OCR and searchable PDF passed")
            } finally {
                cleaned.recycle()
                output.delete()
                jpg.delete()
            }
        }
    }

    @Test fun translatedContract() {
        runBlocking(Dispatchers.IO) {
            TextModels.prepare(root, coroutineContext.job)
            val image = fixture("Service agreement", "The customer pays the monthly fee", "Payment is due in January")
            val source = try { OfflineText.read(root, image) } finally { image.recycle() }
            check(source.contains("customer", ignoreCase = true))
            Log.i("AraWorkflow", "contract OCR passed")
            val body = withTimeout(240000L) { bilingualContract(source) }
            val translation = body.substringAfter("—", "").trim()
            check(translation.count { it.isLetter() && it.code in 0x0600..0x06ff } >= 5)
            val doc = File.createTempFile("contract-", ".docx", ctx.cacheDir)
            try {
                writeReviewedText(doc, WorkflowKind.CONTRACT_TO_DOCX, "Contract", body)
                ZipFile(doc).use { zip ->
                    val xml = zip.getInputStream(checkNotNull(zip.getEntry("word/document.xml")))
                        .bufferedReader().use { it.readText() }
                    check(xml.contains("customer", true) && xml.contains("w:bidi"))
                    check(xml.contains(translation.split(Regex("""\s+""")).maxBy { it.length }.trim('.', ',')))
                }
                Log.i("AraWorkflow", "ML Kit English to Arabic and DOCX passed")
            } finally { doc.delete() }
        }
    }
}
