package ai.tahadeab.aravision

import ai.tahadeab.aravision.workspaceString as stringResource
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import ai.tahadeab.aravision.core.common.ReceiptLedger
import ai.tahadeab.aravision.core.database.DocumentEntity
import ai.tahadeab.aravision.core.database.LibraryDao
import kotlinx.coroutines.*
import java.io.File

@Composable
internal fun ReceiptLedgerDialog(
    dao: LibraryDao,
    selectedIds: Set<String> = emptySet(),
    reviewedInput: WorkflowInput? = null,
    onReady: () -> Unit = {},
    close: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var entries by remember { mutableStateOf<List<ReceiptLedger.Entry>>(emptyList()) }
    var status by remember { mutableIntStateOf(0) }

    suspend fun reviewedRows(): List<ReceiptLedger.Entry> {
        val allDocs: List<DocumentEntity> = dao.toolDocuments(ctx)
        val targets = if (selectedIds.isNotEmpty()) allDocs.filter { it.id in selectedIds } else allDocs
        return targets.mapNotNull { doc ->
            currentCoroutineContext().ensureActive()
            val pages = dao.toolPages(ctx, doc.id)
            if (pages.any { it.ocrText.isNullOrBlank() }) return@mapNotNull null
            val text = pages.mapNotNull { it.ocrText }.joinToString("\n")
            if (text.isBlank()) return@mapNotNull null
            ReceiptLedger.parse(text, doc.title)
        }
    }

    LaunchedEffect(dao, selectedIds) {
        busy = true
        entries = emptyList()
        status = 0
        try {
            entries = withContext(Dispatchers.IO) { reviewedRows() }
            if (entries.isEmpty()) status = R.string.ledger_empty else onReady()
        } catch (cancel: CancellationException) {
            throw cancel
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
                    // The document picker can outlive a move to the vault or an OCR edit.
                    reviewedInput?.verify(dao.workflowInput(ctx, selectedIds.single()))
                    check(reviewedRows() == entries)
                    currentCoroutineContext().ensureActive()
                    val tmp = File.createTempFile("ledger-", ".csv", ctx.cacheDir)
                    try {
                        ReceiptLedger.writeCsv(tmp, entries)
                        saveDocument(ctx, uri, tmp)
                    } finally { tmp.delete() }
                }
                status = R.string.cv_done
            } catch (cancel: CancellationException) {
                throw cancel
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
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                    items(entries.size) { index ->
                        val entry = entries[index]
                        Text(
                            "${entry.merchant} · ${entry.date.orEmpty()} · ${entry.currency.orEmpty()} ${entry.total ?: stringResource(R.string.total_review)}".trim(),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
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
