package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.database.PageEntity
import ai.tahadeab.aravision.core.opencv.Preset
import ai.tahadeab.aravision.core.opencv.enhance
import ai.tahadeab.aravision.core.pdf.rasterPdfAsync
import ai.tahadeab.aravision.feature.scanner.decode
import android.content.Context
import android.graphics.Bitmap
import java.io.File
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Half-open pixel ranges keep odd-width spreads contiguous in either reading order. */
internal fun bookColumns(width: Int, gutter: Float, rightFirst: Boolean, side: Int): IntRange {
    require(width >= 2 && gutter in 0.25f..0.75f && side in 0..1)
    val cut = (width * gutter).toInt().coerceIn(1, width - 1)
    return if ((side == 0) == rightFirst) cut until width else 0 until cut
}

internal suspend fun renderWorkflowPdf(ctx: Context, pages: List<PageEntity>, output: File,
                                       book: Boolean, gutter: Float, rightFirst: Boolean, quality: Int) {
    val root = File(ctx.filesDir, "scans")
    val count = if (book) 2 else 1
    require(pages.size in 1..(500 / count))
    var spreadDigest: ByteArray? = null
    rasterPdfAsync(output, pages.size * count, quality) { index ->
        currentCoroutineContext().ensureActive()
        val page = pages[index / count]
        check(page.documentId !in ctx.excludedFromChat())
        val file = checkedSource(root, page.processedPath ?: page.originalPath)
        if (book) {
            val digest = ImageRevision.hash(file)
            if (index % 2 == 0) spreadDigest = digest
            else check(digest.contentEquals(spreadDigest))
        }
        val original = decode(file, if (book) 2800 else 2000)
        try {
            val image = if (book) {
                val columns = bookColumns(original.width, gutter, rightFirst, index % 2)
                Bitmap.createBitmap(original, columns.first, 0, columns.last - columns.first + 1, original.height)
            } else original
            try { enhance(image, Preset.AUTO) }
            finally { if (image !== original) image.recycle() }
        } finally { original.recycle() }
    }
}
