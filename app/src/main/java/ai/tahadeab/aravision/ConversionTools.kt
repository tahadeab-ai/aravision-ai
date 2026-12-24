package ai.tahadeab.aravision

import ai.tahadeab.aravision.workspaceString as stringResource
import ai.tahadeab.aravision.feature.scanner.readMedia
import ai.tahadeab.aravision.feature.scanner.PDF_TYPE

import ai.tahadeab.aravision.core.database.LibraryDao
import ai.tahadeab.aravision.core.inference.AraDegDocRuntime
import ai.tahadeab.aravision.core.inference.OfflineText
import ai.tahadeab.aravision.core.opencv.DetectorModels
import ai.tahadeab.aravision.core.opencv.NcnnYoloSegDetector
import ai.tahadeab.aravision.core.opencv.TextModels
import ai.tahadeab.aravision.core.pdf.*
import ai.tahadeab.aravision.feature.scanner.decode
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.flow.first
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.*

private enum class Mode(val title:Int) {
    PDF(R.string.cv_pdf), PAGE(R.string.cv_page), IMAGE(R.string.cv_image), OPT(R.string.cv_opt)
}

@Composable internal fun rememberCompression():()->Unit {
    var show by remember { mutableStateOf(false) }
    if(show) Converter(Mode.OPT){show=false}
    return { show=true }
}

@Composable internal fun ConversionTools(dao: LibraryDao? = null) {
    var mode by remember { mutableStateOf<Mode?>(null) }
    var protectMode by remember { mutableStateOf<Boolean?>(null) }
    var wordOpen by remember { mutableStateOf(false) }
    var longImageOpen by remember { mutableStateOf(false) }
    var ledgerOpen by remember { mutableStateOf(false) }
    ToolGroup(R.string.cv_title, *(Mode.values().map {
        val icon = when (it) {
            Mode.PDF -> imagesToPdfIcon
            Mode.PAGE -> photoIcon
            Mode.IMAGE -> Icons.Default.Build
            Mode.OPT -> compressIcon
        }
        Tool(it.title, icon) { mode = it }
    } + listOf(
        Tool(R.string.cv_word, wordIcon) { wordOpen = true },
        Tool(R.string.cv_long_image, longImageIcon) { longImageOpen = true },
        Tool(R.string.ledger_title, ledgerIcon) { ledgerOpen = true },
        Tool(R.string.pdf_protect, Icons.Default.Lock) { protectMode = true },
        Tool(R.string.pdf_unlock, unlockIcon) { protectMode = false },
    )).toTypedArray())
    mode?.let { Converter(it) { mode = null } }
    protectMode?.let { encrypt -> PdfSecurityDialog(encrypt) { protectMode = null } }
    if (wordOpen) WordExportDialog(dao) { wordOpen = false }
    if (longImageOpen) LongImageDialog { longImageOpen = false }
    if (ledgerOpen && dao != null) ReceiptLedgerDialog(dao) { ledgerOpen = false }
}

