package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.database.*
import ai.tahadeab.aravision.core.inference.LibraryRagEngine
import android.content.Context
import kotlinx.coroutines.flow.first

internal fun Context.excludedFromChat(): Set<String> =
    getSharedPreferences("workspace", Context.MODE_PRIVATE).getStringSet("private_ids", emptySet()).orEmpty().toSet()

internal suspend fun LibraryDao.toolDocuments(ctx: Context): List<DocumentEntity> {
    val hidden = ctx.excludedFromChat()
    return recent().first().filterNot { it.archived || it.trashed || it.id in hidden }
}

internal suspend fun LibraryDao.toolPages(ctx: Context, id: String): List<PageEntity> {
    require(id !in ctx.excludedFromChat() && activeDocuments(listOf(id)).singleOrNull()?.id == id)
    return pages(id)
}

internal suspend fun LibraryDao.libraryEvidence(ctx: Context, query: String, scope: String? = null):
    Pair<List<PageEntity>, List<LibraryRagEngine.PageChunk>> {
    val excluded = ctx.excludedFromChat()
    if (scope != null && scope in excluded) return emptyList<PageEntity>() to emptyList()
    val terms = LibraryRagEngine.queryTerms(query)
    if (terms.isEmpty()) return emptyList<PageEntity>() to emptyList()
    // Also search original spellings because existing FTS rows retain Arabic orthography.
    val match = (terms + Regex("[\\p{L}\\p{N}]+").findAll(query.take(256)).map { it.value.lowercase() }
        .filter { LibraryRagEngine.queryTerms(it).isNotEmpty() }.toList()).distinct().take(12).joinToString(" ")
    val pages = mutableListOf<PageEntity>()
    val chunks = mutableListOf<LibraryRagEngine.PageChunk>()
    var offset = 0
    while (pages.size < 30) {
        val ids = searchMatchingPageIds(match, 30, offset, scope)
        if (ids.isEmpty()) break
        val byId = pagesByIds(ids).associateBy { it.id }
        val docs = activeDocuments(byId.values.map { it.documentId }.distinct()).associateBy { it.id }
        for ((index, id) in ids.withIndex()) {
            val page = byId[id] ?: continue
            if (scope != null && page.documentId != scope) continue
            if (page.documentId in excluded || page.ocrText.isNullOrBlank()) continue
            val doc = docs[page.documentId] ?: continue
            pages.add(page)
            chunks.add(LibraryRagEngine.PageChunk(page.documentId, doc.title, page.position, page.ocrText.orEmpty(), offset + index))
            if (pages.size == 30) break
        }
        if (ids.size < 30) break
        offset += ids.size
    }
    // Visibility can change while Room loads subsequent batches.
    if (pages.isEmpty()) return pages to chunks
    val hiddenNow = ctx.excludedFromChat()
    val eligible = activeDocuments(pages.map { it.documentId }.distinct()).map { it.id }.toSet() - hiddenNow
    return pages.filter { it.documentId in eligible } to chunks.filter { it.documentId in eligible }
}
