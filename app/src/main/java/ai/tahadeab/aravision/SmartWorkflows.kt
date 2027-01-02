package ai.tahadeab.aravision

import ai.tahadeab.aravision.workspaceString as stringResource
import ai.tahadeab.aravision.core.common.StructuredExtractor
import ai.tahadeab.aravision.core.database.DocumentEntity
import ai.tahadeab.aravision.core.database.LibraryDao
import ai.tahadeab.aravision.core.database.PageEntity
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
    BOOK_TO_PDF(R.string.wf_book_pdf),
    IMAGES_TO_PDF(R.string.wf_images_pdf),
    RECEIPT_TO_LEDGER(R.string.wf_receipt_ledger),
    NOTES_TO_SUMMARY(R.string.wf_notes_summary),
    OCR_TO_TEXT(R.string.wf_edit_text),
    INVOICE_TO_CSV(R.string.wf_invoice_csv),
    EXAM_TO_SEARCHABLE_PDF(R.string.wf_exam_pdf),
    CONTRACT_TO_DOCX(R.string.wf_contract_docx),
    ID_TO_VAULT(R.string.wf_id_vault),
}

// Match the ordered input and its reviewed text, including in-place image replacements.
internal class WorkflowInput(val pages: List<PageEntity>, private val hashes: List<ByteArray>) {
    init { require(pages.isNotEmpty() && pages.size == hashes.size) }

    fun verify(current: WorkflowInput, expectedText: List<String?> = pages.map { it.ocrText }) {
        check(pages.size == current.pages.size && expectedText.size == pages.size)
        pages.forEachIndexed { i, page ->
            val now = current.pages[i]
            check(page.id == now.id && page.documentId == now.documentId && page.position == now.position)
            check(page.originalPath == now.originalPath && page.processedPath == now.processedPath)
            check(hashes[i].contentEquals(current.hashes[i]) && expectedText[i] == now.ocrText)
        }
    }
}

internal suspend fun LibraryDao.workflowInput(ctx: Context, id: String): WorkflowInput {
    val pages = toolPages(ctx, id)
    val root = File(ctx.filesDir, "scans")
    return WorkflowInput(pages, pages.map { page ->
        currentCoroutineContext().ensureActive()
        ImageRevision.hash(checkedSource(root, page.processedPath ?: page.originalPath))
    })
}

internal fun writeReviewedText(target: File, kind: WorkflowKind, title: String, body: String) {
    require(body.isNotBlank())
    when (kind) {
        WorkflowKind.CONTRACT_TO_DOCX -> DocxWriter.write(target, title, body)
        WorkflowKind.NOTES_TO_SUMMARY, WorkflowKind.OCR_TO_TEXT -> target.writeText(body, Charsets.UTF_8)
        else -> error("Unexpected text workflow")
    }
}

