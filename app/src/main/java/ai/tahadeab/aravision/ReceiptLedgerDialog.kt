package ai.tahadeab.aravision

import ai.tahadeab.aravision.workspaceString as stringResource
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import ai.tahadeab.aravision.core.common.ReceiptLedger
import ai.tahadeab.aravision.core.database.DocumentEntity
import ai.tahadeab.aravision.core.database.LibraryDao
import ai.tahadeab.aravision.core.inference.AraDegDocRuntime
import ai.tahadeab.aravision.core.opencv.DetectorModels
import ai.tahadeab.aravision.core.opencv.NcnnYoloSegDetector
import ai.tahadeab.aravision.core.opencv.VlmFiles
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.File

@Composable
internal fun ReceiptLedgerDialog(
    dao: LibraryDao,
    selectedIds: Set<String> = emptySet(),
    onReady: () -> Unit = {},
    close: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var entries by remember { mutableStateOf<List<ReceiptLedger.Entry>>(emptyList()) }
    var status by remember { mutableIntStateOf(0) }

    val vlmRuntime = remember(ctx) {
        AraDegDocRuntime(
            nativeLibDir = File(ctx.applicationInfo.nativeLibraryDir),
            modelsDir = VlmFiles.modelsDir(ctx.filesDir),
            cacheDir = ctx.cacheDir,
            releaseDetector = { NcnnYoloSegDetector.releaseActive() },
        )
    }

    LaunchedEffect(dao, selectedIds) {
        busy = true
        try {
            entries = withContext(Dispatchers.IO) {
                val allDocs: List<DocumentEntity> = dao.toolDocuments(ctx)
                val targets = if (selectedIds.isNotEmpty()) allDocs.filter { it.id in selectedIds } else allDocs
                val useVlm = vlmRuntime.canRunVlm()
                targets.mapNotNull { doc ->
                    val pages = dao.toolPages(ctx, doc.id)
                    val text = pages.mapNotNull { it.ocrText }.joinToString("\n")
                    if (text.isBlank()) return@mapNotNull null
                    val base = ReceiptLedger.parse(text, doc.title)
                    if (useVlm) {
                        val imgPath = pages.firstOrNull()?.let { it.processedPath ?: it.originalPath }
                        val json = imgPath?.let { File(it) }?.takeIf { it.isFile }?.let { f ->
                            runCatching { vlmRuntime.extractTableJson(f.readBytes()) }.getOrNull()
                        }
                        ReceiptLedger.refineWithJson(base, json)
                    } else base
                }
            }
            if (entries.isEmpty()) status = R.string.ledger_empty else onReady()
        } catch (_: Exception) {
            status = R.string.cv_fail
        } finally { busy = false }
    }

    val saveCsv = rememberLauncherForActivityResult(CreateDocument("text/csv")) { uri ->
        if (uri == null || entries.isEmpty()) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val tmp = File.createTempFile("ledger-", ".csv", ctx.cacheDir)
                    try {
                        ReceiptLedger.writeCsv(tmp, entries)
                        saveDocument(ctx, uri, tmp)
                    } finally { tmp.delete() }
                }
                status = R.string.cv_done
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
                Text(stringResource(R.string.ledger_title), style = MaterialTheme.typography.titleLarge)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (status != 0) Text(stringResource(status))
                entries.take(10).forEach { entry ->
                    Text(
                        "${entry.merchant} · ${entry.date.orEmpty()} · ${entry.currency.orEmpty()} ${entry.total ?: ""}".trim(),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Button(
                    enabled = !busy && entries.isNotEmpty(),
                    onClick = { runCatching { saveCsv.launch("AraVision-Ledger.csv") }.onFailure { status = R.string.cv_fail } },
                ) { Text(stringResource(R.string.ledger_export_csv)) }
                TextButton(close) { Text(stringResource(R.string.close)) }
            }
        }
    }
}
