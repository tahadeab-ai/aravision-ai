package ai.tahadeab.aravision

import ai.tahadeab.aravision.workspaceString as stringResource
import ai.tahadeab.aravision.core.database.DocumentEntity
import ai.tahadeab.aravision.core.database.LibraryDao
import ai.tahadeab.aravision.core.inference.AraDegDocRuntime
import ai.tahadeab.aravision.core.inference.OfflineText
import ai.tahadeab.aravision.core.inference.TranslationSupport
import ai.tahadeab.aravision.core.inference.summarizeLocal
import ai.tahadeab.aravision.core.inference.translateLocal
import ai.tahadeab.aravision.core.opencv.NcnnYoloSegDetector
import ai.tahadeab.aravision.core.opencv.TextModels
import ai.tahadeab.aravision.core.opencv.VlmFiles
import ai.tahadeab.aravision.core.pdf.DocxWriter
import ai.tahadeab.aravision.core.pdf.PdfTextExtractor
import ai.tahadeab.aravision.feature.scanner.decode
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.File

internal enum class TranslationMode { TEXT, SAVED_DOC, EXTERNAL_PDF, IMAGE }

@Composable
internal fun TranslationStudio(
    initialText: String = "",
    initialDocId: String? = null,
    dao: LibraryDao? = null,
    dismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var mode by remember(initialDocId) {
        mutableStateOf(if (initialDocId != null && dao != null) TranslationMode.SAVED_DOC else TranslationMode.TEXT)
    }
    var sourceLang by remember(initialText) {
        mutableStateOf(if (initialText.isNotBlank()) TranslationSupport.detectSourceLang(initialText) else "en")
    }
    var targetLang by remember(sourceLang) {
        mutableStateOf(if (sourceLang == "ar") "en" else "ar")
    }
    var sourceDropdown by remember { mutableStateOf(false) }
    var targetDropdown by remember { mutableStateOf(false) }

    var inputText by remember { mutableStateOf(initialText) }
    var originalOutput by remember { mutableStateOf(initialText) }
    var translatedOutput by remember { mutableStateOf("") }
    var bilingualView by remember { mutableStateOf(false) }

    var savedDocs by remember { mutableStateOf<List<DocumentEntity>>(emptyList()) }
    var selectedDocId by remember(initialDocId) { mutableStateOf(initialDocId) }
    var pickedPdfUri by remember { mutableStateOf<Uri?>(null) }
    var pickedImageUri by remember { mutableStateOf<Uri?>(null) }

    var job by remember { mutableStateOf<Job?>(null) }
    var progressText by remember { mutableStateOf("") }
    var errorRes by remember { mutableIntStateOf(0) }
    var infoRes by remember { mutableIntStateOf(0) }

    val vlmRuntime = remember(ctx) {
        AraDegDocRuntime(
            nativeLibDir = File(ctx.applicationInfo.nativeLibraryDir),
            modelsDir = VlmFiles.modelsDir(ctx.filesDir),
            cacheDir = ctx.cacheDir,
            releaseDetector = { NcnnYoloSegDetector.releaseActive() },
        )
    }

    LaunchedEffect(dao, mode) {
        if (dao != null && mode == TranslationMode.SAVED_DOC) {
            savedDocs = runCatching { dao.toolDocuments(ctx) }.getOrDefault(emptyList())
            if (selectedDocId == null && savedDocs.isNotEmpty()) selectedDocId = savedDocs.first().id
        }
    }

    val pdfPicker = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) { pickedPdfUri = uri; errorRes = 0 }
    }
    val imagePicker = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) { pickedImageUri = uri; errorRes = 0 }
    }

    val displayedOutput = remember(originalOutput, translatedOutput, bilingualView) {
        if (translatedOutput.isBlank()) ""
        else if (bilingualView) TranslationSupport.formatBilingual(originalOutput, translatedOutput)
        else translatedOutput
    }

    val exportDocx = rememberLauncherForActivityResult(
        CreateDocument("application/vnd.openxmlformats-officedocument.wordprocessingml.document")
    ) { uri ->
        if (uri == null || displayedOutput.isBlank()) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val tmp = File.createTempFile("tr-", ".docx", ctx.cacheDir)
            try {
                DocxWriter.write(tmp, "AraVision Translation", displayedOutput)
                saveDocument(ctx, uri, tmp)
                withContext(Dispatchers.Main) { infoRes = R.string.saved }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { errorRes = R.string.unavailable }
            } finally {
                tmp.delete()
            }
        }
    }

    val exportPdf = rememberLauncherForActivityResult(CreateDocument("application/pdf")) { uri ->
        if (uri == null || displayedOutput.isBlank()) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val tmp = File.createTempFile("tr-", ".pdf", ctx.cacheDir)
            try {
                writeTranslationPdf(displayedOutput, tmp)
                saveDocument(ctx, uri, tmp)
                withContext(Dispatchers.Main) { infoRes = R.string.saved }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { errorRes = R.string.unavailable }
            } finally {
                tmp.delete()
            }
        }
    }

    fun langLabel(code: String): String = when (code) {
        "ar" -> ctx.getString(R.string.lang_ar)
        "en" -> ctx.getString(R.string.lang_en)
        "fr" -> ctx.getString(R.string.lang_fr)
        "de" -> ctx.getString(R.string.lang_de)
        "es" -> ctx.getString(R.string.lang_es)
        "tr" -> ctx.getString(R.string.lang_tr)
        else -> code.uppercase()
    }

    fun startTranslation() {
        errorRes = 0
        infoRes = 0
        translatedOutput = ""
        originalOutput = ""
        progressText = ""
        job = scope.launch {
            try {
                val pair: Pair<String, String> = withContext(Dispatchers.IO) {
                    val activeJob = currentCoroutineContext().job
                    when (mode) {
                        TranslationMode.TEXT -> {
                            val src = inputText.trim()
                            require(src.isNotBlank())
                            val tr = translateLocal(src, sourceLang, targetLang)
                            src to tr
                        }
                        TranslationMode.SAVED_DOC -> {
                            val db = requireNotNull(dao)
                            val docId = requireNotNull(selectedDocId)
                            val pages = db.toolPages(ctx, docId)
                            require(pages.isNotEmpty())
                            val origParts = mutableListOf<String>()
                            val transParts = mutableListOf<String>()
                            val ocrRoot = File(ctx.noBackupFilesDir, "ocr")
                            pages.forEachIndexed { idx, page ->
                                activeJob.ensureActive()
                                withContext(Dispatchers.Main) {
                                    progressText = ctx.getString(R.string.tr_page_progress, idx + 1, pages.size)
                                }
                                var pageText = page.ocrText.orEmpty().trim()
                                if (pageText.isBlank()) {
                                    val imgFile = checkedSource(File(ctx.filesDir, "scans"), page.processedPath ?: page.originalPath)
                                    pageText = if (vlmRuntime.canRunVlm()) {
                                        vlmRuntime.ocr(imgFile.readBytes())
                                    } else {
                                        TextModels.prepare(ocrRoot, activeJob)
                                        val bmp = decode(imgFile, 2000)
                                        try { OfflineText.read(ocrRoot, bmp) } finally { bmp.recycle() }
                                    }
                                    if (pageText.isNotBlank()) runCatching { db.storeText(page.id, pageText) }
                                }
                                if (pageText.isNotBlank()) {
                                    origParts.add(pageText)
                                    transParts.add(translateLocal(pageText, sourceLang, targetLang))
                                }
                            }
                            origParts.joinToString("\n\n") to transParts.joinToString("\n\n")
                        }
                        TranslationMode.EXTERNAL_PDF -> {
                            val uri = requireNotNull(pickedPdfUri)
                            val tmpPdf = File.createTempFile("tr-in-", ".pdf", ctx.cacheDir)
                            try {
                                ctx.contentResolver.openInputStream(uri)?.use { inp ->
                                    tmpPdf.outputStream().use { inp.copyTo(it) }
                                } ?: error("Cannot read PDF")
                                val raw = PdfTextExtractor.extract(tmpPdf).trim()
                                require(raw.isNotBlank())
                                val chunks = raw.split(Regex("\\f")).map { it.trim() }.filter { it.isNotEmpty() }
                                val transParts = chunks.mapIndexed { idx, chunk ->
                                    activeJob.ensureActive()
                                    withContext(Dispatchers.Main) {
                                        progressText = ctx.getString(R.string.tr_page_progress, idx + 1, chunks.size)
                                    }
                                    translateLocal(chunk, sourceLang, targetLang)
                                }
                                chunks.joinToString("\n\n") to transParts.joinToString("\n\n")
                            } finally {
                                tmpPdf.delete()
                            }
                        }
                        TranslationMode.IMAGE -> {
                            val uri = requireNotNull(pickedImageUri)
                            val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                                ?: error("Cannot read image")
                            if (vlmRuntime.canRunVlm() && targetLang in setOf("ar", "en")) {
                                val visual = vlmRuntime.translate(bytes, toArabic = targetLang == "ar")
                                ctx.getString(R.string.tr_visual_source) to visual
                            } else {
                                val tmpImg = File.createTempFile("tr-img-", ".jpg", ctx.cacheDir)
                                try {
                                    tmpImg.writeBytes(bytes)
                                    val ocrRoot = File(ctx.noBackupFilesDir, "ocr")
                                    TextModels.prepare(ocrRoot, activeJob)
                                    val bmp = decode(tmpImg, 2000)
                                    val extracted = try { OfflineText.read(ocrRoot, bmp) } finally { bmp.recycle() }
                                    require(extracted.isNotBlank())
                                    val detected = TranslationSupport.detectSourceLang(extracted)
                                    extracted to translateLocal(extracted, detected, targetLang)
                                } finally {
                                    tmpImg.delete()
                                }
                            }
                        }
                    }
                }
                originalOutput = pair.first
                translatedOutput = pair.second
                progressText = ""
            } catch (e: CancellationException) {
                progressText = ""
                throw e
            } catch (_: Exception) {
                progressText = ""
                errorRes = R.string.model_network
            } finally {
                job = null
            }
        }
    }

    Dialog(
        onDismissRequest = { job?.cancel(); dismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        GlassWorkspace {
            Column(
                Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Header
                AraGlassSurface(Modifier.fillMaxWidth(), raised = false) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.tr_studio_title), style = MaterialTheme.typography.titleLarge)
                            Text(stringResource(R.string.translate_note), style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = { job?.cancel(); dismiss() }) {
                            Text(stringResource(R.string.close))
                        }
                    }
                }

                // 4 Input Mode Chips
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip(mode == TranslationMode.TEXT, { mode = TranslationMode.TEXT }, { Text(stringResource(R.string.tr_mode_text)) })
                    if (dao != null) {
                        FilterChip(mode == TranslationMode.SAVED_DOC, { mode = TranslationMode.SAVED_DOC }, { Text(stringResource(R.string.tr_mode_doc)) })
                    }
                    FilterChip(mode == TranslationMode.EXTERNAL_PDF, { mode = TranslationMode.EXTERNAL_PDF }, { Text(stringResource(R.string.tr_mode_pdf)) })
                    FilterChip(mode == TranslationMode.IMAGE, { mode = TranslationMode.IMAGE }, { Text(stringResource(R.string.tr_mode_image)) })
                }

                // 6-Language Source/Target Bar + Swap
                AraGlassSurface(Modifier.fillMaxWidth(), raised = false) {
                    Row(
                        Modifier.fillMaxWidth().padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Box(Modifier.weight(1f)) {
                            OutlinedButton(onClick = { sourceDropdown = true }, modifier = Modifier.fillMaxWidth()) {
                                Text(langLabel(sourceLang), maxLines = 1)
                            }
                            DropdownMenu(expanded = sourceDropdown, onDismissRequest = { sourceDropdown = false }) {
                                TranslationSupport.supportedCodes.forEach { code ->
                                    DropdownMenuItem(
                                        text = { Text(langLabel(code)) },
                                        onClick = { sourceLang = code; sourceDropdown = false },
                                    )
                                }
                            }
                        }
                        TextButton(onClick = {
                            val swapped = TranslationSupport.swapLangs(sourceLang, targetLang)
                            sourceLang = swapped.first
                            targetLang = swapped.second
                        }) { Text("↔") }
                        Box(Modifier.weight(1f)) {
                            OutlinedButton(onClick = { targetDropdown = true }, modifier = Modifier.fillMaxWidth()) {
                                Text(langLabel(targetLang), maxLines = 1)
                            }
                            DropdownMenu(expanded = targetDropdown, onDismissRequest = { targetDropdown = false }) {
                                TranslationSupport.supportedCodes.forEach { code ->
                                    DropdownMenuItem(
                                        text = { Text(langLabel(code)) },
                                        onClick = { targetLang = code; targetDropdown = false },
                                    )
                                }
                            }
                        }
                    }
                }

                // Input / Result scroll body
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when (mode) {
                        TranslationMode.TEXT -> {
                            OutlinedTextField(
                                value = inputText,
                                onValueChange = {
                                    inputText = it
                                    if (it.length in 1..40) sourceLang = TranslationSupport.detectSourceLang(it)
                                },
                                label = { Text(stringResource(R.string.tr_text_hint)) },
                                enabled = job == null,
                                minLines = 3,
                                maxLines = 8,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        TranslationMode.SAVED_DOC -> {
                            if (savedDocs.isEmpty()) {
                                Text(stringResource(R.string.empty))
                            } else {
                                Row(
                                    Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    savedDocs.take(15).forEach { doc ->
                                        FilterChip(
                                            selected = selectedDocId == doc.id,
                                            onClick = { selectedDocId = doc.id },
                                            label = { Text(doc.title, maxLines = 1) },
                                        )
                                    }
                                }
                            }
                        }
                        TranslationMode.EXTERNAL_PDF -> {
                            OutlinedButton(onClick = { runCatching { pdfPicker.launch(arrayOf("application/pdf")) } }) {
                                Text(if (pickedPdfUri == null) stringResource(R.string.tr_pick_pdf) else stringResource(R.string.tr_pdf_ready))
                            }
                        }
                        TranslationMode.IMAGE -> {
                            OutlinedButton(onClick = { runCatching { imagePicker.launch(arrayOf("image/*")) } }) {
                                Text(if (pickedImageUri == null) stringResource(R.string.tr_pick_image) else stringResource(R.string.tr_image_ready))
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val canRun = job == null && when (mode) {
                            TranslationMode.TEXT -> inputText.isNotBlank()
                            TranslationMode.SAVED_DOC -> selectedDocId != null
                            TranslationMode.EXTERNAL_PDF -> pickedPdfUri != null
                            TranslationMode.IMAGE -> pickedImageUri != null
                        }
                        Button(enabled = canRun, onClick = ::startTranslation) {
                            Text(stringResource(R.string.studio_translation))
                        }
                        if (mode == TranslationMode.TEXT) {
                            OutlinedButton(enabled = job == null && inputText.isNotBlank(), onClick = {
                                originalOutput = inputText
                                translatedOutput = summarizeLocal(inputText)
                            }) { Text(stringResource(R.string.summarize)) }
                        }
                        if (job != null) {
                            TextButton(onClick = { job?.cancel() }) {
                                Text(stringResource(R.string.pdf_cancel))
                            }
                        }
                    }

                    if (job != null) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (progressText.isNotBlank()) Text(progressText, style = MaterialTheme.typography.bodySmall)
                    }
                    if (errorRes != 0) Text(stringResource(errorRes), color = MaterialTheme.colorScheme.error)
                    if (infoRes != 0) Text(stringResource(infoRes), color = MaterialTheme.colorScheme.primary)

                    if (translatedOutput.isNotBlank()) {
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            FilterChip(!bilingualView, { bilingualView = false }, { Text(stringResource(R.string.tr_view_translated)) })
                            FilterChip(bilingualView, { bilingualView = true }, { Text(stringResource(R.string.tr_view_bilingual)) })
                        }
                        AraGlassSurface(Modifier.fillMaxWidth(), raised = false) {
                            SelectionContainer {
                                Text(
                                    displayedOutput,
                                    modifier = Modifier.padding(12.dp),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            TextButton(onClick = {
                                ContextCompat.getSystemService(ctx, ClipboardManager::class.java)
                                    ?.setPrimaryClip(ClipData.newPlainText("Translation", displayedOutput))
                                infoRes = R.string.bench_copied
                            }) { Text(stringResource(R.string.ocr_copy)) }
                            TextButton(onClick = {
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, displayedOutput)
                                }
                                runCatching { ctx.startActivity(Intent.createChooser(send, null)) }
                            }) {
                                Icon(Icons.Default.Share, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.share))
                            }
                            TextButton(onClick = { runCatching { exportDocx.launch("translation.docx") } }) {
                                Text(".docx")
                            }
                            TextButton(onClick = { runCatching { exportPdf.launch("translation.pdf") } }) {
                                Text("PDF")
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Use Android shaping and direction detection, and split only between full lines. */
internal fun writeTranslationPdf(text: String, target: File) {
    require(text.isNotBlank())
    val paint = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 14f }
    val layout = android.text.StaticLayout.Builder.obtain(text, 0, text.length, paint, 523)
        .setTextDirection(android.text.TextDirectionHeuristics.FIRSTSTRONG_LTR)
        .setLineSpacing(3f, 1f).build()
    val pdf = android.graphics.pdf.PdfDocument()
    try {
        var first = 0
        var number = 1
        while (first < layout.lineCount) {
            val top = layout.getLineTop(first)
            var end = first + 1
            while (end < layout.lineCount && layout.getLineBottom(end) - top <= 770) end++
            val page = pdf.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(595, 842, number++).create())
            try {
                page.canvas.apply {
                    translate(36f, 36f)
                    clipRect(0, 0, 523, layout.getLineBottom(end - 1) - top)
                    translate(0f, -top.toFloat())
                    layout.draw(this)
                }
            } finally { pdf.finishPage(page) }
            first = end
        }
        target.outputStream().use { pdf.writeTo(it) }
    } finally { pdf.close() }
}
