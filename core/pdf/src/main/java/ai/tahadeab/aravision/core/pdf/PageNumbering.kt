package ai.tahadeab.aravision.core.pdf

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import java.io.File

/**
 * Stamps customizable page numbers onto any unencrypted PDF using pdfbox-android.
 */
object PageNumbering {
    enum class Position { BOTTOM_LEFT, BOTTOM_CENTER, BOTTOM_RIGHT }
    enum class Format { NUMBER_ONLY, NUMBER_OF_TOTAL }

    data class Options(
        val position: Position = Position.BOTTOM_CENTER,
        val format: Format = Format.NUMBER_OF_TOTAL,
        val fontSize: Float = 10f,
        val marginBottom: Float = 24f,
        val marginHorizontal: Float = 36f,
        val startAt: Int = 1,
    ) {
        init {
            require(fontSize in 6f..36f)
            require(marginBottom >= 4f && marginHorizontal >= 4f)
            require(startAt >= 1)
        }
    }

    fun formatLabel(pageIndexZeroBased: Int, totalPages: Int, options: Options): String {
        val number = options.startAt + pageIndexZeroBased
        val last = options.startAt + totalPages - 1
        return when (options.format) {
            Format.NUMBER_ONLY -> "$number"
            Format.NUMBER_OF_TOTAL -> "$number / $last"
        }
    }

    fun computeX(
        pageWidth: Float,
        textWidth: Float,
        position: Position,
        marginHorizontal: Float = 36f,
    ): Float = when (position) {
        Position.BOTTOM_LEFT -> marginHorizontal
        Position.BOTTOM_CENTER -> ((pageWidth - textWidth) / 2f).coerceAtLeast(marginHorizontal)
        Position.BOTTOM_RIGHT -> (pageWidth - textWidth - marginHorizontal).coerceAtLeast(marginHorizontal)
    }

    fun stamp(
        source: File,
        target: File,
        options: Options = Options(),
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): File {
        target.parentFile?.mkdirs()
        PDDocument.load(source).use { doc ->
            require(!doc.isEncrypted) { "Encrypted PDFs are not supported" }
            val total = doc.numberOfPages
            require(total > 0) { "PDF has no pages" }
            val font = PDType1Font.HELVETICA
            for (i in 0 until total) {
                val page = doc.getPage(i)
                val box = page.cropBox ?: page.mediaBox
                val label = formatLabel(i, total, options)
                val textWidth = (font.getStringWidth(label) / 1000f) * options.fontSize
                val x = box.lowerLeftX + computeX(box.width, textWidth, options.position, options.marginHorizontal)
                val y = box.lowerLeftY + options.marginBottom
                PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                    cs.beginText()
                    cs.setFont(font, options.fontSize)
                    cs.setNonStrokingColor(0.25f, 0.25f, 0.28f)
                    cs.newLineAtOffset(x, y)
                    cs.showText(label)
                    cs.endText()
                }
                onProgress(i + 1, total)
            }
            doc.save(target)
        }
        return target
    }
}
