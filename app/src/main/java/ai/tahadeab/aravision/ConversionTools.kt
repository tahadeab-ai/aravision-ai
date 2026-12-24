package ai.tahadeab.aravision

import ai.tahadeab.aravision.workspaceString as stringResource
import ai.tahadeab.aravision.feature.scanner.readMedia
import ai.tahadeab.aravision.feature.scanner.PDF_TYPE

import ai.tahadeab.aravision.core.pdf.*
import ai.tahadeab.aravision.feature.scanner.decode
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

@Composable internal fun ConversionTools() {
    var mode by remember { mutableStateOf<Mode?>(null) }
    var protectMode by remember { mutableStateOf<Boolean?>(null) }
    ToolGroup(R.string.cv_title, *(Mode.values().map {
        Tool(it.title, if(it==Mode.IMAGE || it==Mode.PAGE) photoIcon else batchIcon){ mode=it }
    } + listOf(
        Tool(R.string.pdf_protect, Icons.Default.Lock){ protectMode = true },
        Tool(R.string.pdf_unlock, Icons.Default.Edit){ protectMode = false },
    )).toTypedArray())
    mode?.let { Converter(it){mode=null} }
    protectMode?.let { encrypt -> PdfSecurityDialog(encrypt) { protectMode = null } }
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