@Composable private fun WordExportDialog(dao: LibraryDao?, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var staged by remember { mutableStateOf<File?>(null) }
    var savedDocs by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    LaunchedEffect(dao) {
        if (dao != null) {
            runCatching { savedDocs = dao.recent().first().map { it.id to it.title } }
        }
    }
    val saveDocx = rememberLauncherForActivityResult(
        CreateDocument("application/vnd.openxmlformats-officedocument.wordprocessingml.document")
    ) { uri ->
        val f = staged
        if (uri != null && f != null) {
            busy = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { saveDocument(context, uri, f) }
                    status = R.string.cv_done
                } catch (_: Exception) {
                    status = R.string.cv_fail
                } finally {
                    f.delete()
                    staged = null
                    busy = false
                }
            }
        }
    }
    val pickSource = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        status = 0
        scope.launch {
            try {
                val out = withContext(Dispatchers.IO) {
                    val mime = context.contentResolver.getType(uri).orEmpty()
                    val isPdf = mime.contains("pdf")
                    val src = File.createTempFile("word-in-", if (isPdf) ".pdf" else ".img", context.cacheDir)
                    val dst = File.createTempFile("word-out-", ".docx", context.cacheDir)
                    try {
                        readMedia(context.contentResolver, uri, src, 33554432L)
                        val text = if (isPdf) {
                            PDDocument.load(src).use { doc -> PDFTextStripper().getText(doc).orEmpty() }
                        } else {
                            val vlm = AraDegDocRuntime(
                                nativeLibDir = File(context.applicationInfo.nativeLibraryDir),
                                modelsDir = File(context.filesDir, "models/vlm"),
                                cacheDir = context.cacheDir,
                                releaseDetector = { runCatching { NcnnYoloSegDetector(context.filesDir, DetectorModels).release() } },
                            )
                            if (vlm.canRunVlm()) vlm.ocr(src.readBytes())
                            else {
                                val root = File(context.noBackupFilesDir, "ocr")
                                TextModels.prepare(root, requireNotNull(coroutineContext[Job]))
                                val bmp = decode(src, 2200)
                                try { OfflineText.read(root, bmp) } finally { bmp.recycle() }
                            }
                        }
                        DocxWriter.write(dst, "AraVision", text)
                        dst
                    } finally { src.delete() }
                }
                staged = out
                saveDocx.launch("AraVision.docx")
            } catch (_: Exception) {
                status = R.string.cv_fail
            } finally { busy = false }
        }
    }
    Dialog(close) {
        AraGlassSurface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.cv_word), style = MaterialTheme.typography.titleLarge)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (status != 0) Text(stringResource(status))
                Button(enabled = !busy, onClick = {
                    runCatching { pickSource.launch(arrayOf("application/pdf", "image/*")) }.onFailure { status = R.string.cv_fail }
                }) { Text(stringResource(R.string.cv_pick)) }
                if (savedDocs.isNotEmpty() && dao != null) {
                    Text(stringResource(R.string.diff_from_library), style = MaterialTheme.typography.labelSmall)
                    savedDocs.take(6).forEach { (id, docTitle) ->
                        OutlinedButton(enabled = !busy, onClick = {
                            busy = true
                            scope.launch {
                                try {
                                    val dst = withContext(Dispatchers.IO) {
                                        val body = dao.pages(id).mapNotNull { it.ocrText }.joinToString("\n\n")
                                        File.createTempFile("word-lib-", ".docx", context.cacheDir).also {
                                            DocxWriter.write(it, docTitle, body)
                                        }
                                    }
                                    staged = dst
                                    saveDocx.launch("$docTitle.docx")
                                } catch (_: Exception) {
                                    status = R.string.cv_fail
                                } finally { busy = false }
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text(docTitle, maxLines = 1) }
                    }
                }
                TextButton(close) { Text(stringResource(R.string.close)) }
            }
        }
    }
}

@Composable private fun LongImageDialog(close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var png by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableIntStateOf(0) }
    var staged by remember { mutableStateOf<File?>(null) }
    val save = rememberLauncherForActivityResult(CreateDocument(if (png) "image/png" else "image/jpeg")) { uri ->
        val f = staged
        if (uri != null && f != null) {
            busy = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { saveDocument(context, uri, f) }
                    status = R.string.cv_done
                } catch (_: Exception) {
                    status = R.string.cv_fail
                } finally {
                    f.delete()
                    staged = null
                    busy = false
                }
            }
        }
    }
    val pick = rememberLauncherForActivityResult(OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        busy = true
        status = 0
        scope.launch {
            try {
                val out = withContext(Dispatchers.IO) {
                    val dir = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "long-").toFile()
                    val dst = File.createTempFile("long-out-", if (png) ".png" else ".jpg", context.cacheDir)
                    try {
                        val files = uris.take(30).mapIndexed { i, u ->
                            File(dir, "$i.img").also { f -> readMedia(context.contentResolver, u, f, 16_777_216L) }
                        }
                        LongImageExporter.export(
                            sources = files,
                            output = dst,
                            png = png,
                            decodePage = { f, edge -> decode(f, edge) },
                        )
                        dst
                    } finally { dir.deleteRecursively() }
                }
                staged = out
                save.launch(if (png) "AraVision-Long.png" else "AraVision-Long.jpg")
            } catch (_: Exception) {
                status = R.string.cv_fail
            } finally { busy = false }
        }
    }
    Dialog(close) {
        AraGlassSurface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.cv_long_image), style = MaterialTheme.typography.titleLarge)
                PdfChoice(listOf("JPEG", "PNG"), if (png) 1 else 0) { png = it == 1 }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (status != 0) Text(stringResource(status))
                Button(enabled = !busy, onClick = {
                    runCatching { pick.launch(arrayOf("image/*")) }.onFailure { status = R.string.cv_fail }
                }) { Text(stringResource(R.string.cv_pick)) }
                TextButton(close) { Text(stringResource(R.string.close)) }
            }
        }
    }
}

