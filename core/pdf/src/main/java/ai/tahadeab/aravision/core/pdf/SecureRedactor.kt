package ai.tahadeab.aravision.core.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * True destructive PDF redaction.
 *
 * For every page that has one or more [NormalizedRect] redaction boxes, the page is rasterized,
 * solid opaque black rectangles are burned directly into the pixels, and ONLY the flattened image
 * is written back to a fresh [PDPage]. This permanently strips all underlying selectable text,
 * annotations, and metadata on redacted pages. Unredacted pages are copied cleanly.
 */
object SecureRedactor {
    data class NormalizedRect(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
    ) {
        init {
            require(left in 0f..1f && right in 0f..1f && top in 0f..1f && bottom in 0f..1f)
            require(right >= left && bottom >= top)
        }
    }

    /**
     * Abstraction over page rasterization so JVM unit tests can supply a pure-Java image buffer
     * without requiring Android's native [PdfRenderer].
     */
    fun interface PageImageProvider {
        fun renderJpeg(pageIndex: Int, boxes: List<NormalizedRect>, widthPt: Float, heightPt: Float): ByteArray
    }

    fun redactPages(
        inputPdf: File,
        outputPdf: File,
        pageBoxes: Map<Int, List<NormalizedRect>>,
        imageProvider: PageImageProvider? = null,
    ): File {
        require(inputPdf.isFile) { "Input PDF does not exist: ${inputPdf.path}" }
        outputPdf.parentFile?.mkdirs()

        val activeBoxes = pageBoxes.filterValues { it.isNotEmpty() }
        val provider = imageProvider ?: androidRendererProvider(inputPdf)

        PDDocument.load(inputPdf).use { src ->
            PDDocument().use { dst ->
                for (i in 0 until src.numberOfPages) {
                    val srcPage = src.getPage(i)
                    val boxes = activeBoxes[i]
                    if (boxes.isNullOrEmpty()) {
                        // Copy unredacted page cleanly.
                        dst.importPage(srcPage)
                    } else {
                        val mediaBox = srcPage.mediaBox ?: PDRectangle.A4
                        val jpegBytes = provider.renderJpeg(i, boxes, mediaBox.width, mediaBox.height)
                        val freshPage = PDPage(PDRectangle(mediaBox.width, mediaBox.height))
                        dst.addPage(freshPage)
                        val pdImage = PDImageXObject.createFromByteArray(dst, jpegBytes, "redacted-$i.jpg")
                        PDPageContentStream(dst, freshPage).use { stream ->
                            stream.drawImage(pdImage, 0f, 0f, mediaBox.width, mediaBox.height)
                        }
                    }
                }
                dst.save(outputPdf)
            }
        }
        return outputPdf
    }

    private fun androidRendererProvider(inputPdf: File): PageImageProvider = PageImageProvider { pageIndex, boxes, widthPt, heightPt ->
        val pfd = ParcelFileDescriptor.open(inputPdf, ParcelFileDescriptor.MODE_READ_ONLY)
        try {
            PdfRenderer(pfd).use { renderer ->
                renderer.openPage(pageIndex).use { page ->
                    val dpiScale = 2.0f
                    val w = (widthPt * dpiScale).toInt().coerceIn(300, 2400)
                    val h = (heightPt * dpiScale).toInt().coerceIn(300, 3400)
                    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    try {
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val canvas = Canvas(bitmap)
                        val paint = Paint().apply {
                            color = Color.BLACK
                            style = Paint.Style.FILL
                            isAntiAlias = false
                        }
                        for (box in boxes) {
                            canvas.drawRect(
                                box.left * w,
                                box.top * h,
                                box.right * w,
                                box.bottom * h,
                                paint,
                            )
                        }
                        val out = ByteArrayOutputStream()
                        check(bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out))
                        out.toByteArray()
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        } finally {
            pfd.close()
        }
    }
}
