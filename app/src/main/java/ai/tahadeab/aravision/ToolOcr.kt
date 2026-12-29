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
        kotlinx.coroutines.runInterruptible { runtime.ocr(file.modelBytes()) }
    } else {
        val bitmap = decode(file, 2200)
        try { OfflineText.read(root, bitmap) } finally { bitmap.recycle() }
    }
    job.ensureActive()
    if (text.isNotBlank()) persistOcr(ctx, page, digest, text, vision)
    return text
}

private const val MODEL_IMAGE_LIMIT = 32L * 1024 * 1024

/** Check before allocation and reject truncation or growth rather than feeding a partial image. */
internal fun File.modelBytes(limit: Long = MODEL_IMAGE_LIMIT): ByteArray {
    val expected = length()
    require(expected in 1L..limit && expected <= Int.MAX_VALUE)
    return java.io.DataInputStream(inputStream().buffered()).use { input ->
        val data = ByteArray(expected.toInt())
        input.readFully(data)
        check(input.read() == -1)
        data
    }
}

internal fun Context.citedImage(page: PageEntity?): ByteArray {
    if (page == null || page.documentId in excludedFromChat()) return ByteArray(0)
    val source = checkedSource(File(filesDir, "scans"), page.processedPath ?: page.originalPath)
    return source.modelBytes()
}

/** Unknown-length providers are streamed into private cache, with cancellation between blocks. */
internal suspend fun Context.importModelImage(uri: android.net.Uri): ByteArray {
    val task = currentCoroutineContext()
    val temp = File.createTempFile("model-input-", ".tmp", cacheDir)
    return try {
        requireNotNull(contentResolver.openInputStream(uri)).use { input ->
            temp.outputStream().use { output ->
                transferBytes(input, output, MODEL_IMAGE_LIMIT) { task.ensureActive() }
            }
        }
        task.ensureActive()
        temp.modelBytes()
    } finally { temp.delete() }
}
