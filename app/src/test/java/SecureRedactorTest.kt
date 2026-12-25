package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.pdf.PdfTextExtractor
import ai.tahadeab.aravision.core.pdf.SearchablePdfExporter
import ai.tahadeab.aravision.core.pdf.SecureRedactor
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class SecureRedactorTest {
    private val minimalBlackJpeg: ByteArray = Base64.getDecoder().decode(
        "/9j/4AAQSkZJRgABAQEASABIAAD/2wBDAP//////////////////////////////////////////////////////////////////////////////////////" +
            "wgALCAABAAEBAREA/8QAFBABAAAAAAAAAAAAAAAAAAAAAP/aAAgBAQABPxA="
    )

    @Test
    fun redactedSecretTextIsCompletelyAbsentFromExtractedOutput() {
        PdfTextExtractor.init(RuntimeEnvironment.getApplication())
        val input = File.createTempFile("redact-in-", ".pdf")
        val output = File.createTempFile("redact-out-", ".pdf")
        val missingImg = File.createTempFile("empty-", ".jpg").apply { delete() }
        try {
            SearchablePdfExporter.export(
                pages = listOf(
                    SearchablePdfExporter.PageInput(missingImg, "TOP_SECRET_SSN_123_45_6789", 595, 842),
                    SearchablePdfExporter.PageInput(missingImg, "PUBLIC_SUMMARY_PAGE_TWO", 595, 842),
                ),
                outputFile = input,
                fontFile = null,
            )
            assertTrue(PdfTextExtractor.extract(input).contains("TOP_SECRET_SSN_123_45_6789"))

            val jvmProvider = SecureRedactor.PageImageProvider { _, _, _, _ -> minimalBlackJpeg }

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
