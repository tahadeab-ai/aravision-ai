package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.database.LibraryDao
import ai.tahadeab.aravision.core.database.PageEntity
import ai.tahadeab.aravision.core.inference.AraDegDocRuntime
import ai.tahadeab.aravision.core.inference.OfflineText
import ai.tahadeab.aravision.core.opencv.TextModels
import ai.tahadeab.aravision.feature.scanner.decode
import android.content.Context
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.withLock

// Only the final check and write share a lock with vault moves. Never hold it during inference.
internal suspend fun LibraryDao.persistOcr(ctx: Context, page: PageEntity, sourceHash: ByteArray,
                                         text: String, vision: Boolean) = vaultTransition.withLock {
    require(text.isNotBlank() && page.documentId !in ctx.excludedFromChat())
    val file = checkedSource(File(ctx.filesDir, "scans"), page.processedPath ?: page.originalPath)
    check(MessageDigest.isEqual(sourceHash, ImageRevision.hash(file)))
    currentCoroutineContext().ensureActive()
    val engine = if (vision) "aradegdoc-vlm" else "tesseract-ara-eng"
    check(storeText(page.id, page.documentId, page.originalPath, page.processedPath,
        page.ocrText, text, engine) == 1)
}

internal suspend fun LibraryDao.toolText(ctx: Context, page: PageEntity, runtime: AraDegDocRuntime): String {
    val job = currentCoroutineContext().job
    job.ensureActive()
    require(page.documentId !in ctx.excludedFromChat())
    page.ocrText?.takeIf { it.isNotBlank() }?.let { return it }
    val file = checkedSource(File(ctx.filesDir, "scans"), page.processedPath ?: page.originalPath)
    val vision = runtime.canRunVlm()
    val root = File(ctx.noBackupFilesDir, "ocr")
    if (!vision) TextModels.prepare(root, job)
    val digest = ImageRevision.hash(file)
    val text = if (vision) {
        require(file.length() in 1L..32L * 1024 * 1024)
        runtime.ocr(file.readBytes())
    } else {
        val bitmap = decode(file, 2200)
        try { OfflineText.read(root, bitmap) } finally { bitmap.recycle() }
    }
    job.ensureActive()
    if (text.isNotBlank()) persistOcr(ctx, page, digest, text, vision)
    return text
}
