package ai.tahadeab.aravision

import ai.tahadeab.aravision.workspaceString as stringResource
import ai.tahadeab.aravision.core.common.StructuredExtractor
import ai.tahadeab.aravision.core.database.DocumentEntity
import ai.tahadeab.aravision.core.database.LibraryDao
import ai.tahadeab.aravision.core.inference.AraDegDocRuntime
import ai.tahadeab.aravision.core.inference.OfflineText
import ai.tahadeab.aravision.core.inference.translateLocal
import ai.tahadeab.aravision.core.opencv.NcnnYoloSegDetector
import ai.tahadeab.aravision.core.opencv.Preset
import ai.tahadeab.aravision.core.opencv.TextModels
import ai.tahadeab.aravision.core.opencv.VlmFiles
import ai.tahadeab.aravision.core.opencv.enhance
import ai.tahadeab.aravision.core.pdf.DocxWriter
import ai.tahadeab.aravision.core.pdf.SearchablePdfExporter
import ai.tahadeab.aravision.feature.scanner.decode
import android.content.Context
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

internal enum class WorkflowKind(val titleRes: Int) {
    INVOICE_TO_CSV(R.string.wf_invoice_csv),
    EXAM_TO_SEARCHABLE_PDF(R.string.wf_exam_pdf),
    CONTRACT_TO_DOCX(R.string.wf_contract_docx),
    ID_TO_VAULT(R.string.wf_id_vault),
}

internal enum class StepStatus { PENDING, RUNNING, DONE, FAILED }

internal data class WorkflowStep(val labelRes: Int, val status: StepStatus = StepStatus.PENDING)

