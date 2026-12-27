package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.database.DocumentEntity
import ai.tahadeab.aravision.core.database.LibraryDao
import ai.tahadeab.aravision.core.database.PageEntity
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

// Preserve persisted 0/1 selections. Automatic honors controls that only CameraX supports.
internal fun useLocalScanner(engine: Int, mode: Int, autoShutter: Boolean) =
    engine == 1 || (engine != 0 && (mode != 0 || autoShutter))

internal suspend fun persistScan(ctx: Context, dao: LibraryDao, uris: List<Uri>) {
    require(uris.size in 1..20)
    val dir = File(ctx.filesDir, "scans")
    check(dir.isDirectory || dir.mkdirs())
    val docId = UUID.randomUUID().toString()
    val staged = mutableListOf<File>()
    var committed = false
    try {
        val pages = uris.mapIndexed { index, uri ->
            currentCoroutineContext().ensureActive()
            val out = File.createTempFile("capture-", ".jpg", dir)
            staged.add(out)
            checkNotNull(ctx.contentResolver.openInputStream(uri)).use { input ->
                out.outputStream().use { output ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                    }
                    output.fd.sync()
                }
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(out.path, bounds)
            check(bounds.outWidth > 0 && bounds.outHeight > 0 && bounds.outMimeType == "image/jpeg")
            PageEntity(UUID.randomUUID().toString(), docId, index, out.path)
        }
        val now = System.currentTimeMillis()
        val date = DateFormat.getDateInstance(DateFormat.SHORT, Locale.US).format(Date(now)).replace('/', '-')
        currentCoroutineContext().ensureActive()
        withContext(NonCancellable) {
            dao.save(DocumentEntity(docId, "Scan_$date", now), pages)
            committed = true
        }
    } finally {
        if (!committed) staged.forEach { it.delete() }
    }
}
