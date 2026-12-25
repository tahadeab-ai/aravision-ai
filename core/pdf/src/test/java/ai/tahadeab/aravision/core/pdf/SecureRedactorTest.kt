package ai.tahadeab.aravision.core.pdf

import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Base64

class SecureRedactorTest {
    // Minimal valid 1x1 black RGB JPEG (pure-JVM, no java.awt/BitmapFactory required).
    private val minimalBlackJpeg: ByteArray = Base64.getDecoder().decode(
        "/9j/4AAQSkZJRgABAQEASABIAAD/2wBDAP//////////////////////////////////////////////////////////////////////////////////////" +
            "wgALCAABAAEBAREA/8QAFBABAAAAAAAAAAAAAAAAAAAAAP/aAAgBAQABPxA="
    )

    private fun addTextPage(doc: PDDocument, text: String) {
        val page = PDPage(PDRectangle.A4)
        doc.addPage(page)
        val fontDict = COSDictionary().apply {
            setItem(COSName.TYPE, COSName.FONT)
            setItem(COSName.SUBTYPE, COSName.TYPE1)
            setItem(COSName.BASE_FONT, COSName.getPDFName("Helvetica"))
            setItem(COSName.ENCODING, COSName.WIN_ANSI_ENCODING)
        }
        val fontsDict = COSDictionary().apply { setItem(COSName.getPDFName("F1"), fontDict) }
        val resources = page.resources ?: com.tom_roush.pdfbox.pdmodel.PDResources().also { page.resources = it }
        resources.cosObject.setItem(COSName.FONT, fontsDict)
        val ops = "BT /F1 14 Tf 50 700 Td ($text) Tj ET\n"
        page.setContents(PDStream(doc, ByteArrayInputStream(ops.toByteArray(StandardCharsets.ISO_8859_1))))
    }

    private fun createTwoPagePdf(target: File) {
        PDDocument().use { doc ->
            addTextPage(doc, "TOP_SECRET_SSN_123_45_6789")
            addTextPage(doc, "PUBLIC_SUMMARY_PAGE_TWO")
            doc.save(target)
        }
    }

    @Test
    fun redactedSecretTextIsCompletelyAbsentFromExtractedOutput() {
        val input = File.createTempFile("redact-in-", ".pdf")
        val output = File.createTempFile("redact-out-", ".pdf")
        try {
            createTwoPagePdf(input)
            assertTrue(PdfTextExtractor.extract(input).contains("TOP_SECRET_SSN_123_45_6789"))

            val jvmProvider = SecureRedactor.PageImageProvider { _, _, _ -> minimalBlackJpeg }

            SecureRedactor.redactPages(
                inputPdf = input,
                outputPdf = output,
                pageBoxes = mapOf(0 to listOf(SecureRedactor.NormalizedRect(0.05f, 0.05f, 0.8f, 0.3f))),
                imageProvider = jvmProvider,
            )

            val extracted = PdfTextExtractor.extract(output)
            assertFalse("Secret text MUST be completely absent: [$extracted]", extracted.contains("TOP_SECRET_SSN_123_45_6789"))
            assertTrue("Unredacted page text MUST be preserved: [$extracted]", extracted.contains("PUBLIC_SUMMARY_PAGE_TWO"))
        } finally {
            input.delete()
            output.delete()
        }
    }
}
