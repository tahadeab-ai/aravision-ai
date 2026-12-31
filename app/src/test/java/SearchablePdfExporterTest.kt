package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.pdf.PdfTextExtractor
import ai.tahadeab.aravision.core.pdf.SearchablePdfExporter
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class SearchablePdfExporterTest {
    @Test fun missingRequiredImageAndCancellationDoNotSaveBlankPages() {
        PdfTextExtractor.init(RuntimeEnvironment.getApplication())
        val out = File.createTempFile("guarded-", ".pdf")
        try {
            val missing = File(requireNotNull(out.parentFile), out.name + ".missing")
            val page = SearchablePdfExporter.PageInput(missing, "Visible text", requireImage = true)
            val failure = runCatching { SearchablePdfExporter.export(listOf(page), out, null) }
            assertTrue(failure.exceptionOrNull() is IllegalStateException)
            assertEquals(0L, out.length())
            val cancelled = runCatching {
                SearchablePdfExporter.export(listOf(page.copy(requireImage = false)), out, null) {
                    throw java.util.concurrent.CancellationException()
                }
            }
            assertTrue(cancelled.exceptionOrNull() is java.util.concurrent.CancellationException)
            assertEquals(0L, out.length())
        } finally { out.delete() }
    }

    @Test
    fun exportedPdfContainsExtractableOcrText() {
        PdfTextExtractor.init(RuntimeEnvironment.getApplication())
        val out = File.createTempFile("searchable-", ".pdf")
        try {
            val missingImg = File.createTempFile("empty-", ".jpg").apply { delete() }
            SearchablePdfExporter.export(
                pages = listOf(
                    SearchablePdfExporter.PageInput(
                        imageFile = missingImg,
                        ocrText = "Invoice 2026-0042\nTotal Amount 150 USD",
                        widthPx = 595,
                        heightPx = 842,
                    )
                ),
                outputFile = out,
                fontFile = null,
            )
            assertTrue(out.isFile && out.length() > 0L)
            val extracted = PdfTextExtractor.extract(out)
            assertTrue("Expected Invoice in extracted text: [$extracted]", extracted.contains("Invoice 2026-0042"))
            assertTrue("Expected Total Amount in extracted text: [$extracted]", extracted.contains("Total Amount 150 USD"))
        } finally {
            out.delete()
        }
    }

    @Test
    fun mixedArabicAndEnglishAreBothExtractableWithoutSystemFont() {
        PdfTextExtractor.init(RuntimeEnvironment.getApplication())
        val out = File.createTempFile("searchable-ar-", ".pdf")
        try {
            val missingImg = File.createTempFile("empty-ar-", ".jpg").apply { delete() }
            SearchablePdfExporter.export(
                pages = listOf(
                    SearchablePdfExporter.PageInput(
                        imageFile = missingImg,
                        ocrText = "فاتورة ضريبية INV-99",
                        widthPx = 595,
                        heightPx = 842,
                    )
                ),
                outputFile = out,
                fontFile = null,
            )
            val extracted = PdfTextExtractor.extract(out)
            assertTrue("Expected Arabic phrase: [$extracted]", extracted.contains("فاتورة ضريبية"))
            assertTrue("Expected invoice number: [$extracted]", extracted.contains("INV-99"))
        } finally {
            out.delete()
        }
    }

    @Test
    fun finalImageBoxesAndUnicodeRoundTripAcrossPortraitAndLandscapePages() {
        PdfTextExtractor.init(RuntimeEnvironment.getApplication())
        val out = File.createTempFile("searchable-boxes-", ".pdf")
        val missing = File(out.parentFile, out.name + ".missing")
        try {
            val pages = listOf(
                SearchablePdfExporter.PageInput(missing, widthPx = 1200, heightPx = 600,
                    lines = listOf(
                        SearchablePdfExporter.OcrLine("المجموع النهائي", 430f, 30f, 1160f, 100f),
                        SearchablePdfExporter.OcrLine("Total (A) 42 €", 30f, 330f, 640f, 405f),
                    )),
                SearchablePdfExporter.PageInput(missing, "Reference 9876\nوثيقة عربية", 600, 1200),
            )
            SearchablePdfExporter.export(pages, out, fontFile = null)
            val extracted = PdfTextExtractor.extract(out)
            val expected = listOf("المجموع النهائي", "Total (A) 42 €", "Reference 9876", "وثيقة عربية")
            val indices = expected.map { extracted.indexOf(it) }
            assertTrue("Missing or reordered text: [$extracted]",
                indices.all { it >= 0 } && indices.zipWithNext().all { (a, b) -> a < b })
        } finally {
            out.delete()
        }
    }

    @Test
    fun rejectsStaleGeometryAndInvalidUnicodeWithoutOverwritingOutput() {
        PdfTextExtractor.init(RuntimeEnvironment.getApplication())
        val out = File.createTempFile("searchable-invalid-", ".pdf")
        val missing = File(out.parentFile, out.name + ".missing")
        try {
            out.writeText("original")
            val line = SearchablePdfExporter.OcrLine("after", 10f, 10f, 100f, 50f)
            val page = SearchablePdfExporter.PageInput(missing, "before", 120, 60, listOf(line))
            for (bad in listOf(page, page.copy(ocrText = "after", widthPx = 80),
                page.copy(ocrText = "\uD800", lines = emptyList()))) {
                assertThrows(IllegalArgumentException::class.java) {
                    SearchablePdfExporter.export(listOf(bad), out, fontFile = null)
                }
                assertEquals("original", out.readText())
            }
        } finally {
            out.delete()
        }
    }
}
