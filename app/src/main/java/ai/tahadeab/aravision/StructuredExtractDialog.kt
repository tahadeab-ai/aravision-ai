package ai.tahadeab.aravision

import ai.tahadeab.aravision.workspaceString as stringResource
import ai.tahadeab.aravision.core.common.StructuredExtractor
import ai.tahadeab.aravision.core.database.DocumentEntity
import ai.tahadeab.aravision.core.database.LibraryDao
import ai.tahadeab.aravision.core.inference.AraDegDocRuntime
import ai.tahadeab.aravision.core.inference.OfflineText
import ai.tahadeab.aravision.core.opencv.NcnnYoloSegDetector
import ai.tahadeab.aravision.core.opencv.TextModels
import ai.tahadeab.aravision.core.opencv.VlmFiles
import ai.tahadeab.aravision.feature.scanner.decode
import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@Composable
internal fun StructuredExtractDialog(
    dao: LibraryDao? = null,
    initialDocId: String? = null,
    initialTitle: String = "",
    initialText: String = "",
    reviewedInput: WorkflowInput? = null,
    onCsvSaved: (() -> Unit)? = null,
    close: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var docs by remember { mutableStateOf<List<DocumentEntity>>(emptyList()) }
    var selectedDocId by remember(initialDocId) { mutableStateOf(initialDocId) }
    var sourceTitle by remember(initialTitle) { mutableStateOf(initialTitle) }
    var busy by remember { mutableStateOf(false) }
    var statusRes by remember { mutableIntStateOf(0) }

    var docType by remember { mutableStateOf(StructuredExtractor.DocType.GENERAL) }
    var baseline by remember { mutableStateOf<StructuredExtractor.StructuredDoc?>(null) }
    var confidence by remember { mutableFloatStateOf(0f) }
    var docNumber by remember { mutableStateOf("") }
    var issuer by remember { mutableStateOf("") }
    var issueDate by remember { mutableStateOf("") }
    var expiryDate by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf("") }
    var subtotal by remember { mutableStateOf("") }
    var tax by remember { mutableStateOf("") }
    var discount by remember { mutableStateOf("") }
    var paid by remember { mutableStateOf("") }
    var balance by remember { mutableStateOf("") }
    var total by remember { mutableStateOf("") }

    fun applyExtracted(doc: StructuredExtractor.StructuredDoc) {
        baseline = doc
        sourceTitle = doc.title
        docType = doc.documentType
        confidence = doc.confidence
        docNumber = doc.documentNumber.orEmpty()
        issuer = doc.issuerOrParties.orEmpty()
        issueDate = doc.issueDate.orEmpty()
        expiryDate = doc.expiryDate.orEmpty()
        currency = doc.currency.orEmpty()
        subtotal = doc.subtotal?.let { String.format(Locale.US, "%.2f", it) }.orEmpty()
        tax = doc.tax?.let { String.format(Locale.US, "%.2f", it) }.orEmpty()
        discount = doc.discount?.let { String.format(Locale.US, "%.2f", it) }.orEmpty()
        paid = doc.paid?.let { String.format(Locale.US, "%.2f", it) }.orEmpty()
        balance = doc.balance?.let { String.format(Locale.US, "%.2f", it) }.orEmpty()
        total = doc.total?.let { String.format(Locale.US, "%.2f", it) }.orEmpty()
    }

    fun invalidAmount(value: String) = value.isNotBlank() && StructuredExtractor.normalizeAmount(value) == null
    val invalidAmounts = listOf(subtotal, tax, discount, paid, balance, total).any(::invalidAmount)
    var exportInput by remember(reviewedInput) { mutableStateOf(reviewedInput) }
    val canExport = !busy && !invalidAmounts && (selectedDocId == null || baseline != null)

    fun currentDoc(): StructuredExtractor.StructuredDoc = StructuredExtractor.edited(baseline, StructuredExtractor.StructuredDoc(
        title = sourceTitle.ifBlank { ctx.getString(R.string.extract_fields_title) },
        documentType = docType,
        confidence = confidence,
        documentNumber = docNumber.trim().takeIf { it.isNotEmpty() },
        issuerOrParties = issuer.trim().takeIf { it.isNotEmpty() },
        issueDate = issueDate.trim().takeIf { it.isNotEmpty() },
        expiryDate = expiryDate.trim().takeIf { it.isNotEmpty() },
        currency = currency.trim().takeIf { it.isNotEmpty() },
        subtotal = StructuredExtractor.normalizeAmount(subtotal)?.toDoubleOrNull(),
        tax = StructuredExtractor.normalizeAmount(tax)?.toDoubleOrNull(),
        discount = StructuredExtractor.normalizeAmount(discount)?.toDoubleOrNull(),
        paid = StructuredExtractor.normalizeAmount(paid)?.toDoubleOrNull(),
        balance = StructuredExtractor.normalizeAmount(balance)?.toDoubleOrNull(),
        total = StructuredExtractor.normalizeAmount(total)?.toDoubleOrNull(),
    ))

    val vlmRuntime = remember(ctx) {
        AraDegDocRuntime(
            nativeLibDir = File(ctx.applicationInfo.nativeLibraryDir),
            modelsDir = VlmFiles.modelsDir(ctx.filesDir),
            cacheDir = ctx.cacheDir,
            releaseDetector = { NcnnYoloSegDetector.releaseActive() },
        )
    }

    suspend fun extractForDoc(docId: String, title: String) {
        val db = dao ?: return
        applyExtracted(StructuredExtractor.extract("", title))
        baseline = null
        exportInput = null
        busy = true
        statusRes = 0
        try {
            val extracted = withContext(Dispatchers.IO) {
                val before = db.workflowInput(ctx, docId)
                val pages = before.pages
                val sources = pages.map { page ->
                    val text = db.toolText(ctx, page, vlmRuntime)
                    page.position + 1 to text
                }
                val text = sources.joinToString("\n") { it.second }
                check(text.isNotBlank())
                var parsed = StructuredExtractor.locate(StructuredExtractor.extract(text, title), sources)
                if (vlmRuntime.canRunVlm() && pages.isNotEmpty()) {
                    val firstPage = pages.first()
                    val src = checkedSource(File(ctx.filesDir, "scans"), firstPage.processedPath ?: firstPage.originalPath)
                    val vlmJson = try {
                        kotlinx.coroutines.runInterruptible { vlmRuntime.extractTableJson(src.modelBytes()) }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) { null }
                    parsed = StructuredExtractor.refineWithJson(parsed, vlmJson)
                }
                val after = db.workflowInput(ctx, docId)
                before.verify(after, pages.mapIndexed { i, page ->
                    page.ocrText?.takeIf { it.isNotBlank() } ?: sources[i].second.ifBlank { page.ocrText }
                })
                parsed to after
            }
            exportInput = extracted.second
            applyExtracted(extracted.first)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            statusRes = R.string.cv_fail
        } finally {
            busy = false
        }
    }

    LaunchedEffect(initialText, initialTitle) {
        if (initialText.isNotBlank()) {
            applyExtracted(StructuredExtractor.extract(initialText, initialTitle.ifBlank { "Document" }))
        }
    }

    LaunchedEffect(dao, initialDocId) {
        if (dao != null && onCsvSaved == null) {
            docs = runCatching { dao.toolDocuments(ctx) }.getOrDefault(emptyList())
            val pickId = initialDocId ?: docs.firstOrNull()?.id
            if (initialText.isBlank() && pickId != null) {
                selectedDocId = pickId
                val pickTitle = docs.firstOrNull { it.id == pickId }?.title ?: initialTitle
                extractForDoc(pickId, pickTitle)
            }
        }
    }

    val saveJson = rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        if (uri == null || !canExport) return@rememberLauncherForActivityResult
        val snapshot = currentDoc()
        val input = exportInput
        val id = selectedDocId
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val tmp = File.createTempFile("struct-", ".json", ctx.cacheDir)
                    try {
                        tmp.writeText(StructuredExtractor.toJson(snapshot), Charsets.UTF_8)
                        if (id != null) checkNotNull(input).verify(checkNotNull(dao).workflowInput(ctx, id))
                        saveDocument(ctx, uri, tmp)
                    } finally {
                        tmp.delete()
                    }
                }
                statusRes = R.string.cv_done
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                statusRes = R.string.cv_fail
            } finally { busy = false }
        }
    }

    val saveCsv = rememberLauncherForActivityResult(CreateDocument("text/csv")) { uri ->
        if (uri == null || !canExport) return@rememberLauncherForActivityResult
        val snapshot = currentDoc()
        val input = exportInput
        val id = selectedDocId
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val tmp = File.createTempFile("struct-", ".csv", ctx.cacheDir)
                    try {
                        tmp.writeText(StructuredExtractor.toCsv(listOf(snapshot)), Charsets.UTF_8)
                        if (id != null) checkNotNull(input).verify(checkNotNull(dao).workflowInput(ctx, id))
                        saveDocument(ctx, uri, tmp)
                    } finally {
                        tmp.delete()
                    }
                }
                onCsvSaved?.invoke()
                statusRes = R.string.cv_done
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                statusRes = R.string.cv_fail
            } finally { busy = false }
        }
    }

    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        GlassWorkspace {
            Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.Center) {
                AraGlassSurface(
                    Modifier.widthIn(max = 720.dp).fillMaxWidth().fillMaxHeight(0.92f).padding(12.dp),
                    raised = true,
                ) {
                    Column(
                        Modifier.fillMaxSize().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.extract_fields_title), style = MaterialTheme.typography.titleLarge)
                                Text(
                                    stringResource(if (baseline?.evidence?.values?.any { it.modelConfirmed } == true) R.string.extract_model_review else R.string.extract_confidence),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            TextButton(onClick = close) { Text(stringResource(R.string.close)) }
                        }

                        if (dao != null && docs.isNotEmpty() && initialText.isBlank()) {
                            DocumentChoice(docs,selectedDocId,!busy) { d ->
                                selectedDocId = d.id
                                scope.launch { extractForDoc(d.id, d.title) }
                            }
                        }

                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())

                        Column(
                            Modifier.weight(1f).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(stringResource(R.string.extract_doc_type), style = MaterialTheme.typography.labelLarge)
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                StructuredExtractor.DocType.entries.forEach { t ->
                                    FilterChip(
                                        selected = docType == t,
                                        onClick = { docType = t },
                                        label = { Text(t.name) },
                                    )
                                }
                            }
                            OutlinedTextField(docNumber, { docNumber = it }, label = { Text(stringResource(R.string.extract_field_number)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(issuer, { issuer = it }, label = { Text(stringResource(R.string.extract_field_issuer)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(issueDate, { issueDate = it }, label = { Text(stringResource(R.string.extract_field_issue_date)) }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(expiryDate, { expiryDate = it }, label = { Text(stringResource(R.string.extract_field_expiry_date)) }, singleLine = true, modifier = Modifier.weight(1f))
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(currency, { currency = it }, label = { Text(stringResource(R.string.extract_field_currency)) }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(subtotal, { subtotal = it }, isError = invalidAmount(subtotal), label = { Text(stringResource(R.string.extract_field_subtotal)) }, singleLine = true, modifier = Modifier.weight(1f))
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(tax, { tax = it }, isError = invalidAmount(tax), label = { Text(stringResource(R.string.extract_field_tax)) }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(discount, { discount = it }, isError = invalidAmount(discount), label = { Text(stringResource(R.string.extract_field_discount)) }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(paid, { paid = it }, isError = invalidAmount(paid), label = { Text(stringResource(R.string.extract_field_paid)) }, singleLine = true, modifier = Modifier.weight(1f))
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(balance, { balance = it }, isError = invalidAmount(balance), label = { Text(stringResource(R.string.extract_field_balance)) }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(total, { total = it }, isError = invalidAmount(total), label = { Text(stringResource(R.string.extract_field_total)) }, singleLine = true, modifier = Modifier.weight(1f))
                            }
                        }

                        if (invalidAmounts) Text(stringResource(R.string.amount_invalid), color = MaterialTheme.colorScheme.error)
                        val proof = baseline?.evidence?.get("total")
                        if (proof != null && proof.requiresReview && total.isBlank()) {
                            Text(stringResource(R.string.total_review), color = MaterialTheme.colorScheme.error)
                        }
                        proof?.support?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        if (statusRes != 0) Text(stringResource(statusRes), style = MaterialTheme.typography.bodySmall)

                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(enabled = canExport, onClick = {
                                val json = StructuredExtractor.toJson(currentDoc())
                                ContextCompat.getSystemService(ctx, ClipboardManager::class.java)
                                    ?.setPrimaryClip(ClipData.newPlainText("AraVision JSON", json))
                                statusRes = R.string.bench_copied
                            }) { Text(stringResource(R.string.extract_copy_json)) }
                            Button(enabled = canExport, onClick = { runCatching { saveJson.launch("structured.json") } }) {
                                Text(stringResource(R.string.extract_save_json))
                            }
                            Button(enabled = canExport, onClick = { runCatching { saveCsv.launch("structured.csv") } }) {
                                Text(stringResource(R.string.extract_save_csv))
                            }
                        }
                    }
                }
            }
        }
    }
}
