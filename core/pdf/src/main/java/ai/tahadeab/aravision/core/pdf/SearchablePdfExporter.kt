package ai.tahadeab.aravision.core.pdf

import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.io.IOException
import java.text.Bidi

object SearchablePdfExporter {
    /** Top-left pixel coordinates on the final, already cropped and rotated image. */
    data class OcrLine(
        val text: String,
        val leftPx: Float,
        val topPx: Float,
        val rightPx: Float,
        val bottomPx: Float,
    )

    data class PageInput(
        val imageFile: File,
        val ocrText: String? = null,
        val widthPx: Int = 595,
        val heightPx: Int = 842,
        val lines: List<OcrLine> = emptyList(),
        // Text-only callers can omit the background. Scanned pages must never lose it.
        val requireImage: Boolean = false,
    )

    fun export(
        pages: List<PageInput>,
        outputFile: File,
        fontFile: File? = findSystemFont(),
        checkActive: () -> Unit = {},
    ): File {
        require(pages.size in 1..500)
        val directory = requireNotNull(outputFile.absoluteFile.parentFile)
        check(directory.isDirectory || directory.mkdirs())
        val memory = MemoryUsageSetting.setupMixed(16L * 1024 * 1024).setTempDir(directory)
        PDDocument(memory).use { doc ->
            val font = fontFile?.takeIf { it.isFile && it.canRead() }?.let {
                try {
                    PDType0Font.load(doc, it)
                } catch (_: IOException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                }
            }
            for (input in pages) {
                checkActive()
                require(input.widthPx > 0 && input.heightPx > 0)
                val width = PDRectangle.A4.width
                val height = (width * input.heightPx / input.widthPx).coerceIn(100f, 4000f)
                val page = PDPage(PDRectangle(width, height))
                doc.addPage(page)
                val fallback = InvisibleUnicodeFont(doc, page)
                PDPageContentStream(doc, page).use { stream ->
                    val hasImage = input.imageFile.isFile
                    check(hasImage || !input.requireImage) { "Missing scanned page" }
                    if (hasImage) {
                        val image = PDImageXObject.createFromFileByContent(input.imageFile, doc)
                        stream.drawImage(image, 0f, 0f, width, height)
                    }
                    for (line in input.positionedLines()) {
                        checkActive()
                        val logical = line.text.replace('\t', ' ')
                        if (logical.isBlank()) continue
                        require(logical.length <= 16_000 && Charsets.UTF_16BE.newEncoder().canEncode(logical)) {
                            "Invalid or oversized OCR line"
                        }
                        val visual = visualOrder(logical)
                        val left = line.leftPx * width / input.widthPx
                        val bottom = height - line.bottomPx * height / input.heightPx
                        val boxWidth = (line.rightPx - line.leftPx) * width / input.widthPx
                        val boxHeight = (line.bottomPx - line.topPx) * height / input.heightPx
                        val advance = try {
                            font?.getStringWidth(visual)?.div(1000f)?.takeIf { it > 0f }
                        } catch (_: IllegalArgumentException) {
                            // Missing glyph. Preserve the entire line in the Unicode fallback.
                            null
                        }
                        val units = advance ?: (visual.codePointCount(0, visual.length) * .6f)
                        stream.appendRawCommands("/Span << /ActualText <FEFF${utf16Hex(logical)}> >> BDC\n")
                        stream.beginText()
                        stream.setRenderingMode(RenderingMode.NEITHER)
                        stream.setTextMatrix(Matrix(boxWidth / units, 0f, 0f, boxHeight, left, bottom + boxHeight * .2f))
                        if (advance != null && font != null) {
                            stream.setFont(font, 1f)
                            stream.showText(visual)
                        } else {
                            stream.appendRawCommands(fallback.encode(visual))
                        }
                        stream.endText()
                        stream.appendRawCommands("EMC\n")
                    }
                }
                fallback.install()
            }
            checkActive()
            doc.save(outputFile)
        }
        return outputFile
    }

    private fun PageInput.positionedLines(): Sequence<OcrLine> {
        if (lines.isNotEmpty()) {
            require(lines.size <= 10_000)
            require(lines.all {
                it.leftPx >= 0f && it.leftPx < it.rightPx && it.rightPx <= widthPx &&
                    it.topPx >= 0f && it.topPx < it.bottomPx && it.bottomPx <= heightPx &&
                    '\n' !in it.text && '\r' !in it.text
            }) { "OCR bounds must refer to the final image" }
            if (!ocrText.isNullOrBlank()) {
                require(ocrText.filterNot(Char::isWhitespace) ==
                    lines.joinToString("") { it.text }.filterNot(Char::isWhitespace)) {
                    "OCR text and line geometry disagree"
                }
            }
            return lines.asSequence()
        }
        // Legacy OCR stores only plain text. Estimate line positions without claiming exact boxes.
        val text = ocrText.orEmpty()
        require(text.length <= 1_000_000)
        val rows = text.lineSequence().filter { it.isNotBlank() }
        val count = rows.count()
        require(count <= 10_000)
        val step = heightPx * .96f / count.coerceAtLeast(1)
        val size = minOf(step * .8f, widthPx * .03f)
        return rows.mapIndexed { index, row ->
            val top = heightPx * .02f + step * index
            val width = minOf(widthPx * .96f, size * .6f * row.length)
            val left = if (Bidi(row, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT).baseIsLeftToRight()) {
                widthPx * .02f
            } else {
                widthPx * .98f - width
            }
            OcrLine(row, left, top, left + width, top + size)
        }
    }

    /** PDF readers reorder visual runs on extraction. ActualText carries the original logical line. */
    private fun visualOrder(text: String): String {
        val bidi = Bidi(text, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT)
        if (bidi.isLeftToRight) return text
        val runs = Array(bidi.runCount) { it }
        val levels = ByteArray(runs.size) { bidi.getRunLevel(it).toByte() }
        Bidi.reorderVisually(levels, 0, runs, 0, runs.size)
        return buildString {
            if (bidi.isMixed && !bidi.baseIsLeftToRight()) append('\u200F')
            for (i in runs) {
                val part = text.substring(bidi.getRunStart(i), bidi.getRunLimit(i))
                if (bidi.getRunLevel(i) % 2 == 0) append(part) else append(part.reversed())
            }
        }
    }

    private fun findSystemFont() = sequenceOf(
        "/system/fonts/NotoNaskhArabic-Regular.ttf",
        "/system/fonts/DroidSansArabic.ttf",
        "/system/fonts/Roboto-Regular.ttf",
    ).map(::File).firstOrNull { it.isFile && it.canRead() }
}
