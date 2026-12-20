package ai.tahadeab.aravision

import ai.tahadeab.aravision.workspaceString as stringResource
import ai.tahadeab.aravision.feature.scanner.readMedia
import ai.tahadeab.aravision.feature.scanner.PDF_TYPE

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import kotlinx.coroutines.*
import java.io.File

internal fun pageIndex(text:String,count:Int)=text.toIntOrNull()?.takeIf { it in 1..count }?.minus(1)

internal class ReadingSession(file:File,lowRam:Boolean=false):java.io.Closeable {
    private val renderer=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY).let {
        try { PdfRenderer(it) } catch(e:Throwable){ it.close(); throw e }
    }
    val count=renderer.pageCount
    init { if(count<=0){ renderer.close(); error("Empty PDF") } }
    private fun bitmapCache(bytes:Int)=object:LruCache<Pair<Int,Int>,Bitmap>(bytes){
        override fun sizeOf(key:Pair<Int,Int>,value:Bitmap)=value.allocationByteCount
    }
    private val slice=if(lowRam) 512*1024 else 1024*1024
    private val thumbs=bitmapCache(slice)
    private val pages=bitmapCache(15*slice)
    @Synchronized internal fun cachedBytes()=thumbs.size()+pages.size()
    @Synchronized fun image(index:Int,width:Int,checkActive:()->Unit={}):Bitmap {
        checkActive()
        val cache=if(width<=160) thumbs else pages
        require(index in 0 until count)
        val key=index to width
        cache.get(key)?.let { return it }
        return renderer.openPage(index).use { page ->
            require(page.width>0 && page.height>0)
            val scale=minOf(width.toDouble()/page.width,4096.0/page.height,
                kotlin.math.sqrt(2500000.0/page.width/page.height))
            val bitmap=Bitmap.createBitmap((page.width*scale).toInt().coerceAtLeast(1),
                (page.height*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(android.graphics.Color.WHITE)
            try {
                page.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                checkActive()
            } catch(e:Throwable){
                bitmap.recycle()
                throw e
            }
            cache.put(key,bitmap)
            bitmap
        }
    }
    @Synchronized override fun close(){ thumbs.evictAll(); pages.evictAll(); renderer.close() }
}

@Composable internal fun rememberPdfPicker(edit:Boolean=false):()->Unit {
    val ctx=LocalContext.current
    var uri by rememberSaveable { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    val picker=rememberLauncherForActivityResult(OpenDocument()){ uri=it?.toString() }
    if(failed) Text(stringResource(R.string.unavailable))
    uri?.let { source ->
        var copy by remember(source){mutableStateOf<File?>(null)}
        val name="document.pdf"
        LaunchedEffect(source){
            try {
                val u=android.net.Uri.parse(source)
                val resolver=ctx.contentResolver
                val result=withContext(Dispatchers.IO){
                    val target=File.createTempFile("reader-", ".pdf",ctx.cacheDir)
                    try {
                        require(readMedia(resolver,u,target)==PDF_TYPE)
                        ReadingSession(target).use { require(it.count<=500) }
                        target
                    } catch(e:Exception){target.delete(); throw e}
                }
                copy=result
            } catch(e:CancellationException){throw e}
            catch(_:Exception){failed=true;uri=null}
        }
        copy?.let {
            DisposableEffect(it) { onDispose { it.delete() } }
            PdfReader(it,name,source,edit){uri=null}
        } ?: Dialog({uri=null}){
            CircularProgressIndicator()
        }
    }
    return { try { picker.launch(arrayOf("application/pdf")) } catch(_:Exception){failed=true} }
}

@Composable internal fun PdfReader(file:File,name:String,id:String,edit:Boolean=false,exit:()->Unit){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var session by remember(file){ mutableStateOf<ReadingSession?>(null) }
    var error by remember(file){ mutableIntStateOf(0) }
    var status by remember { mutableIntStateOf(0) }
    LaunchedEffect(file){
        withContext(Dispatchers.IO){
            try {
                ReadingSession(file,ctx.getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice==true).use {
                    session=it
                    awaitCancellation()
                }
            } catch(e:CancellationException){ throw e }
            catch(_:SecurityException){ error=R.string.read_locked }
            catch(_:Exception){ error=R.string.read_bad }
            catch(_:OutOfMemoryError){ error=R.string.unavailable }
        }
    }
    val save=rememberLauncherForActivityResult(CreateDocument("application/pdf")){ dest ->
        if(dest!=null) scope.launch {
            try {
                withContext(Dispatchers.IO){
                    require(dest.toString()!=id)
                    saveDocument(ctx,dest,file)
                }
                status=R.string.saved
            } catch(_:Exception){status=R.string.unavailable}
        }
    }
    Dialog(exit,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize()){
            Column(Modifier.safeDrawingPadding().padding(8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                AraGlassSurface {
                    Row(verticalAlignment=Alignment.CenterVertically){
                        TextButton(exit){Text(stringResource(R.string.close))}
                        Text(name,Modifier.weight(1f),maxLines=1)
                        TextButton({try {save.launch(name)}catch(_:Exception){status=R.string.unavailable}}){Text(stringResource(R.string.save))}
                        TextButton({
                            try {
                                scope.launch {
                                    try {
                                        val copy=withContext(Dispatchers.IO) {
                                            val output=File.createTempFile("shared-", ".pdf",exportDir(ctx))
                                            try {
                                                file.inputStream().use { src ->
                                                    output.outputStream().use { dst ->
                                                        check(transferBytes(src,dst,268435456L){ensureActive()}==file.length())
                                                    }
                                                }
                                                output
                                            } catch(e:Throwable){ output.delete(); throw e }
                                        }
                                        ctx.sendExports(listOf(copy),PDF_TYPE)
                                    } catch(e:CancellationException){ throw e }
                                    catch(_:Exception){status=R.string.unavailable}
                                }
                            } catch(_:Exception){status=R.string.unavailable}
                        }){Text(stringResource(R.string.share))}
                    }
                }
                if(status!=0) Text(stringResource(status))
                val pdf=session
                when {
                    error!=0 -> Text(stringResource(error))
                    pdf==null -> CircularProgressIndicator()
                    else -> ReadingPages(pdf,id,name,file,edit)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun ColumnScope.ReadingPages(pdf:ReadingSession,id:String,name:String,file:File,edit:Boolean){
    val bytes=file.length()
    var editing by remember { mutableStateOf(edit) }
    val ctx=LocalContext.current
    val prefs=remember {ctx.getSharedPreferences("pdf-pages",0)}
    val list=rememberLazyListState(prefs.getInt(id,0).coerceIn(0,pdf.count-1))
    val scope=rememberCoroutineScope()
    var fit by rememberSaveable { mutableStateOf(false) }
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var thumbs by rememberSaveable { mutableStateOf(false) }
    var jumping by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    val current by remember { derivedStateOf { list.firstVisibleItemIndex.coerceAtMost(pdf.count-1) } }
    if(editing) PdfEditor(pdf,file,current,id){editing=false}
    LaunchedEffect(current){prefs.edit().putInt(id,current).apply()}
    fun go(i:Int){scope.launch {list.scrollToItem(i)}}
    if(jumping){
        var number by remember {mutableStateOf("")}
        val index=pageIndex(number,pdf.count)
        AlertDialog({jumping=false},title={Text(stringResource(R.string.read_jump))},
            text={OutlinedTextField(number,{number=it.take(10)},singleLine=true,isError=number.isNotEmpty() && index==null)},
            confirmButton={TextButton({index?.let {go(it)};jumping=false},enabled=index!=null){Text(stringResource(R.string.read_jump))}})
    }
    if(info) AlertDialog({info=false},title={Text(stringResource(R.string.read_info))},
        text={Text("$name\nPDF · "+android.text.format.Formatter.formatFileSize(ctx,bytes)+"\n"+stringResource(R.string.read_pages)+" · "+pdf.count)},
        confirmButton={TextButton({info=false}){Text(stringResource(R.string.close))}})
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr){
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).background(MaterialTheme.colorScheme.surfaceVariant)){
            val w=maxWidth
            val h=maxHeight
            val pan=rememberScrollState()
            val transform=rememberTransformableState { factor,_,_ -> zoom=(zoom*factor).coerceIn(1f,4f) }
            LazyColumn(Modifier.fillMaxSize().transformable(transform,canPan={false}).horizontalScroll(pan)
                .requiredWidth(w*zoom),state=list,verticalArrangement=Arrangement.spacedBy(8.dp)){
                items(pdf.count){ i ->
                    val width=with(LocalDensity.current){w.roundToPx().coerceIn(1,1800)}
                    PdfTile(pdf,i,width,if(fit) Modifier.fillMaxWidth().height(h*zoom) else Modifier.fillMaxWidth(),fit=fit)
                }
                item { Spacer(Modifier.height(h)) }
            }
        }
        if(thumbs) LazyRow(state=rememberLazyListState(current),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            items(pdf.count){ i ->
                Column(Modifier.width(72.dp).clickable {go(i)},horizontalAlignment=Alignment.CenterHorizontally){
                    PdfTile(pdf,i,144,Modifier.size(72.dp,80.dp),true)
                    Text((i+1).toString())
                }
            }
        }
    }
    AraGlassSurface {
        Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically){
            TextButton({editing=true}){Text(stringResource(R.string.annotate))}
            TextButton({jumping=true}){Text("${current+1} / ${pdf.count}")}
            TextButton({thumbs=!thumbs}){Text(stringResource(R.string.read_pages))}
            TextButton({fit=!fit;zoom=1f;go(current)}){Text(stringResource(if(fit) R.string.read_width else R.string.read_page))}
            TextButton({zoom=(zoom-0.5f).coerceAtLeast(1f)}){Text("−")}
            TextButton({zoom=(zoom+0.5f).coerceAtMost(4f)}){Text("+")}
            TextButton({info=true}){Text(stringResource(R.string.read_info))}
        }
    }
}

@Composable internal fun PdfTile(pdf:ReadingSession,i:Int,width:Int,modifier:Modifier,thumb:Boolean=false,fit:Boolean=false){
    var failed by remember(pdf,i,width){mutableStateOf(false)}
    val bitmap by produceState<Bitmap?>(null,pdf,i,width){
        try {value=withContext(Dispatchers.IO){pdf.image(i,width){ensureActive()}}}
        catch(e:CancellationException){throw e}
        catch(_:Exception){failed=true}
        catch(_:OutOfMemoryError){failed=true}
    }
    val image=bitmap
    if(image==null) Box(modifier.height(if(thumb) 80.dp else 360.dp),contentAlignment=Alignment.Center){
        if(failed) Text(stringResource(R.string.read_bad)) else CircularProgressIndicator()
    } else Image(image.asImageBitmap(),(i+1).toString(),
        (if(thumb || fit) modifier else modifier.aspectRatio(image.width.toFloat()/image.height)).testTag(if(thumb) "pdf-thumb-$i" else "pdf-page-$i"))
}
