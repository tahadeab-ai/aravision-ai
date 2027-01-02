package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.inference.OfflineText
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
