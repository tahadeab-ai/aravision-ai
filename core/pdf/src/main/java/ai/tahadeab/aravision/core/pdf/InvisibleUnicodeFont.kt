package ai.tahadeab.aravision.core.pdf

import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSFloat
import com.tom_roush.pdfbox.cos.COSInteger
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDStream

/**
 * A searchable image already provides the visible glyphs. For lines that cannot be
 * encoded by the installed TTF, use a page-local Type 3 font with a blank glyph
 * program and an explicit ToUnicode mapping for every Unicode scalar value.
 * Codes are local to a bank of at most 220 glyphs. No OCR string becomes a PDF operator.
 */
internal class InvisibleUnicodeFont(private val document: PDDocument, private val page: PDPage) {
    private val indices = linkedMapOf<Int, Int>()

    fun encode(text: String): String = buildString {
        var offset = 0
        var bank = -1
        while (offset < text.length) {
            val point = text.codePointAt(offset)
            offset += Character.charCount(point)
            val index = this@InvisibleUnicodeFont.indices.getOrPut(point) { this@InvisibleUnicodeFont.indices.size }
            if (bank != index / BANK_SIZE) {
                if (bank >= 0) append("> Tj\n")
                bank = index / BANK_SIZE
                append("/OCR$bank 1 Tf\n<")
            }
            append((FIRST + index % BANK_SIZE).toString(16).padStart(2, '0'))
        }
        if (bank >= 0) append("> Tj\n")
    }

    fun install() {
        if (indices.isEmpty()) return
        val resources = page.resources ?: PDResources().also { page.resources = it }
        val fonts = resources.cosObject.getDictionaryObject(COSName.FONT) as? COSDictionary
            ?: COSDictionary().also { resources.cosObject.setItem(COSName.FONT, it) }
        val blank = stream("600 0 d0\n")
        indices.keys.chunked(BANK_SIZE).forEachIndexed { bank, points ->
            val widths = COSArray()
            val differences = COSArray().apply { add(COSInteger.get(FIRST.toLong())) }
            val procedures = COSDictionary()
            points.indices.forEach { i ->
                val glyph = COSName.getPDFName("g$i")
                differences.add(glyph)
                widths.add(COSInteger.get(600L))
                procedures.setItem(glyph, blank)
            }
            val encoding = COSDictionary().apply {
                setItem(COSName.TYPE, COSName.ENCODING)
                setItem(COSName.DIFFERENCES, differences)
            }
            val font = COSDictionary().apply {
                setItem(COSName.TYPE, COSName.FONT)
                setItem(COSName.SUBTYPE, COSName.TYPE3)
                setItem(COSName.FONT_BBOX, numbers(0f, -200f, 600f, 800f))
                setItem(COSName.FONT_MATRIX, numbers(.001f, 0f, 0f, .001f, 0f, 0f))
                setItem(COSName.CHAR_PROCS, procedures)
                setItem(COSName.ENCODING, encoding)
                setInt(COSName.FIRST_CHAR, FIRST)
                setInt(COSName.LAST_CHAR, FIRST + points.lastIndex)
                setItem(COSName.WIDTHS, widths)
                setItem(COSName.RESOURCES, COSDictionary())
                setItem(COSName.TO_UNICODE, stream(cmap(points, bank)))
            }
            fonts.setItem(COSName.getPDFName("OCR$bank"), font)
        }
    }

    private fun stream(commands: String) =
        PDStream(document, commands.byteInputStream(Charsets.US_ASCII), COSName.FLATE_DECODE).cosObject

    private fun numbers(vararg values: Float) = COSArray().apply {
        values.forEach { add(COSFloat(it)) }
    }

    private fun cmap(points: List<Int>, bank: Int) = buildString {
        append("/CIDInit /ProcSet findresource begin\n12 dict begin\nbegincmap\n")
        append("/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def\n")
        append("/CMapName /AraOCR$bank def\n/CMapType 2 def\n")
        append("1 begincodespacerange\n<00> <FF>\nendcodespacerange\n")
        points.indices.chunked(100).forEach { block ->
            append("${block.size} beginbfchar\n")
            for (i in block) {
                append("<${(FIRST + i).toString(16)}> <")
                append(utf16Hex(String(Character.toChars(points[i]))))
                append(">\n")
            }
            append("endbfchar\n")
        }
        append("endcmap\nCMapName currentdict /CMap defineresource pop\nend\nend\n")
    }

    private companion object {
        const val FIRST = 33
        const val BANK_SIZE = 220
    }
}

internal fun utf16Hex(text: String) = buildString(text.length * 4) {
    text.forEach { append(it.code.toString(16).padStart(4, '0')) }
}
