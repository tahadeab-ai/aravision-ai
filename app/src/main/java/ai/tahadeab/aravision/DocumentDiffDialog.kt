package ai.tahadeab.aravision

import ai.tahadeab.aravision.workspaceString as stringResource
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import ai.tahadeab.aravision.core.database.DocumentEntity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import ai.tahadeab.aravision.core.common.DocumentDiff
import ai.tahadeab.aravision.core.database.LibraryDao
import ai.tahadeab.aravision.core.inference.OfflineText
import ai.tahadeab.aravision.core.opencv.TextModels
import ai.tahadeab.aravision.core.pdf.PdfTextExtractor
import ai.tahadeab.aravision.feature.scanner.decode
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.File

internal fun comparisonReport(left: String, right: String, summary: String, result: DocumentDiff.Result) =
    buildString {
        appendLine("--- " + left.replace('\n', ' '))
        appendLine("+++ " + right.replace('\n', ' '))
        appendLine(summary)
        for (line in result.lines) {
            append(when (line.kind) {
                DocumentDiff.Kind.ADDED -> "+ "
                DocumentDiff.Kind.REMOVED -> "- "
                DocumentDiff.Kind.SAME -> "  "
            })
            appendLine(line.text)
        }
    }

@Composable
internal fun DocumentDiffDialog(dao: LibraryDao? = null, close: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var leftText by remember { mutableStateOf("") }
    var rightText by remember { mutableStateOf("") }
    var leftLabel by remember { mutableStateOf("") }
    var rightLabel by remember { mutableStateOf("") }
    var diff by remember { mutableStateOf<DocumentDiff.Result?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableIntStateOf(0) }
    var pickSide by remember { mutableIntStateOf(0) }
    var savedDocs by remember { mutableStateOf<List<DocumentEntity>>(emptyList()) }
    var leftId by remember { mutableStateOf<String?>(null) }
    var rightId by remember { mutableStateOf<String?>(null) }
    var leftSource by remember { mutableStateOf<WorkflowInput?>(null) }
    var rightSource by remember { mutableStateOf<WorkflowInput?>(null) }
    var report by remember { mutableStateOf<String?>(null) }
    val export = rememberLauncherForActivityResult(CreateDocument("text/plain")) { uri ->
        val body = report
        report = null
        if (uri == null || body == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val file = File.createTempFile("diff-report-", ".txt", ctx.cacheDir)
                    try {
                        file.writeText(body, Charsets.UTF_8)
                        for (source in listOfNotNull(leftSource, rightSource)) {
                            source.verify(checkNotNull(dao).workflowInput(ctx, source.pages.first().documentId))
                        }
                        currentCoroutineContext().ensureActive()
                        saveDocument(ctx, uri, file)
                    } finally { file.delete() }
                }
                status = R.string.cv_done
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { status = R.string.cv_fail }
            finally { busy = false }
        }
    }

    LaunchedEffect(dao) {
        if (dao != null) {
            runCatching {
                val docs = dao.toolDocuments(ctx)
                savedDocs = docs
            }
        }
    }

    suspend fun extractFromUri(uri: android.net.Uri): String = withContext(Dispatchers.IO) {
        val mime = ctx.contentResolver.getType(uri).orEmpty()
        val tmp = File.createTempFile("diff-", if (mime.contains("pdf")) ".pdf" else ".img", ctx.cacheDir)
        try {
            val active = currentCoroutineContext()
            requireNotNull(ctx.contentResolver.openInputStream(uri)).use { input ->
                tmp.outputStream().use { check(transferBytes(input, it, 100L * 1024 * 1024) { active.ensureActive() } > 0) }
            }
            if (mime.contains("pdf")) {
                PdfTextExtractor.extract(tmp)
            } else {
                val root = File(ctx.noBackupFilesDir, "ocr")
                TextModels.prepare(root, requireNotNull(currentCoroutineContext()[Job]))
                val bmp = decode(tmp, 2200)
                try { OfflineText.read(root, bmp) } finally { bmp.recycle() }
            }
        } finally { tmp.delete() }
    }

    val pickFile = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        status = 0
        scope.launch {
            try {
                val text = extractFromUri(uri)
                val name = uri.lastPathSegment?.substringAfterLast('/').orEmpty().ifBlank { "Document" }
                check(text.isNotBlank())
                diff = null
                if (pickSide == 0) { leftSource = null; leftId = null; leftText = text; leftLabel = name }
                else { rightSource = null; rightId = null; rightText = text; rightLabel = name }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) {
                status = R.string.cv_fail
            } finally { busy = false }
        }
    }

    Dialog(close) {
        AraGlassSurface(shape = MaterialTheme.shapes.large) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(stringResource(R.string.diff_title), style = MaterialTheme.typography.titleLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = !busy, onClick = {
                        pickSide = 0
                        runCatching { pickFile.launch(arrayOf("application/pdf", "image/*")) }
                    }, modifier = Modifier.weight(1f)) {
                        Text(leftLabel.ifBlank { stringResource(R.string.diff_pick_a) }, maxLines = 1)
                    }
                    OutlinedButton(enabled = !busy, onClick = {
                        pickSide = 1
                        runCatching { pickFile.launch(arrayOf("application/pdf", "image/*")) }
                    }, modifier = Modifier.weight(1f)) {
                        Text(rightLabel.ifBlank { stringResource(R.string.diff_pick_b) }, maxLines = 1)
                    }
                }
                if (savedDocs.isNotEmpty() && dao != null) {
                    Text(stringResource(R.string.diff_from_library), style = MaterialTheme.typography.labelSmall)
                    for (side in 0..1) {
                        Text(stringResource(if (side == 0) R.string.diff_pick_a else R.string.diff_pick_b))
                        DocumentChoice(savedDocs, if (side == 0) leftId else rightId, !busy) { doc ->
                            busy = true
                            status = 0
                            scope.launch {
                                try {
                                    val (source, text) = withContext(Dispatchers.IO) {
                                        val snapshot = dao.workflowInput(ctx, doc.id)
                                        val pages = snapshot.pages
                                        require(pages.isNotEmpty() && pages.all { !it.ocrText.isNullOrBlank() })
                                        snapshot to pages.joinToString("\n") { it.ocrText.orEmpty() }
                                    }
                                    diff = null
                                    if (side == 0) { leftSource = source; leftId = doc.id; leftText = text; leftLabel = doc.title }
                                    else { rightSource = source; rightId = doc.id; rightText = text; rightLabel = doc.title }
                                } catch (cancel: CancellationException) { throw cancel }
                                catch (_: Exception) { status = R.string.diff_need_text }
                                finally { busy = false }
                            }
                        }
                    }
                }
                Button(
                    enabled = !busy && leftText.isNotBlank() && rightText.isNotBlank(),
                    onClick = {
                        status = 0
                        if (listOf(leftText,rightText).any { it.count { c -> c == '\n' } >= 600 }) {
                            status = R.string.diff_limit
                        } else {
                            busy = true
                            scope.launch {
                                try {
                                    diff = withContext(Dispatchers.Default) { DocumentDiff.compare(leftText, rightText) }
                                } finally { busy = false }
                            }
                        }
                    },
                ) { Text(stringResource(R.string.diff_compare)) }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (status != 0) Text(stringResource(status))
                diff?.let { result ->
                    OutlinedButton(enabled = !busy, onClick = {
                        val summary = ctx.getString(R.string.diff_summary, result.summary.added,
                            result.summary.removed, result.summary.similarityPercent)
                        report = comparisonReport(leftLabel, rightLabel, summary, result)
                        runCatching { export.launch("AraVision-comparison.txt") }.onFailure {
                            report = null
                            status = R.string.cv_fail
                        }
                    }) { Text(stringResource(R.string.diff_export)) }
                    Text(
                        stringResource(
                            R.string.diff_summary,
                            result.summary.added,
                            result.summary.removed,
                            result.summary.similarityPercent,
                        ),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Column(
                        Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        result.lines.forEach { line ->
                            val bg = when (line.kind) {
                                DocumentDiff.Kind.ADDED -> Color(0xFF1B5E20).copy(alpha = 0.20f)
                                DocumentDiff.Kind.REMOVED -> Color(0xFFB71C1C).copy(alpha = 0.20f)
                                DocumentDiff.Kind.SAME -> Color.Transparent
                            }
                            val prefix = when (line.kind) {
                                DocumentDiff.Kind.ADDED -> "+ "
                                DocumentDiff.Kind.REMOVED -> "- "
                                DocumentDiff.Kind.SAME -> "  "
                            }
                            Text(
                                prefix + line.text,
                                modifier = Modifier.fillMaxWidth().background(bg).padding(horizontal = 6.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
                TextButton(close) { Text(stringResource(R.string.close)) }
            }
        }
    }
}
