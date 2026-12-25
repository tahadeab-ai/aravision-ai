package ai.tahadeab.aravision.core.pdf

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class SearchablePdfExporterTest {
    @Test
    fun exportedPdfContainsExtractableOcrText() {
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
                fontFile = null, // Force deterministic JVM fallback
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
    fun mixedArabicTextDoesNotCrashWithoutSystemFont() {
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
            assertTrue("Expected ASCII portion preserved: [$extracted]", extracted.contains("INV-99"))
        } finally {
            out.delete()
        }
    }
}
