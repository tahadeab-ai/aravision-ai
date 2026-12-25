package ai.tahadeab.aravision.core.pdf

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import java.io.File

/**
 * Exports a list of page images as a PDF with an invisible selectable OCR text layer
 * (`RenderingMode.NEITHER`) so PDF readers and search tools can index/copy text.
 *
 * Uses on-device Unicode TTF fonts via [PDType0Font.load] when available so Arabic and mixed
 * scripts never crash WinAnsi encoding; falls back to ASCII-filtered [PDType1Font.HELVETICA]
 * only when no system TTF exists (e.g., headless JVM unit tests).
 */
object SearchablePdfExporter {
    data class PageInput(
        val imageFile: File,
        val ocrText: String? = null,
        val widthPx: Int = 595,
        val heightPx: Int = 842,
    )

    private val candidateSystemFonts = listOf(
        "/system/fonts/NotoNaskhArabic-Regular.ttf",
        "/system/fonts/DroidSansArabic.ttf",
        "/system/fonts/Roboto-Regular.ttf",
    )

    fun export(
        pages: List<PageInput>,
        outputFile: File,
        fontFile: File? = findSystemFont(),
    ): File {
        require(pages.isNotEmpty()) { "At least one page is required" }
        outputFile.parentFile?.mkdirs()

        PDDocument().use { doc ->
            val loadedFont: PDFont = loadUnicodeFontOrFallback(doc, fontFile)
            val isUnicodeFont = loadedFont is PDType0Font

            for (input in pages) {
                val wPt = PDRectangle.A4.width
                val aspect = if (input.widthPx > 0 && input.heightPx > 0) {
                    input.heightPx.toFloat() / input.widthPx.toFloat()
                } else {
                    PDRectangle.A4.height / PDRectangle.A4.width
                }
                val hPt = (wPt * aspect).coerceIn(100f, 4000f)
                val page = PDPage(PDRectangle(wPt, hPt))
                doc.addPage(page)

                PDPageContentStream(doc, page).use { stream ->
                    if (input.imageFile.isFile && input.imageFile.length() > 0L) {
                        val image = PDImageXObject.createFromFileByContent(input.imageFile, doc)
                        stream.drawImage(image, 0f, 0f, wPt, hPt)
                    }

                    val text = input.ocrText.orEmpty().trim()
                    if (text.isNotEmpty()) {
                        val lines = text.lineSequence()
                            .map { line ->
                                if (isUnicodeFont) line.trim()
                                else sanitizeForWinAnsi(line.trim())
                            }
                            .filter { it.isNotEmpty() }
                            .toList()
                        if (lines.isNotEmpty()) {
                            val fontSize = ((hPt / (lines.size + 4).coerceAtLeast(10)) * 0.72f).coerceIn(6f, 18f)
                            val lineStep = (hPt - 24f) / lines.size.coerceAtLeast(1)
                            stream.beginText()
                            stream.setRenderingMode(RenderingMode.NEITHER)
                            stream.setFont(loadedFont, fontSize)
                            lines.forEachIndexed { idx, line ->
                                val y = (hPt - 18f - idx * lineStep).coerceAtLeast(6f)
                                stream.newLineAtOffset(if (idx == 0) 12f else 0f, if (idx == 0) y else -lineStep)
                                runCatching { stream.showText(line) }
                            }
                            stream.endText()
                        }
                    }
                }
            }
            doc.save(outputFile)
        }
        return outputFile
    }

    private fun findSystemFont(): File? =
        candidateSystemFonts.map(::File).firstOrNull { it.isFile && it.canRead() }

    private fun loadUnicodeFontOrFallback(doc: PDDocument, fontFile: File?): PDFont {
        if (fontFile != null && fontFile.isFile) {
            runCatching { return PDType0Font.load(doc, fontFile) }
        }
        return PDType1Font.HELVETICA
    }

    internal fun sanitizeForWinAnsi(input: String): String =
        buildString(input.length) {
            for (ch in input) {
                if (ch.code in 0x20..0x7E) append(ch)
                else if (ch == '\t') append(' ')
            }
        }.trim()
}
