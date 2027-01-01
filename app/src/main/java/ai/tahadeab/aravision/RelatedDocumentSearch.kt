package ai.tahadeab.aravision

import ai.tahadeab.aravision.workspaceString as stringResource
import ai.tahadeab.aravision.core.database.*
import ai.tahadeab.aravision.core.inference.MiniFiles
import ai.tahadeab.aravision.core.inference.MiniRanker
import ai.tahadeab.aravision.core.opencv.NcnnYoloSegDetector
import android.content.Context
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import java.io.File

internal fun conceptQuery(q: String) = q.length in 3..256 && q.count { it.isLetter() } >= 3 &&
    q.none { it.isDigit() } && !q.startsWith("^")

// Suggestions are never passed into grounded chat. Require two distinct documents for a margin.
internal fun relatedWinner(scores: List<Pair<String, Double>>): String? {
    if (scores.any { !it.second.isFinite() }) return null
    val best = scores.groupBy { it.first }.mapValues { it.value.maxOf { row -> row.second } }
        .entries.sortedByDescending { it.value }
    if (best.size < 2 || best[0].value < 0.45 || best[0].value - best[1].value < 0.1) return null
    return best[0].key
}

internal suspend fun LibraryDao.relatedDocument(ctx: Context, q: String, ids: List<String>): String? =
    withContext(Dispatchers.IO) {
        if (!conceptQuery(q)) return@withContext null
        val included = ids.distinct().filterNot(ctx.excludedFromChat()::contains).take(64)
        if (included.size < 2) return@withContext null
        val pages = semanticPages(included)
        if (pages.distinctBy { it.documentId }.size < 2) return@withContext null
        val job = currentCoroutineContext().job
        val root = MiniFiles.root(ctx.noBackupFilesDir)
        NcnnYoloSegDetector.releaseActive()
        val scores = MiniRanker.similarities(root, q, pages.map { it.id to it.body }) {
            job.ensureActive()
            val hidden = ctx.excludedFromChat()
            check(pages.none { it.documentId in hidden })
        }
        job.ensureActive()
        if (semanticPages(included) != pages) return@withContext null
        val hidden = ctx.excludedFromChat()
        if (pages.any { it.documentId in hidden }) return@withContext null
        relatedWinner(pages.indices.map { pages[it].documentId to scores[it] })
    }

@Composable
internal fun RelatedDocumentSearch(dao: LibraryDao, q: String, docs: List<DocumentEntity>, open: (String) -> Unit) {
    val ctx = LocalContext.current
    if (!conceptQuery(q) || docs.size < 2) return
    val installed by produceState(false, ctx, q) {
        value = withContext(Dispatchers.IO) { File(MiniFiles.root(ctx.noBackupFilesDir), "model.onnx").isFile }
    }
    if (!installed) return
    key(q, docs) {
        var running by remember { mutableStateOf<Job?>(null) }
        var hit by remember { mutableStateOf<DocumentEntity?>(null) }
        var notice by remember { mutableIntStateOf(0) }
        val scope = rememberCoroutineScope()
        Text(stringResource(R.string.related_scope))
        if (running == null) {
            OutlinedButton(onClick = {
                notice = 0
                hit = null
                running = scope.launch(start = CoroutineStart.LAZY) {
                    try {
                        val id = dao.relatedDocument(ctx, q, docs.map { it.id })
                        hit = docs.firstOrNull { it.id == id }
                        if (hit == null) notice = R.string.related_none
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { notice = R.string.cv_fail }
                    catch (_: LinkageError) { notice = R.string.cv_fail }
                    catch (_: OutOfMemoryError) { notice = R.string.cv_fail }
                    finally { running = null }
                }
                running?.start()
            }) { Text(stringResource(R.string.related_search)) }
        } else {
            LinearProgressIndicator()
            TextButton(onClick = { running?.cancel() }) { Text(stringResource(R.string.backup_cancel)) }
        }
        if (notice != 0) Text(stringResource(notice))
        hit?.let { doc ->
            TextButton(onClick = {
                scope.launch {
                    if (doc.id !in ctx.excludedFromChat() && dao.activeDocuments(listOf(doc.id)).isNotEmpty()) open(doc.id)
                    else { hit = null; notice = R.string.related_none }
                }
            }) { Text(stringResource(R.string.related_hit, doc.title)) }
        }
    }
}
