package ai.tahadeab.aravision

import ai.tahadeab.aravision.workspaceString as stringResource
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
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
import ai.tahadeab.aravision.feature.scanner.decode
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.File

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
    var savedDocs by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }

    LaunchedEffect(dao) {
        if (dao != null) {
            runCatching {
                val docs = dao.recent().first()
                savedDocs = docs.map { it.id to it.title }
            }
        }
    }

    suspend fun extractFromUri(uri: android.net.Uri): String = withContext(Dispatchers.IO) {
        val mime = ctx.contentResolver.getType(uri).orEmpty()
        val tmp = File.createTempFile("diff-", if (mime.contains("pdf")) ".pdf" else ".img", ctx.cacheDir)
        try {
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { input.copyTo(it) }
            }
            if (mime.contains("pdf")) {
                PDDocument.load(tmp).use { doc -> PDFTextStripper().getText(doc).orEmpty() }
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
                if (pickSide == 0) { leftText = text; leftLabel = name }
                else { rightText = text; rightLabel = name }
            } catch (_: Exception) {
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
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        savedDocs.take(8).forEach { (id, title) ->
                            FilterChip(false, {
                                scope.launch {
                                    val text = withContext(Dispatchers.IO) {
                                        dao.pages(id).mapNotNull { it.ocrText }.joinToString("\n")
                                    }
                                    if (leftLabel.isBlank()) { leftText = text; leftLabel = title }
                                    else { rightText = text; rightLabel = title }
                                }
                            }, { Text(title, maxLines = 1) })
                        }
                    }
                }
                Button(
                    enabled = !busy && (leftText.isNotBlank() || rightText.isNotBlank()),
                    onClick = { diff = DocumentDiff.compare(leftText, rightText) },
                ) { Text(stringResource(R.string.diff_compare)) }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (status != 0) Text(stringResource(status))
                diff?.let { result ->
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
