package ai.tahadeab.aravision

import ai.tahadeab.aravision.workspaceString as stringResource
import ai.tahadeab.aravision.core.inference.OfflineText
import ai.tahadeab.aravision.core.pdf.*
import ai.tahadeab.aravision.feature.scanner.decode
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import java.io.File

/** Keep coordinates and text bound to the same digest until all export inputs are ready. */
internal class RecognizedPdfPage(file: File, session: OfflineText.Session, edge: Int) {
    private lateinit var input: SearchablePdfExporter.PageInput
    private val revision = ImageRevision.recognize(file) { source ->
        val bitmap = decode(source, edge)
        try {
            val result = session.read(bitmap)
            input = SearchablePdfExporter.PageInput(
                source, result.text, bitmap.width, bitmap.height,
                result.lines.map {
                    SearchablePdfExporter.OcrLine(it.text, it.left.toFloat(), it.top.toFloat(),
                        it.right.toFloat(), it.bottom.toFloat())
                },
                requireImage = true,
            )
            result.text
        } finally {
            bitmap.recycle()
        }
    }

    fun verifiedInput(): SearchablePdfExporter.PageInput {
        check(revision.textFor(input.imageFile) == input.ocrText)
        return input
    }
}

@Composable
internal fun PdfExport(
    title:String,
    paths:List<String>,
    enabled:Boolean,
    ocrTexts:List<String?> = emptyList(),
    eraseInk:Boolean = false,
) {
    var open by remember { mutableStateOf(false) }
    TextButton(enabled=enabled,onClick={open=true}) { Text("PDF") }
    if(!open) return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(title) }
    var options by remember { mutableStateOf(PdfOptions()) }
    var reverse by remember { mutableStateOf(false) }
    var searchable by remember { mutableStateOf(ocrTexts.any { !it.isNullOrBlank() }) }
    var job by remember { mutableStateOf<Job?>(null) }
    var count by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf<File?>(null) }
    var saved by remember { mutableStateOf(false) }
    val filename = name.trim().replace(Regex("""[\\/\p{Cntrl}]"""),"_").take(80)
        .replace(Regex("(?i)\\.pdf$"),"")+".pdf"
    fun runTask(block:suspend CoroutineScope.()->Unit) {
        failed=false
        job=scope.launch {
            try { block() }
            catch(e:CancellationException){ throw e }
            catch(_:Exception){ failed=true }
            catch(_:OutOfMemoryError){ failed=true }
            finally { job=null }
        }
    }
    val picker=rememberLauncherForActivityResult(CreateDocument("application/pdf")) { uri ->
        val file=ready
        if(uri!=null && file!=null) runTask {
            withContext(Dispatchers.IO) {
                saveDocument(ctx,uri,file)
            }
            saved=true
        }
    }
    val file=ready
    var reading by remember { mutableStateOf(false) }
    if(reading && file!=null) {
        PdfReader(file,filename,file.path) { reading=false }
        return
    }
    AlertDialog(onDismissRequest={if(job==null) open=false},title={Text("PDF")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if(job!=null) {
                LinearProgressIndicator()
                Text("$count / ${paths.size}")
            } else if(file!=null) {
                Text(filename)
                TextButton(onClick={reading=true}) { Text(stringResource(R.string.read_pdf)) }
                if(saved) Text(stringResource(R.string.saved))
                TextButton(onClick={runTask {
                    ctx.sendExports(listOf(file),"application/pdf")
                }}) { Text(stringResource(R.string.share)) }
            } else {
                OutlinedTextField(name,{name=it},singleLine=true,label={Text(stringResource(R.string.rename))})
                PdfChoice(listOf("A4","Letter",stringResource(R.string.original)),options.paper.ordinal) {
                    options=options.copy(paper=Paper.values()[it])
                }
                PdfChoice(stringResource(R.string.pdf_orientation).split("|"),options.orientation.ordinal) {
                    options=options.copy(orientation=Orientation.values()[it])
                }
                PdfChoice(stringResource(R.string.pdf_scale).split("|"),if(options.fill) 1 else 0) {
                    options=options.copy(fill=it==1)
                }
                Text(stringResource(R.string.pdf_margin,options.margin))
                Slider(options.margin.toFloat(),{options=options.copy(margin=it.toInt())},valueRange=0f..72f,steps=71)
                Text(stringResource(R.string.pdf_quality))
                PdfChoice(Quality.values().map { "${it.edge} px" },options.quality.ordinal) {
                    options=options.copy(quality=Quality.values()[it])
                }
                if(paths.size>1) FilterChip(reverse,{reverse=!reverse},{Text(stringResource(R.string.pdf_reverse))})
                FilterChip(searchable,{searchable=!searchable},{Text(stringResource(R.string.searchable_pdf_option))})
            }
            if(failed) Text(stringResource(R.string.pdf_error))
        }
    },confirmButton={
        if(job==null) Button(enabled=name.isNotBlank(),onClick={
            if(file!=null) {
                try { picker.launch(filename) } catch(_:Exception){ failed=true }
            } else runTask {
                count=0
                val orderedIndices = if(reverse) paths.indices.reversed() else paths.indices.toList()
                val pages=orderedIndices.map { File(paths[it]) }
                ready=withContext(Dispatchers.IO) {
                    val dir=File(ctx.cacheDir,"exports")
                    check(dir.isDirectory || dir.mkdirs())
                    val cutoff = System.currentTimeMillis() - 86_400_000L
                    dir.listFiles()?.filter { file ->
                        file.isFile && file.lastModified() < cutoff && (
                            file.name.startsWith("document-") && file.extension == "pdf" ||
                            file.name.startsWith("pdf-page-") && file.extension == "jpg" ||
                            file.name.startsWith("pdf-") && file.extension == "part"
                        )
                    }?.forEach { it.delete() }
                    val target=File(dir,"document-${java.util.UUID.randomUUID()}.pdf")
                    val temporary = mutableListOf<File>()
                    try {
                        val root = File(ctx.noBackupFilesDir, "ocr")
                        if (searchable) ai.tahadeab.aravision.core.opencv.TextModels.prepare(root, currentCoroutineContext().job)
                        val rendered = if (!searchable && !eraseInk) pages else pages.map { file ->
                            ensureActive()
                            val source = decode(checkedSource(File(ctx.filesDir, "scans"), file.path), options.quality.edge)
                            try {
                                val finalImage = if (eraseInk) ai.tahadeab.aravision.core.opencv.enhance(
                                    source, ai.tahadeab.aravision.core.opencv.Preset.ERASE_HANDWRITING
                                ) else source
                                try {
                                    val tmp = File.createTempFile("pdf-page-", ".jpg", dir)
                                    temporary.add(tmp)
                                    tmp.outputStream().use { check(finalImage.compress(android.graphics.Bitmap.CompressFormat.JPEG, 95, it)) }
                                    tmp
                                } finally { if (finalImage !== source) finalImage.recycle() }
                            } finally { source.recycle() }
                        }
                        if (searchable) {
                            val recognized = OfflineText.withSession(root) { session ->
                                rendered.mapIndexed { index, file ->
                                    ensureActive()
                                    RecognizedPdfPage(file, session, options.quality.edge).also { count = index + 1 }
                                }
                            }
                            val inputs = recognized.map { ensureActive(); it.verifiedInput() }
                            check(inputs.any { !it.ocrText.isNullOrBlank() })
                            SearchablePdfExporter.export(inputs, target, checkActive = { ensureActive() })
                        } else {
                            createPdf(target,rendered,options,::decode,{ensureActive()},{count=it})
                        }
                        ensureActive()
                        target
                    } catch (failure: Throwable) {
                        target.delete()
                        throw failure
                    } finally {
                        temporary.forEach { it.delete() }
                    }
                }
            }
        }) { Text(stringResource(if(file==null) R.string.pdf_create else R.string.save)) }
    },dismissButton={
        if(job==null) TextButton(onClick={open=false}) { Text(stringResource(R.string.close)) }
        else if(file==null) TextButton(onClick={job?.cancel()}) { Text(stringResource(R.string.pdf_cancel)) }
    })
}

@Composable
internal fun PdfChoice(labels:List<String>,selected:Int,choose:(Int)->Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        labels.forEachIndexed { i,label -> FilterChip(i==selected,{choose(i)},{Text(label)}) }
    }
}
