package ai.tahadeab.aravision.core.pdf

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import org.junit.Assert.*
import org.junit.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO

class SecureRedactorTest {
    private fun createTwoPagePdf(target: File) {
        PDDocument().use { doc ->
            // Page 0: sensitive secret text
            val p0 = PDPage(PDRectangle.A4)
            doc.addPage(p0)
            PDPageContentStream(doc, p0).use { s ->
                s.beginText()
                s.setFont(PDType1Font.HELVETICA, 14f)
                s.newLineAtOffset(50f, 700f)
                s.showText("TOP_SECRET_SSN_123_45_6789")
                s.endText()
            }
            // Page 1: unredacted public text
            val p1 = PDPage(PDRectangle.A4)
            doc.addPage(p1)
            PDPageContentStream(doc, p1).use { s ->
                s.beginText()
                s.setFont(PDType1Font.HELVETICA, 14f)
                s.newLineAtOffset(50f, 700f)
                s.showText("PUBLIC_SUMMARY_PAGE_TWO")
                s.endText()
            }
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

            val jvmProvider = SecureRedactor.PageImageProvider { _, boxes, _ ->
                val img = BufferedImage(400, 560, BufferedImage.TYPE_INT_RGB)
                val g = img.createGraphics()
                g.color = Color.WHITE
                g.fillRect(0, 0, img.width, img.height)
                g.color = Color.BLACK
                for (box in boxes) {
                    g.fillRect(
                        (box.left * img.width).toInt(),
                        (box.top * img.height).toInt(),
                        ((box.right - box.left) * img.width).toInt().coerceAtLeast(1),
                        ((box.bottom - box.top) * img.height).toInt().coerceAtLeast(1),
                    )
                }
                g.dispose()
                ByteArrayOutputStream().also { ImageIO.write(img, "jpg", it) }.toByteArray()
            }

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
