package ai.tahadeab.aravision.core.pdf

import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Exports a list of page images as a PDF with an invisible selectable OCR text layer
 * (`RenderingMode.NEITHER`) so PDF readers and search tools can index/copy text.
 *
 * Uses on-device Unicode TTF fonts via [PDType0Font.load] when available so Arabic and mixed
 * scripts never crash WinAnsi encoding; falls back to an asset-free raw PDF `/Type1 /Helvetica`
 * font dictionary when no system TTF exists (e.g., headless JVM unit tests without `PDFBoxResourceLoader`).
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
            val unicodeFont: PDType0Font? = if (fontFile != null && fontFile.isFile) {
                runCatching { PDType0Font.load(doc, fontFile) }.getOrNull()
            } else null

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

                val text = input.ocrText.orEmpty().trim()
                val hasImage = input.imageFile.isFile && input.imageFile.length() > 0L

                if (unicodeFont != null) {
                    PDPageContentStream(doc, page).use { stream ->
                        if (hasImage) {
                            val image = PDImageXObject.createFromFileByContent(input.imageFile, doc)
                            stream.drawImage(image, 0f, 0f, wPt, hPt)
                        }
                        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
                        if (lines.isNotEmpty()) {
                            val fontSize = ((hPt / (lines.size + 4).coerceAtLeast(10)) * 0.72f).coerceIn(6f, 18f)
                            val lineStep = (hPt - 24f) / lines.size.coerceAtLeast(1)
                            stream.beginText()
                            stream.setRenderingMode(RenderingMode.NEITHER)
                            stream.setFont(unicodeFont, fontSize)
                            lines.forEachIndexed { idx, line ->
                                val y = (hPt - 18f - idx * lineStep).coerceAtLeast(6f)
                                stream.newLineAtOffset(if (idx == 0) 12f else 0f, if (idx == 0) y else -lineStep)
                                runCatching { stream.showText(line) }
                            }
                            stream.endText()
                        }
                    }
                } else {
                    // Asset-free fallback: draw image (if any) + raw PDF Type1 /Helvetica stream.
                    if (hasImage) {
                        PDPageContentStream(doc, page).use { stream ->
                            val image = PDImageXObject.createFromFileByContent(input.imageFile, doc)
                            stream.drawImage(image, 0f, 0f, wPt, hPt)
                        }
                    }
                    val lines = text.lineSequence()
                        .map { sanitizeForWinAnsi(it.trim()) }
                        .filter { it.isNotEmpty() }
                        .toList()
                    if (lines.isNotEmpty()) {
                        appendRawInvisibleText(doc, page, lines, hPt)
                    }
                }
            }
            doc.save(outputFile)
        }
        return outputFile
    }

    private fun appendRawInvisibleText(doc: PDDocument, page: PDPage, lines: List<String>, hPt: Float) {
        val fontDict = COSDictionary().apply {
            setItem(COSName.TYPE, COSName.FONT)
            setItem(COSName.SUBTYPE, COSName.TYPE1)
            setItem(COSName.BASE_FONT, COSName.getPDFName("Helvetica"))
            setItem(COSName.ENCODING, COSName.WIN_ANSI_ENCODING)
        }
        val resources = page.resources ?: com.tom_roush.pdfbox.pdmodel.PDResources().also { page.resources = it }
        val resourcesCos = resources.cosObject
        val fontsDict = (resourcesCos.getDictionaryObject(COSName.FONT) as? COSDictionary)
            ?: COSDictionary().also { resourcesCos.setItem(COSName.FONT, it) }
        fontsDict.setItem(COSName.getPDFName("F1"), fontDict)

        val fontSize = ((hPt / (lines.size + 4).coerceAtLeast(10)) * 0.72f).coerceIn(6f, 18f)
        val lineStep = (hPt - 24f) / lines.size.coerceAtLeast(1)
        val commands = buildString {
            appendLine("BT")
            appendLine("3 Tr") // RenderingMode.NEITHER (invisible, selectable/searchable)
            appendLine("/F1 $fontSize Tf")
            lines.forEachIndexed { idx, line ->
                val escaped = line.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")
                if (idx == 0) {
                    val y = (hPt - 18f).coerceAtLeast(6f)
                    appendLine("12 $y Td")
                } else {
                    appendLine("0 ${-lineStep} Td")
                }
                appendLine("($escaped) Tj")
            }
            appendLine("ET")
        }
        val stream = PDStream(doc, ByteArrayInputStream(commands.toByteArray(StandardCharsets.ISO_8859_1)))
        val existing = page.cosObject.getDictionaryObject(COSName.CONTENTS)
        if (existing == null) {
            page.setContents(stream)
        } else {
            val arr = if (existing is com.tom_roush.pdfbox.cos.COSArray) existing
            else com.tom_roush.pdfbox.cos.COSArray().apply { add(existing) }
            arr.add(stream.cosObject)
            page.cosObject.setItem(COSName.CONTENTS, arr)
        }
    }

    private fun findSystemFont(): File? =
        candidateSystemFonts.map(::File).firstOrNull { it.isFile && it.canRead() }

    internal fun sanitizeForWinAnsi(input: String): String =
        buildString(input.length) {
            for (ch in input) {
                if (ch.code in 0x20..0x7E) append(ch)
                else if (ch == '\t') append(' ')
            }
        }.trim()
}