@Composable internal fun PageNumberingDialog(close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var position by remember { mutableStateOf(PageNumbering.Position.BOTTOM_CENTER) }
    var format by remember { mutableStateOf(PageNumbering.Format.NUMBER_OF_TOTAL) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableIntStateOf(0) }
    var staged by remember { mutableStateOf<File?>(null) }
    val save = rememberLauncherForActivityResult(CreateDocument("application/pdf")) { uri ->
        val f = staged
        if (uri != null && f != null) {
            busy = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { saveDocument(context, uri, f) }
                    status = R.string.cv_done
                } catch (_: Exception) {
                    status = R.string.cv_fail
                } finally {
                    f.delete()
                    staged = null
                    busy = false
                }
            }
        }
    }
    val pick = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        status = 0
        scope.launch {
            try {
                val out = withContext(Dispatchers.IO) {
                    val src = File.createTempFile("num-in-", ".pdf", context.cacheDir)
                    val dst = File.createTempFile("num-out-", ".pdf", context.cacheDir)
                    try {
                        readMedia(context.contentResolver, uri, src, 33554432L)
                        PageNumbering.stamp(src, dst, PageNumbering.Options(position = position, format = format))
                        dst
                    } finally { src.delete() }
                }
                staged = out
                save.launch("AraVision-Numbered.pdf")
            } catch (_: Exception) {
                status = R.string.cv_fail
            } finally { busy = false }
        }
    }
    Dialog(close) {
        AraGlassSurface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.page_numbers_title), style = MaterialTheme.typography.titleLarge)
                PdfChoice(
                    listOf(stringResource(R.string.page_num_pos_left), stringResource(R.string.page_num_pos_center), stringResource(R.string.page_num_pos_right)),
                    position.ordinal,
                ) { position = PageNumbering.Position.values()[it] }
                PdfChoice(
                    listOf(stringResource(R.string.page_num_format_single), stringResource(R.string.page_num_format_total)),
                    format.ordinal,
                ) { format = PageNumbering.Format.values()[it] }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (status != 0) Text(stringResource(status))
                Button(enabled = !busy, onClick = {
                    runCatching { pick.launch(arrayOf("application/pdf")) }.onFailure { status = R.string.cv_fail }
                }) { Text(stringResource(R.string.cv_pick)) }
                TextButton(close) { Text(stringResource(R.string.close)) }
            }
        }
    }
}

@Composable private fun PdfSecurityDialog(encrypt: Boolean, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var status by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var staged by remember { mutableStateOf<File?>(null) }
    val save = rememberLauncherForActivityResult(CreateDocument("application/pdf")) { uri ->
        val f = staged
        if(uri != null && f != null) {
            busy = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { saveDocument(context, uri, f) }
                    status = R.string.cv_done
                } catch(_: Exception) {
                    status = R.string.cv_fail
                } finally {
                    f.delete()
                    staged = null
                    busy = false
                }
            }
        }
    }
    val pick = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if(uri != null && password.isNotBlank()) {
            busy = true
            status = 0
            scope.launch {
                try {
                    val out = withContext(Dispatchers.IO) {
                        val src = File.createTempFile("sec-in-", ".pdf", context.cacheDir)
                        val dst = File.createTempFile("sec-out-", ".pdf", context.cacheDir)
                        try {
                            readMedia(context.contentResolver, uri, src, 33554432L)
                            if(encrypt) PdfSecurity.protect(src, dst, password)
                            else PdfSecurity.unlock(src, dst, password)
                            dst
                        } finally { src.delete() }
                    }
                    staged = out
                    save.launch(if(encrypt) "protected.pdf" else "unlocked.pdf")
                } catch(_: Exception) {
                    status = R.string.cv_fail
                } finally {
                    busy = false
                }
            }
        }
    }
    Dialog(close) {
        AraGlassSurface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(if(encrypt) R.string.pdf_protect else R.string.pdf_unlock), style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(password, { password = it }, label = { Text(stringResource(R.string.pdf_password_hint)) }, singleLine = true)
                if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if(status != 0) Text(stringResource(status))
                Button(enabled = !busy && password.isNotBlank(), onClick = {
                    runCatching { pick.launch(arrayOf("application/pdf")) }.onFailure { status = R.string.cv_fail }
                }) { Text(stringResource(R.string.cv_pick)) }
                TextButton(close) { Text(stringResource(R.string.close)) }
            }
        }
    }
}

