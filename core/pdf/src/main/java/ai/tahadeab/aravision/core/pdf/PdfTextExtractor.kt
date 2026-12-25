package ai.tahadeab.aravision.core.pdf

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File

/**
 * Extracts embedded text from unencrypted PDFs via the bundled PDFBox-Android dependency,
 * keeping pdfbox encapsulated inside `:core:pdf`.
 */
object PdfTextExtractor {
    fun init(context: Context) {
        PDFBoxResourceLoader.init(context)
    }

    fun extract(source: File): String =
        PDDocument.load(source).use { doc ->
            PDFTextStripper().getText(doc).orEmpty()
        }
}
