package ai.tahadeab.aravision

import ai.tahadeab.aravision.workspaceString as stringResource
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import ai.tahadeab.aravision.core.database.*
import ai.tahadeab.aravision.core.inference.AraDegDocRuntime
import ai.tahadeab.aravision.core.inference.LibraryRagEngine
import ai.tahadeab.aravision.core.opencv.DetectorModels
import ai.tahadeab.aravision.core.opencv.NcnnYoloSegDetector
import ai.tahadeab.aravision.core.opencv.VlmFiles
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.File

/**
 * Glassmorphic "Ask AI Library" dialog (100% on-device Local Document RAG).
 * Retrieves top-K pages from Room FTS5 `page_search`, builds a grounded AR/EN prompt,
 * runs through AraDegDocRuntime (Single-Model-In-Memory) when weights are ready, or
 * shows an instant local extractive answer with clickable citations + download CTA.
 */
@Composable
internal fun AskLibraryDialog(
    dao: LibraryDao,
    openDocument: (String) -> Unit,
    close: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var question by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<LibraryRagEngine.RagResult?>(null) }
    var status by remember { mutableIntStateOf(0) }
    var downloading by remember { mutableStateOf(false) }

    val vlmRuntime = remember(ctx) {
        AraDegDocRuntime(
            nativeLibDir = File(ctx.applicationInfo.nativeLibraryDir),
            modelsDir = VlmFiles.modelsDir(ctx.filesDir),
            cacheDir = ctx.cacheDir,
            releaseDetector = { NcnnYoloSegDetector.releaseActive() },
        )
    }

    Dialog(close) {
        AraGlassSurface(shape = MaterialTheme.shapes.large) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(stringResource(R.string.rag_title), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.rag_subtitle), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = question,
                    onValueChange = { question = it },
                    label = { Text(stringResource(R.string.rag_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3,
                )
                Button(
                    enabled = !busy && question.isNotBlank(),
                    onClick = {
                        busy = true
                        status = 0
                        scope.launch {
                            try {
                                val ragResult = withContext(Dispatchers.IO) {
                                    val docs = dao.recent().first().associateBy { it.id }
                                    val hitIds = runCatching { dao.searchMatchingPageIds(question, 30) }.getOrDefault(emptyList())
                                    val candidates = if (hitIds.isNotEmpty()) {
                                        dao.pagesByIds(hitIds).filter { !it.ocrText.isNullOrBlank() }
                                    } else {
                                        dao.ocrPages(30)
                                    }
                                    val chunks = candidates.mapNotNull { p ->
                                        val doc = docs[p.documentId] ?: return@mapNotNull null
                                        LibraryRagEngine.PageChunk(doc.id, doc.title, p.position, p.ocrText.orEmpty())
                                    }
                                    val vlmReady = vlmRuntime.canRunVlm()
                                    LibraryRagEngine.ask(
                                        question = question,
                                        chunks = chunks,
                                        topK = 5,
                                        vlmReady = vlmReady,
                                        vlmRunner = if (vlmReady) {
                                            { prompt, topCitation ->
                                                val targetPage = candidates.firstOrNull {
                                                    it.documentId == topCitation.documentId && it.position == topCitation.pageNumber - 1
                                                } ?: dao.pages(topCitation.documentId).firstOrNull { it.position == topCitation.pageNumber - 1 }
                                                val imgPath = targetPage?.processedPath ?: targetPage?.originalPath
                                                val imgBytes = imgPath?.let { File(it) }?.takeIf { it.isFile }?.readBytes() ?: ByteArray(0)
                                                if (imgBytes.isNotEmpty()) vlmRuntime.runPrompt(imgBytes, prompt, maxTokens = 384)
                                                else ""
                                            }
                                        } else null,
                                    )
                                }
                                result = ragResult
                                if (ragResult.citations.isEmpty()) status = R.string.rag_no_matches
                            } catch (_: Exception) {
                                status = R.string.cv_fail
                            } finally {
                                busy = false
                            }
                        }
                    },
                ) { Text(stringResource(R.string.rag_ask_button)) }

                if (busy || downloading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (status != 0) Text(stringResource(status))

                result?.let { rag ->
                    if (rag.answer.isNotBlank()) {
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Text(rag.answer, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (rag.citations.isNotEmpty()) {
                        Text(stringResource(R.string.rag_sources), style = MaterialTheme.typography.labelLarge)
                        rag.citations.forEach { citation ->
                            OutlinedButton(
                                onClick = { close(); openDocument(citation.documentId) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(citation.label, maxLines = 1)
                            }
                        }
                    }
                    if (rag.needsVlmDownload) {
                        OutlinedButton(
                            enabled = !downloading,
                            onClick = {
                                downloading = true
                                scope.launch {
                                    try {
                                        withContext(Dispatchers.IO) {
                                            VlmFiles.install(ctx.filesDir, requireNotNull(coroutineContext[Job])) {}
                                        }
                                        status = R.string.model_ready
                                    } catch (_: Exception) {
                                        status = R.string.model_network
                                    } finally {
                                        downloading = false
                                    }
                                }
                            },
                        ) { Text(stringResource(R.string.rag_download_vlm)) }
                    }
                }
                TextButton(close) { Text(stringResource(R.string.close)) }
            }
        }
    }
}