internal fun workflowReviewText(kind: WorkflowKind, text: String): String {
    require(text.isNotBlank())
    return when (kind) {
        WorkflowKind.NOTES_TO_SUMMARY -> ai.tahadeab.aravision.core.inference.summarizeLocal(text)
        WorkflowKind.OCR_TO_TEXT -> text
        else -> error("Not a plain text workflow")
    }.also { check(it.isNotBlank()) }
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
    var workflowJob by remember { mutableStateOf<Job?>(null) }
    var reviewText by remember { mutableStateOf<String?>(null) }
    var ledgerId by remember { mutableStateOf<String?>(null) }
    var gutter by remember { mutableFloatStateOf(.5f) }
    var quality by remember { mutableFloatStateOf(82f) }
    val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
    var rightFirst by remember(direction) { mutableStateOf(direction == androidx.compose.ui.unit.LayoutDirection.Rtl) }
    var confirmVault by remember { mutableStateOf(false) }
    var reviewTitle by remember { mutableStateOf("") }
    var statusRes by remember { mutableIntStateOf(0) }

    var pendingFile by remember { mutableStateOf<File?>(null) }
    DisposableEffect(Unit) { onDispose { pendingFile?.delete() } }
    var pendingMime by remember { mutableStateOf("application/octet-stream") }
    var pendingName by remember { mutableStateOf("output") }

    var openExtractDocId by remember { mutableStateOf<String?>(null) }
    var openExtractText by remember { mutableStateOf("") }
    var openExtractTitle by remember { mutableStateOf("") }

    fun initialSteps(kind: WorkflowKind): List<WorkflowStep> = when (kind) {
        WorkflowKind.BOOK_TO_PDF, WorkflowKind.IMAGES_TO_PDF -> listOf(
            WorkflowStep(R.string.wf_render_pages), WorkflowStep(R.string.wf_step_export))
        WorkflowKind.RECEIPT_TO_LEDGER -> listOf(
            WorkflowStep(R.string.wf_step_ocr), WorkflowStep(R.string.wf_step_extract))
        WorkflowKind.NOTES_TO_SUMMARY, WorkflowKind.OCR_TO_TEXT -> listOf(
            WorkflowStep(R.string.wf_step_ocr),
            WorkflowStep(if (kind == WorkflowKind.NOTES_TO_SUMMARY) R.string.summarize else R.string.wf_step_review),
            WorkflowStep(R.string.wf_step_export),
        )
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
        docs = runCatching { dao.toolDocuments(ctx) }.getOrDefault(emptyList())
        if (selectedDocId == null) selectedDocId = docs.firstOrNull()?.id
    }

    var sourceInput by remember { mutableStateOf<WorkflowInput?>(null) }
    fun invalidateOutput() {
        pendingFile?.delete()
        pendingFile = null
        sourceInput = null
        steps = initialSteps(workflow)
        statusRes = 0
    }

    val saveLauncher = rememberLauncherForActivityResult(CreateDocument("*/*")) { uri ->
        val file = pendingFile
        if (uri == null || file == null || running) return@rememberLauncherForActivityResult
        running = true
        workflowJob = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val source = checkNotNull(sourceInput)
                    source.verify(dao.workflowInput(ctx, source.pages.first().documentId))
                    currentCoroutineContext().ensureActive()
                    saveDocument(ctx, uri, file)
                }
                file.delete()
                pendingFile = null
                statusRes = R.string.cv_done
            } catch (cancel: CancellationException) {
                statusRes = R.string.cv_cancelled
                throw cancel
            } catch (_: Exception) {
                statusRes = R.string.cv_fail
            } finally { running = false }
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
        val source = checkNotNull(sourceInput)
        val pages = source.pages
        val recognized = mutableListOf<String?>()
        val combined = StringBuilder()
        val job = currentCoroutineContext()[Job]!!
        for (page in pages) {
            job.ensureActive()
            val txt = dao.toolText(ctx, page, vlmRuntime)
            recognized.add(if (txt.isBlank()) page.ocrText else txt)
            if (txt.isNotBlank()) {
                if (combined.isNotEmpty()) combined.append("\n\n")
                combined.append(txt)
            }
        }
        check(combined.isNotBlank())
        val current = dao.workflowInput(ctx, docId)
        source.verify(current, recognized)
        sourceInput = current
        return pages to combined.toString()
    }

    fun runWorkflow() {
        val doc = docs.firstOrNull { it.id == selectedDocId } ?: return
        if (running) return
        pendingFile?.delete()
        pendingFile = null
        running = true
        statusRes = 0
        steps = initialSteps(workflow)
        workflowJob = scope.launch {
            var currentStep = 0
            try {
                sourceInput = if (workflow == WorkflowKind.ID_TO_VAULT) null
                    else withContext(Dispatchers.IO) { dao.workflowInput(ctx, doc.id) }
                when (workflow) {
                    WorkflowKind.BOOK_TO_PDF, WorkflowKind.IMAGES_TO_PDF -> {
                        updateStep(0, StepStatus.RUNNING)
                        val book = workflow == WorkflowKind.BOOK_TO_PDF
                        val output = File(ctx.cacheDir, "wf-" + java.util.UUID.randomUUID() + ".pdf")
                        try {
                            withContext(Dispatchers.IO) {
                                val pages = checkNotNull(sourceInput).pages
                                renderWorkflowPdf(ctx, pages, output, book, gutter, rightFirst, quality.toInt())
                                check(doc.id !in ctx.excludedFromChat())
                            }
                            updateStep(0, StepStatus.DONE)
                            currentStep = 1
                            pendingFile = output
                            pendingName = doc.title + if (book) "_book.pdf" else "_compact.pdf"
                            pendingMime = "application/pdf"
                            updateStep(1, StepStatus.DONE)
                        } finally { if (pendingFile != output) output.delete() }
                    }
                    WorkflowKind.RECEIPT_TO_LEDGER -> {
                        updateStep(0, StepStatus.RUNNING)
                        withContext(Dispatchers.IO) { ensureOcrText(doc.id) }
                        updateStep(0, StepStatus.DONE)
                        updateStep(1, StepStatus.RUNNING)
                        ledgerId = doc.id
                    }
                    WorkflowKind.NOTES_TO_SUMMARY, WorkflowKind.OCR_TO_TEXT -> {
                        updateStep(0, StepStatus.RUNNING)
                        val text = withContext(Dispatchers.IO) { ensureOcrText(doc.id).second }
                        updateStep(0, StepStatus.DONE)
                        currentStep = 1
                        updateStep(1, StepStatus.RUNNING)
                        reviewTitle = doc.title
                        reviewText = withContext(Dispatchers.Default) {
                            workflowReviewText(workflow, text)
                        }
                    }
                    WorkflowKind.INVOICE_TO_CSV -> {
                        updateStep(0, StepStatus.RUNNING)
                        val text = withContext(Dispatchers.IO) { ensureOcrText(doc.id).second }
                        updateStep(0, StepStatus.DONE)

                        currentStep = 1
                        updateStep(1, StepStatus.RUNNING)
                        check(text.isNotBlank())
                        // The review dialog owns CSV creation, using the final edited values.
                        openExtractDocId = doc.id
                        openExtractTitle = doc.title
                        openExtractText = text
                    }
                    WorkflowKind.EXAM_TO_SEARCHABLE_PDF -> {
                        val pages = checkNotNull(sourceInput).pages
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
                                        out
                                    } finally { erased.recycle() }
                                }
                            }
                            updateStep(0, StepStatus.DONE)
                            currentStep = 1
                            updateStep(1, StepStatus.RUNNING)
                            // Derived text belongs only to the cleaned export. Never write it to the source page.
                            val revisions = withContext(Dispatchers.IO) {
                                val root = File(ctx.noBackupFilesDir, "ocr")
                                val active = currentCoroutineContext()[Job]!!
                                TextModels.prepare(root, active)
                                OfflineText.withSession(root) { session ->
                                    cleaned.map { file ->
                                        active.ensureActive()
                                        RecognizedPdfPage(file, session, 1600)
                                    }
                                }
                            }
                            updateStep(1, StepStatus.DONE)
                            currentStep = 2
                            updateStep(2, StepStatus.RUNNING)
                            val pdfFile = withContext(Dispatchers.IO) {
                                val out = File.createTempFile("wf-exam-", ".pdf", ctx.cacheDir)
                                output = out
                                val inputs = revisions.map { revision ->
                                    currentCoroutineContext().ensureActive()
                                    revision.verifiedInput()
                                }
                                check(inputs.any { !it.ocrText.isNullOrBlank() })
                                val exportJob = currentCoroutineContext()[Job]!!
                                SearchablePdfExporter.export(inputs, out) { exportJob.ensureActive() }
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
                        check(translated.isNotBlank())
                        reviewTitle = doc.title
                        reviewText = bilingualBody
                    }
                    WorkflowKind.ID_TO_VAULT -> {
                        updateStep(0, StepStatus.RUNNING)
                        updateStep(0, StepStatus.DONE)
                        currentStep = 1
                        updateStep(1, StepStatus.RUNNING)
                        moveVaultDocuments(ctx, dao, setOf(doc.id), true)
                        updateStep(1, StepStatus.DONE)
                        statusRes = R.string.wf_done
                    }
                }
            } catch (e: CancellationException) {
                statusRes = R.string.cv_cancelled
                steps = initialSteps(workflow)
                throw e
            } catch (_: Exception) {
                updateStep(currentStep, StepStatus.FAILED)
                statusRes = R.string.cv_fail
            } finally {
                running = false
            }
        }
    }

    ledgerId?.let { id ->
        ReceiptLedgerDialog(dao, selectedIds = setOf(id), reviewedInput = sourceInput, onReady = {
            updateStep(1, StepStatus.DONE)
        }) {
            ledgerId = null
            if (steps[1].status == StepStatus.RUNNING) updateStep(1, StepStatus.PENDING)
        }
        return
    }

    if (confirmVault) {
        val target = docs.firstOrNull { it.id == selectedDocId }
        AlertDialog(onDismissRequest = { confirmVault = false },
            title = { Text(stringResource(R.string.vault_title)) },
            text = {
                Column {
                    Text(target?.title.orEmpty())
                    Text(stringResource(R.string.vault_note))
                }
            },
            confirmButton = {
                TextButton(enabled = target != null, onClick = {
                    confirmVault = false
                    val host = generateSequence<Context>(ctx) { (it as? android.content.ContextWrapper)?.baseContext }
                        .filterIsInstance<androidx.fragment.app.FragmentActivity>().firstOrNull()
                    if (host == null) statusRes = R.string.cv_fail
                    else authenticateVault(host, ctx) { runWorkflow() }
                }) { Text(stringResource(R.string.wf_step_encrypt)) }
            },
            dismissButton = { TextButton({ confirmVault = false }) { Text(stringResource(R.string.pdf_cancel)) } })
        return
    }
    if (reviewText != null) {
        val docx = workflow == WorkflowKind.CONTRACT_TO_DOCX
        fun dismissReview() {
            reviewText = null
            if (!docx) updateStep(1, StepStatus.PENDING)
            updateStep(2, StepStatus.PENDING)
        }
        AlertDialog(onDismissRequest = { if (!running) dismissReview() },
            title = { Text(stringResource(R.string.wf_step_review)) },
            text = { Column { OutlinedTextField(reviewText.orEmpty(), { reviewText = it },
                enabled = !running, minLines = 5, maxLines = 14)
                if (statusRes == R.string.cv_fail) Text(stringResource(R.string.cv_fail)) } },
            confirmButton = {
                TextButton(enabled = !running && !reviewText.isNullOrBlank(), onClick = {
                    val body = reviewText.orEmpty()
                    updateStep(1, StepStatus.DONE)
                    updateStep(2, StepStatus.RUNNING)
                    running = true
                    workflowJob = scope.launch {
                        var partial: File? = null
                        try {
                            pendingFile = withContext(Dispatchers.IO) {
                                File.createTempFile("wf-review-", if (docx) ".docx" else ".txt", ctx.cacheDir).also {
                                    partial = it
                                    writeReviewedText(it, workflow, reviewTitle, body)
                                }
                            }
                            partial = null
                            pendingName = reviewTitle + if (docx) "_bilingual.docx" else if (workflow == WorkflowKind.NOTES_TO_SUMMARY) "_summary.txt" else "_ocr.txt"
                            pendingMime = if (docx) "application/vnd.openxmlformats-officedocument.wordprocessingml.document" else "text/plain"
                            reviewText = null
                            updateStep(2, StepStatus.DONE)
                        } catch (cancel: CancellationException) { throw cancel }
                        catch (_: Exception) {
                            statusRes = R.string.cv_fail
                            updateStep(2, StepStatus.FAILED)
                        } finally {
                            partial?.delete()
                            running = false
                        }
                    }
                }) { Text(stringResource(R.string.wf_step_export)) }
            },
            dismissButton = { TextButton(enabled = !running, onClick = ::dismissReview) { Text(stringResource(R.string.pdf_cancel)) } })
        return
    }

    if (openExtractDocId != null) {
        StructuredExtractDialog(
            dao = dao,
            initialDocId = openExtractDocId,
            initialTitle = openExtractTitle,
            initialText = openExtractText,
            reviewedInput = sourceInput,
            onCsvSaved = {
                updateStep(1, StepStatus.DONE)
                updateStep(2, StepStatus.DONE)
                statusRes = R.string.cv_done
                openExtractDocId = null
            },
            close = {
                openExtractDocId = null
                updateStep(1, StepStatus.PENDING)
            },
        )
        return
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
                            TextButton(enabled = !running || workflow != WorkflowKind.ID_TO_VAULT,
                                onClick = { if (running) workflowJob?.cancel() else close() }) {
                                Text(stringResource(if (running) R.string.pdf_cancel else R.string.close))
                            }
                        }

                        if (docs.isEmpty()) {
                            Text(stringResource(R.string.empty), style = MaterialTheme.typography.bodyMedium)
                        } else {
                            Text(stringResource(R.string.wf_select_doc), style = MaterialTheme.typography.labelLarge)
                            DocumentChoice(docs,selectedDocId,!running) { d ->
                                if (selectedDocId != d.id) {
                                    pendingFile?.delete()
                                    pendingFile = null
                                    steps = initialSteps(workflow)
                                    statusRes = 0
                                }
                                selectedDocId = d.id
                            }
                        }

                        HorizontalDivider()

                        if (workflow == WorkflowKind.BOOK_TO_PDF) {
                            Text(stringResource(R.string.wf_gutter, (gutter * 100).toInt()))
                            Slider(gutter, { if (gutter != it) invalidateOutput(); gutter = it }, enabled = !running, valueRange = .25f.. .75f)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(rightFirst, { if (rightFirst != it) invalidateOutput(); rightFirst = it }, enabled = !running)
                                Text(stringResource(R.string.wf_right_first))
                            }
                        }
                        if (workflow == WorkflowKind.IMAGES_TO_PDF || workflow == WorkflowKind.BOOK_TO_PDF) {
                            Text(stringResource(R.string.wf_quality, quality.toInt()))
                            Slider(quality, { if (quality != it) invalidateOutput(); quality = it }, enabled = !running, valueRange = 45f..95f)
                        }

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
                                onClick = {
                                    if (workflow == WorkflowKind.ID_TO_VAULT) confirmVault = true else runWorkflow()
                                },
                            ) { Text(stringResource(R.string.wf_run)) }
                            pendingFile?.let {
                                OutlinedButton(enabled = !running, onClick = { runCatching { saveLauncher.launch(pendingName) }.onFailure { statusRes = R.string.cv_fail } }) {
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
    var comparing by remember { mutableStateOf(false) }
    if (comparing) DocumentDiffDialog(dao) { comparing = false }
    var activeWorkflow by remember { mutableStateOf<WorkflowKind?>(null) }
    activeWorkflow?.let { kind ->
        if (dao != null) {
            SmartWorkflowsDialog(dao = dao, initialWorkflow = kind) { activeWorkflow = null }
        }
    }
    ToolGroup(
        R.string.wf_section_title,
        Tool(R.string.wf_book_pdf, bookIcon) { if (dao != null) activeWorkflow = WorkflowKind.BOOK_TO_PDF },
        Tool(R.string.wf_images_pdf, mergeIcon) { if (dao != null) activeWorkflow = WorkflowKind.IMAGES_TO_PDF },
        Tool(R.string.wf_receipt_ledger, ledgerIcon) { if (dao != null) activeWorkflow = WorkflowKind.RECEIPT_TO_LEDGER },
        Tool(R.string.wf_compare_report, receiptIcon) { comparing = true },
        Tool(R.string.wf_edit_text, receiptIcon) { if (dao != null) activeWorkflow = WorkflowKind.OCR_TO_TEXT },
        Tool(R.string.wf_notes_summary, bookIcon) { if (dao != null) activeWorkflow = WorkflowKind.NOTES_TO_SUMMARY },
        Tool(R.string.wf_invoice_csv, receiptIcon) { if (dao != null) activeWorkflow = WorkflowKind.INVOICE_TO_CSV },
        Tool(R.string.wf_exam_pdf, bookIcon) { if (dao != null) activeWorkflow = WorkflowKind.EXAM_TO_SEARCHABLE_PDF },
        Tool(R.string.wf_contract_docx, mergeIcon) { if (dao != null) activeWorkflow = WorkflowKind.CONTRACT_TO_DOCX },
        Tool(R.string.wf_id_vault, Icons.Default.Lock) { if (dao != null) activeWorkflow = WorkflowKind.ID_TO_VAULT },
    )
}