@Composable
internal fun SmartWorkflowsDialog(
    dao: LibraryDao,
    initialWorkflow: WorkflowKind,
    close: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var workflow by remember(initialWorkflow) { mutableStateOf(initialWorkflow) }
    var docs by remember { mutableStateOf<List<DocumentEntity>>(emptyList()) }
    var selectedDocId by remember { mutableStateOf<String?>(null) }
    var running by remember { mutableStateOf(false) }
    var statusRes by remember { mutableIntStateOf(0) }

    var pendingFile by remember { mutableStateOf<File?>(null) }
    var pendingMime by remember { mutableStateOf("application/octet-stream") }
    var pendingName by remember { mutableStateOf("output") }

    var openExtractDocId by remember { mutableStateOf<String?>(null) }
    var openExtractText by remember { mutableStateOf("") }
    var openExtractTitle by remember { mutableStateOf("") }

    fun initialSteps(kind: WorkflowKind): List<WorkflowStep> = when (kind) {
        WorkflowKind.INVOICE_TO_CSV -> listOf(
            WorkflowStep(R.string.wf_step_ocr),
            WorkflowStep(R.string.wf_step_extract),
            WorkflowStep(R.string.wf_step_export),
        )
        WorkflowKind.EXAM_TO_SEARCHABLE_PDF -> listOf(
            WorkflowStep(R.string.wf_step_erase_ink),
            WorkflowStep(R.string.wf_step_ocr),
            WorkflowStep(R.string.wf_step_export),
        )
        WorkflowKind.CONTRACT_TO_DOCX -> listOf(
            WorkflowStep(R.string.wf_step_ocr),
            WorkflowStep(R.string.wf_step_translate),
            WorkflowStep(R.string.wf_step_export),
        )
        WorkflowKind.ID_TO_VAULT -> listOf(
            WorkflowStep(R.string.wf_step_vault_move),
            WorkflowStep(R.string.wf_step_encrypt),
        )
    }

    var steps by remember(workflow) { mutableStateOf(initialSteps(workflow)) }

    fun updateStep(index: Int, status: StepStatus) {
        steps = steps.mapIndexed { i, step -> if (i == index) step.copy(status = status) else step }
    }

    LaunchedEffect(dao) {
        docs = runCatching { dao.recent().first() }.getOrDefault(emptyList())
        if (selectedDocId == null) selectedDocId = docs.firstOrNull()?.id
    }

    val saveLauncher = rememberLauncherForActivityResult(CreateDocument("*/*")) { uri ->
        val file = pendingFile
        if (uri == null || file == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    saveDocument(ctx, uri, file)
                    file.delete()
                }
                pendingFile = null
                statusRes = R.string.cv_done
            } catch (_: Exception) {
                statusRes = R.string.cv_fail
            }
        }
    }

    val vlmRuntime = remember(ctx) {
        AraDegDocRuntime(
            nativeLibDir = File(ctx.applicationInfo.nativeLibraryDir),
            modelsDir = VlmFiles.modelsDir(ctx.filesDir),
            cacheDir = ctx.cacheDir,
            releaseDetector = { NcnnYoloSegDetector.releaseActive() },
        )
    }

    suspend fun ensureOcrText(docId: String): Pair<List<ai.tahadeab.aravision.core.database.PageEntity>, String> {
        val pages = dao.pages(docId)
        val combined = StringBuilder()
        val job = currentCoroutineContext()[Job]!!
        for (page in pages) {
            var txt = page.ocrText.orEmpty()
            if (txt.isBlank()) {
                val src = checkedSource(File(ctx.filesDir, "scans"), page.processedPath ?: page.originalPath)
                txt = if (vlmRuntime.canRunVlm()) {
                    vlmRuntime.ocr(src.readBytes())
                } else {
                    val root = File(ctx.noBackupFilesDir, "ocr")
                    TextModels.prepare(root, job)
                    val bmp = decode(src, 2000)
                    try { OfflineText.read(root, bmp) } finally { bmp.recycle() }
                }
                if (txt.isNotBlank()) dao.storeText(page.id, txt)
            }
            if (txt.isNotBlank()) {
                if (combined.isNotEmpty()) combined.append("\n\n")
                combined.append(txt)
            }
        }
        return pages to combined.toString()
    }

    fun runWorkflow() {
        val doc = docs.firstOrNull { it.id == selectedDocId } ?: return
        if (running) return
        running = true
        statusRes = 0
        steps = initialSteps(workflow)
        scope.launch {
            var currentStep = 0
            try {
                when (workflow) {
                    WorkflowKind.INVOICE_TO_CSV -> {
                        updateStep(0, StepStatus.RUNNING)
                        val text = withContext(Dispatchers.IO) { ensureOcrText(doc.id).second }
                        updateStep(0, StepStatus.DONE)

                        currentStep = 1
                        updateStep(1, StepStatus.RUNNING)
                        val extracted = withContext(Dispatchers.Default) {
                            StructuredExtractor.extract(text, doc.title)
                        }
                        updateStep(1, StepStatus.DONE)

                        currentStep = 2
                        updateStep(2, StepStatus.RUNNING)
                        val csvFile = withContext(Dispatchers.IO) {
                            File.createTempFile("wf-invoice-", ".csv", ctx.cacheDir).also {
                                it.writeText(StructuredExtractor.toCsv(listOf(extracted)), Charsets.UTF_8)
                            }
                        }
                        pendingFile = csvFile
                        pendingMime = "text/csv"
                        pendingName = "${doc.title}.csv"
                        updateStep(2, StepStatus.DONE)
                        openExtractDocId = doc.id
                        openExtractTitle = doc.title
                        openExtractText = text
                    }
                    WorkflowKind.EXAM_TO_SEARCHABLE_PDF -> {
                        val pages = withContext(Dispatchers.IO) { dao.pages(doc.id) }
                        updateStep(0, StepStatus.RUNNING)
                        val temporary = mutableListOf<File>()
                        var output: File? = null
                        try {
                            check(pages.isNotEmpty())
                            val cleaned = withContext(Dispatchers.IO) {
                                pages.map { page ->
                                    currentCoroutineContext().ensureActive()
                                    val src = checkedSource(File(ctx.filesDir, "scans"), page.processedPath ?: page.originalPath)
                                    val bmp = decode(src, 1600)
                                    val erased = try { enhance(bmp, Preset.ERASE_HANDWRITING) }
                                        finally { bmp.recycle() }
                                    try {
                                        val out = File.createTempFile("wf-clean-", ".jpg", ctx.cacheDir)
                                        temporary.add(out)
                                        out.outputStream().use { check(erased.compress(Bitmap.CompressFormat.JPEG, 92, it)) }
                                        SearchablePdfExporter.PageInput(out, null, erased.width, erased.height)
                                    } finally { erased.recycle() }
                                }
                            }
                            updateStep(0, StepStatus.DONE)
                            currentStep = 1
                            updateStep(1, StepStatus.RUNNING)
                            // Derived text belongs only to the cleaned export. Never write it to the source page.
                            val revisions = withContext(Dispatchers.IO) {
                                val root = File(ctx.noBackupFilesDir, "ocr")
                                TextModels.prepare(root, currentCoroutineContext()[Job]!!)
                                cleaned.map { input ->
                                    currentCoroutineContext().ensureActive()
                                    ImageRevision.recognize(input.imageFile) { file ->
                                        val bmp = decode(file, 1600)
                                        try { OfflineText.read(root, bmp) } finally { bmp.recycle() }
                                    }
                                }
                            }
                            check(revisions.any { it.text.isNotBlank() })
                            updateStep(1, StepStatus.DONE)
                            currentStep = 2
                            updateStep(2, StepStatus.RUNNING)
                            val pdfFile = withContext(Dispatchers.IO) {
                                val out = File.createTempFile("wf-exam-", ".pdf", ctx.cacheDir)
                                output = out
                                val inputs = cleaned.zip(revisions) { input, revision ->
                                    currentCoroutineContext().ensureActive()
                                    input.copy(ocrText = checkNotNull(revision.textFor(input.imageFile)))
                                }
                                SearchablePdfExporter.export(inputs, out)
                                out
                            }
                            pendingFile = pdfFile
                            output = null
                        } finally {
                            temporary.forEach { it.delete() }
                            output?.delete()
                        }
                        pendingMime = "application/pdf"
                        pendingName = "${doc.title}_searchable.pdf"
                        updateStep(2, StepStatus.DONE)
                    }
                    WorkflowKind.CONTRACT_TO_DOCX -> {
                        updateStep(0, StepStatus.RUNNING)
                        val text = withContext(Dispatchers.IO) { ensureOcrText(doc.id).second }
                        updateStep(0, StepStatus.DONE)

                        currentStep = 1
                        updateStep(1, StepStatus.RUNNING)
                        val fromArabic = text.any { it.code in 0x600..0x6FF }
                        val translated = withContext(Dispatchers.IO) {
                            translateLocal(text, fromArabic)
                        }
                        updateStep(1, StepStatus.DONE)

                        currentStep = 2
                        updateStep(2, StepStatus.RUNNING)
                        val bilingualBody = buildString {
                            appendLine(text)
                            appendLine()
                            appendLine("—")
                            appendLine()
                            appendLine(translated)
                        }
                        val docxFile = withContext(Dispatchers.IO) {
                            File.createTempFile("wf-contract-", ".docx", ctx.cacheDir).also {
                                DocxWriter.write(it, doc.title, bilingualBody)
                            }
                        }
                        pendingFile = docxFile
                        pendingMime = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                        pendingName = "${doc.title}_bilingual.docx"
                        updateStep(2, StepStatus.DONE)
                    }
                    WorkflowKind.ID_TO_VAULT -> {
                        updateStep(0, StepStatus.RUNNING)
                        val prefs = ctx.getSharedPreferences("workspace", Context.MODE_PRIVATE)
                        val nextPrivate = prefs.getStringSet("private_ids", emptySet()).orEmpty().toSet() + doc.id
                        check(prefs.edit().putStringSet("private_ids", nextPrivate).commit())
                        updateStep(0, StepStatus.DONE)

                        currentStep = 1
                        updateStep(1, StepStatus.RUNNING)
                        withContext(Dispatchers.IO) {
                            dao.pages(doc.id).forEach { page ->
                                VaultCrypto.encryptInPlace(File(page.originalPath))
                                page.processedPath?.let { VaultCrypto.encryptInPlace(File(it)) }
                            }
                        }
                        updateStep(1, StepStatus.DONE)
                        statusRes = R.string.wf_done
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                updateStep(currentStep, StepStatus.FAILED)
                statusRes = R.string.cv_fail
            } finally {
                running = false
            }
        }
    }

    if (openExtractDocId != null) {
        StructuredExtractDialog(
            dao = dao,
            initialDocId = openExtractDocId,
            initialTitle = openExtractTitle,
            initialText = openExtractText,
            close = { openExtractDocId = null },
        )
    }

    Dialog(
        onDismissRequest = { if (!running) close() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        GlassWorkspace {
            Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
                AraGlassSurface(
                    Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(16.dp),
                    raised = true,
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(stringResource(workflow.titleRes), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                            TextButton(enabled = !running, onClick = close) { Text(stringResource(R.string.close)) }
                        }

                        if (docs.isEmpty()) {
                            Text(stringResource(R.string.empty), style = MaterialTheme.typography.bodyMedium)
                        } else {
                            Text(stringResource(R.string.wf_select_doc), style = MaterialTheme.typography.labelLarge)
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                docs.take(20).forEach { d ->
                                    FilterChip(
                                        selected = selectedDocId == d.id,
                                        enabled = !running,
                                        onClick = { selectedDocId = d.id },
                                        label = { Text(d.title, maxLines = 1) },
                                    )
                                }
                            }
                        }

                        HorizontalDivider()

                        steps.forEach { step ->
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                when (step.status) {
                                    StepStatus.PENDING -> Icon(Icons.Default.PlayArrow, null, tint = MaterialTheme.colorScheme.outline)
                                    StepStatus.RUNNING -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                    StepStatus.DONE -> Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                                    StepStatus.FAILED -> Icon(Icons.Default.Close, null, tint = MaterialTheme.colorScheme.error)
                                }
                                Text(stringResource(step.labelRes), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                val badgeRes = when (step.status) {
                                    StepStatus.PENDING -> R.string.wf_status_pending
                                    StepStatus.RUNNING -> R.string.wf_status_running
                                    StepStatus.DONE -> R.string.wf_status_done
                                    StepStatus.FAILED -> R.string.wf_status_failed
                                }
                                Text(stringResource(badgeRes), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }

                        if (statusRes != 0) Text(stringResource(statusRes), style = MaterialTheme.typography.bodySmall)

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = !running && selectedDocId != null,
                                onClick = ::runWorkflow,
                            ) { Text(stringResource(R.string.wf_run)) }
                            pendingFile?.let {
                                OutlinedButton(onClick = { runCatching { saveLauncher.launch(pendingName) } }) {
                                    Text(stringResource(R.string.cv_save))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SmartWorkflowsSection(dao: LibraryDao?) {
    var activeWorkflow by remember { mutableStateOf<WorkflowKind?>(null) }
    activeWorkflow?.let { kind ->
        if (dao != null) {
            SmartWorkflowsDialog(dao = dao, initialWorkflow = kind) { activeWorkflow = null }
        }
    }
    ToolGroup(
        R.string.wf_section_title,
        Tool(R.string.wf_invoice_csv, receiptIcon) { if (dao != null) activeWorkflow = WorkflowKind.INVOICE_TO_CSV },
        Tool(R.string.wf_exam_pdf, bookIcon) { if (dao != null) activeWorkflow = WorkflowKind.EXAM_TO_SEARCHABLE_PDF },
        Tool(R.string.wf_contract_docx, mergeIcon) { if (dao != null) activeWorkflow = WorkflowKind.CONTRACT_TO_DOCX },
        Tool(R.string.wf_id_vault, Icons.Default.Lock) { if (dao != null) activeWorkflow = WorkflowKind.ID_TO_VAULT },
    )
}
