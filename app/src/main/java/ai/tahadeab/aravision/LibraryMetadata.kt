package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.database.DocumentEntity
import ai.tahadeab.aravision.core.database.LibraryPagePath
import android.graphics.BitmapFactory
import java.io.File
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class LibraryInfo(val formats: Set<String>, val bytes: Long?)
internal enum class LibraryOrder { DATE, NAME, SIZE }

// Imported originals may have no suffix. Probe headers without allocating page bitmaps.
internal suspend fun inspectPages(groups: Map<String, List<LibraryPagePath>>) = groups.mapValues { (_, pages) ->
    val formats = sortedSetOf<String>()
    var bytes = 0L
    var complete = true
    val seen = mutableSetOf<String>()
    for (page in pages) {
        currentCoroutineContext().ensureActive()
        for (path in listOfNotNull(page.originalPath, page.processedPath)) {
            if (!seen.add(path)) continue
            val file = File(path)
            if (file.isFile) bytes += file.length() else complete = false
        }
        if (page.position==0 && page.processedPath!=null &&
            runCatching { isPdfOriginal(File(page.originalPath)) }.getOrDefault(false)) formats.add("PDF")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(page.processedPath ?: page.originalPath, bounds)
        bounds.outMimeType?.takeIf { it.startsWith("image/") }
            ?.substringAfter('/')?.uppercase()?.let { formats.add(it) }
    }
    LibraryInfo(formats, bytes.takeIf { complete })
}

internal fun libraryResults(
    docs: List<DocumentEntity>, info: Map<String, LibraryInfo>, query: String,
    format: String?, order: LibraryOrder, tags: Map<String,List<String>> = emptyMap(),
    ocrMatches: Set<String> = emptySet()
): List<DocumentEntity> {
    val term = query.trim()
    val matches = docs.filter { doc ->
        val types = info[doc.id]?.formats.orEmpty()
        (format == null || format in types) &&
            (doc.id in ocrMatches || doc.title.contains(term, true) || tags[doc.id].orEmpty().any { it.contains(term,true) } || types.any { it.contains(term, true) })
    }
    return when (order) {
        LibraryOrder.DATE -> matches.sortedByDescending { it.updatedAt }
        LibraryOrder.NAME -> matches.sortedBy { it.title.lowercase() }
        LibraryOrder.SIZE -> matches.sortedByDescending { info[it.id]?.bytes }
    }
}