internal fun transferBytes(input:InputStream,out:OutputStream,limit:Long,active:()->Unit):Long {
    val buffer=ByteArray(65536)
    var total=0L
    while(true) {
        active()
        val n=input.read(buffer)
        if(n<0) break
        require(n>0)
        total+=n
        require(total<=limit)
        out.write(buffer,0,n)
    }
    require(total>0)
    return total
}

@Composable private fun Converter(mode:Mode,close:()->Unit) {
    val context=LocalContext.current
    val resolver=context.contentResolver
    val scope=rememberCoroutineScope()
    val raster=mode==Mode.IMAGE || mode==Mode.PAGE
    var png by remember { mutableStateOf(false) }
    var quality by remember { mutableStateOf(Quality.STANDARD) }
    var edge by remember { mutableStateOf("2048") }
    var page by remember { mutableStateOf("1") }
    var job by remember { mutableStateOf<Job?>(null) }
    var status by remember { mutableIntStateOf(0) }
    var progress by remember { mutableStateOf("") }
    var sizes by remember { mutableStateOf<Pair<Long,Long>?>(null) }
    var ready by remember { mutableStateOf<File?>(null) }
    var sources by remember { mutableStateOf(emptyList<Uri>()) }
    val ext=if(!raster) "pdf" else if(png) "png" else "jpg"
    val mime=if(!raster) "application/pdf" else if(png) "image/png" else "image/jpeg"
    DisposableEffect(Unit) {
        onDispose {
            val file=ready
            val running=job
            if(running==null) file?.delete() else running.invokeOnCompletion { file?.delete() }
        }
    }
    fun runTask(action:suspend CoroutineScope.()->Unit) {
        status=0
        progress=""
        job=scope.launch {
            try { withContext(Dispatchers.IO,action) }
            catch(e:CancellationException){ status=R.string.cv_cancelled; throw e }
            catch(e:Exception){ status=R.string.cv_fail }
            finally { job=null }
        }
    }
    val save=rememberLauncherForActivityResult(CreateDocument(mime)){ uri ->
        val file=ready
        if(uri!=null && file!=null) runTask {
            require(uri !in sources)
            saveDocument(context,uri,file)
            status=R.string.cv_done
        }
    }
    val pick=rememberLauncherForActivityResult(OpenMultipleDocuments()){ uris ->
        if(uris.isNotEmpty()) runTask {
            sizes=null
            require(uris.size<=20 && (mode==Mode.PDF || uris.size==1))
            sources=uris
            val dir=java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(),"convert-").toFile()
            val result=File(context.cacheDir,"converted-"+java.util.UUID.randomUUID()+"."+ext)
            try {
                var total=0L
                val files=uris.mapIndexed { i,uri ->
                    progress="${i+1} / ${uris.size}"
                    File(dir,i.toString()).also { f ->
                        val type=readMedia(resolver,uri,f,33554432L-total)
                        require((type==PDF_TYPE)==(mode==Mode.OPT || mode==Mode.PAGE))
                        total+=f.length()
                    }
                }
                val first=files.first()
                val active:()->Unit={ensureActive()}
                progress=""
                when(mode) {
                    Mode.PDF -> createPdf(result,files,PdfOptions(quality=quality),::decode,active){
                        progress="$it / ${files.size}"
                    }
                    Mode.OPT -> {
                        val bytes=if(quality!=Quality.HIGH) {
                            val limit=if(quality==Quality.SMALL) 1000000L else 2000000L
                            ReadingSession(first).use { pdf ->
                                for((width,jpeg) in listOf(1500 to 88,1100 to 75,850 to 60,600 to 45,420 to 35)) {
                                    active()
                                    if(result.exists()) check(result.delete())
                                    rasterPdf(result,pdf.count,jpeg) { index ->
                                        active()
                                        progress="${index+1} / ${pdf.count}"
                                        pdf.image(index,width).copy(android.graphics.Bitmap.Config.ARGB_8888,false)
                                    }
                                    if(result.length()<limit) break
                                }
                            }
                            require(result.length()<limit)
                            result.length()
                        } else optimizePdf(context,first,result){ i,n -> active(); progress="$i / $n" }
                        if(bytes>=total) {
                            sizes=total to bytes
                            status=R.string.cv_same
                            return@runTask
                        }
                        ReadingSession(result).use { pdf ->
                            repeat(pdf.count){ active(); pdf.image(it,64) }
                        }
                    }
                    else -> convertImage(first,result,if(mode==Mode.PAGE) page.toInt() else null,
                        png,quality,edge.toInt(),active)
                }
                active()
                sizes=total to result.length()
                ready=result
            } finally {
                dir.deleteRecursively()
                if(ready!=result) result.delete()
            }
        }
    }
    fun dismiss(){ if(job==null) close() else job?.cancel() }
    Dialog(::dismiss) {
        AraGlassSurface(shape=MaterialTheme.shapes.large) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Text(stringResource(mode.title),style=MaterialTheme.typography.titleLarge)
                if(mode==Mode.OPT) {
                    PdfChoice(stringResource(R.string.size_presets).split('|'),quality.ordinal){
                        quality=Quality.values()[it]
                    }
                    Text(stringResource(if(quality==Quality.HIGH) R.string.cv_lossless else R.string.flatten_notice))
                }
                if(job==null && ready==null) {
                    if(mode!=Mode.OPT) {
                        Text(stringResource(R.string.cv_quality))
                        PdfChoice(stringResource(R.string.cv_presets).split('|'),quality.ordinal){
                            quality=Quality.values()[it]
                            edge=quality.edge.toString()
                        }
                    }
                    if(raster) {
                        PdfChoice(listOf("JPEG","PNG"),if(png) 1 else 0){png=it==1}
                        OutlinedTextField(edge,{edge=it.take(4)},label={Text(stringResource(R.string.cv_edge))},singleLine=true)
                    }
                    if(mode==Mode.PAGE) OutlinedTextField(page,{page=it.take(5)},
                        label={Text(stringResource(R.string.cv_number))},singleLine=true)
                    Text(stringResource(if(mode==Mode.PDF) R.string.cv_many else R.string.cv_one))
                    Button({
                        try { pick.launch(arrayOf(if(mode==Mode.PAGE || mode==Mode.OPT) "application/pdf" else "image/*")) }
                        catch(_:Exception){ status=R.string.cv_fail }
                    },
                        enabled=(!raster || (edge.toIntOrNull() ?: 0) in 1..3200) &&
                            (mode!=Mode.PAGE || (page.toIntOrNull() ?: 0)>0)){
                        Text(stringResource(R.string.cv_pick))
                    }
                }
                if(job!=null){ LinearProgressIndicator(); Text(progress) }
                sizes?.let { Text(stringResource(R.string.cv_sizes,it.first,it.second)) }
                if(status!=0) Text(stringResource(status))
                if(ready!=null && job==null) Button({try { save.launch("AraVision.$ext") } catch(_:Exception){ status=R.string.cv_fail }}) {
                    Text(stringResource(R.string.cv_save))
                }
                if(ready!=null && job==null && !png) TextButton({
                    val source=requireNotNull(ready)
                    runTask {
                        val copy=File(exportDir(context),"${java.util.UUID.randomUUID()}.$ext")
                        source.copyTo(copy)
                        withContext(Dispatchers.Main) { context.sendExports(listOf(copy),mime) }
                    }
                }) { Text(stringResource(R.string.share)) }
                TextButton(::dismiss){Text(stringResource(if(job==null) R.string.close else R.string.pdf_cancel))}
            }
        }
    }
}
