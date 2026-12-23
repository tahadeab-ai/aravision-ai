package ai.tahadeab.aravision

import ai.tahadeab.aravision.workspaceString as stringResource
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ai.tahadeab.aravision.core.database.*
import ai.tahadeab.aravision.feature.scanner.decode
import kotlinx.coroutines.*
import java.io.File

@Composable
internal fun Picture(path:String, limit:Int, modifier:Modifier=Modifier.fillMaxSize()) {
    var loaded by remember(path,limit){ mutableStateOf(false) }
    val image by produceState<Bitmap?>(null,path,limit) {
        value=null
        value=withContext(Dispatchers.IO) {
            try {
                val start=System.nanoTime()
                decode(File(path),limit).also {
                    if(limit<=160 && BuildConfig.DEBUG) android.util.Log.i("AraThumb",((System.nanoTime()-start)/1000000).toString())
                }
            } catch(_:Exception){ null } catch(_:OutOfMemoryError){ null }
        }
        loaded=true
    }
    Box(modifier,contentAlignment=Alignment.Center) {
        image?.let { Image(it.asImageBitmap(),null,Modifier.fillMaxSize()) }
            ?: if(loaded) Text(stringResource(R.string.unavailable),maxLines=2) else CircularProgressIndicator()
    }
}

@Composable
internal fun Updates() {
    val ctx=LocalContext.current
    val info=remember(ctx){ctx.packageManager.getPackageInfo(ctx.packageName,0)}
    Text(stringResource(R.string.product_version,stringResource(R.string.product_name),info.versionName.orEmpty(),info.versionCode),
        style=LocalTextStyle.current.copy(textDirection=androidx.compose.ui.text.style.TextDirection.Ltr))
    Text(stringResource(if(ctx.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0)
        R.string.debug_channel else R.string.release_channel))
    DirectUpdates()
}

@Composable
internal fun Viewer(dao:LibraryDao, doc:DocumentEntity, back:()->Unit) {
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var message by remember { mutableIntStateOf(0) }
    var rename by rememberSaveable(doc.id){ mutableStateOf(false) }
    var title by rememberSaveable(doc.id,doc.title){ mutableStateOf(doc.title) }
    if(rename) AlertDialog(onDismissRequest={rename=false},
        title={Text(stringResource(R.string.rename))},
        text={OutlinedTextField(title,{title=it.take(160)},singleLine=true)},
        confirmButton={TextButton(enabled=title.isNotBlank(),onClick={
            scope.launch {
                try { dao.rename(doc.id,libraryName(title)); rename=false }
                catch(_:Exception){message=R.string.error_db}
            }
        }){Text(stringResource(R.string.save))}},
        dismissButton={TextButton(onClick={rename=false}){Text(stringResource(R.string.close))}})
    val pages by produceState<List<PageEntity>?>(null,doc.id) {
        value=try { dao.pages(doc.id) } catch(_:Exception){ emptyList() }
    }
    var original by rememberSaveable(doc.id){mutableStateOf(false)}
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun export(path:String, uri:android.net.Uri?) {
        busy=true
        scope.launch {
            try {
                val share=withContext(Dispatchers.IO) {
                    val source=checkedSource(File(ctx.filesDir,"scans"),path)
                    val file=File.createTempFile("scan",".jpg",exportDir(ctx))
                    try {
                        val bitmap=decode(source,2560)
                        try {
                            file.outputStream().use {
                                check(bitmap.compress(Bitmap.CompressFormat.JPEG,ctx.getSharedPreferences("workspace",0)
                                    .getInt("quality",95).coerceIn(75,95),it))
                                it.fd.sync()
                            }
                        } finally { bitmap.recycle() }
                        if(uri!=null) saveDocument(ctx,uri,file)
                        file
                    } catch(e:Throwable){ file.delete(); throw e }
                    finally { if(uri!=null) file.delete() }
                }
                if(uri==null) ctx.sendExports(listOf(share),"image/jpeg")
                else message=R.string.saved
            } catch(e:CancellationException){throw e}
            catch(_:Exception){message=R.string.unavailable}
            catch(_:OutOfMemoryError){message=R.string.unavailable}
            finally {busy=false}
        }
    }
    val picker=rememberLauncherForActivityResult(CreateDocument("image/jpeg")) { uri ->
        if(uri!=null) pending?.let { export(it,uri) }
        pending=null
    }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                TextButton(onClick=back,modifier=Modifier.weight(1f,false)){Text(stringResource(R.string.back))}
                TextButton(onClick={title=doc.title;rename=true},modifier=Modifier.weight(1f,false)){Text(stringResource(R.string.rename))}
            }
            Text(doc.title,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                style=LocalTextStyle.current.copy(textDirection=androidx.compose.ui.text.style.TextDirection.Content))
        }
        val items=pages
        if(items==null) { LinearProgressIndicator(); return@Column }
        if(items.isEmpty()){Text(stringResource(R.string.unavailable));return@Column}
        val pdf by produceState<File?>(null,items) {
            value=withContext(Dispatchers.IO) {
                runCatching { checkedSource(File(ctx.filesDir,"scans"),items.first().originalPath)
                    .takeIf { isPdfOriginal(it) } }.getOrNull()
            }
        }
        var readOriginal by rememberSaveable(doc.id){ mutableStateOf(false) }
        if(readOriginal) pdf?.let { PdfReader(it,"document.pdf",doc.id){readOriginal=false} }
        val visible=if(original) items else items.outputSheets()
        val pager=rememberPagerState { visible.size }
        fun path(i:Int)=visible[i.coerceIn(visible.indices)].let { if(original && pdf==null) it.originalPath else it.processedPath?:it.originalPath }
        HorizontalPager(pager,Modifier.weight(1f)) { i ->
            var zoom by remember(i,original){mutableFloatStateOf(1f)}
            var pan by remember(i,original){mutableStateOf(Offset.Zero)}
            val state=rememberTransformableState { factor,delta,_ ->
                zoom=(zoom*factor).coerceIn(1f,5f)
                pan=if(zoom==1f) Offset.Zero else pan+delta
            }
            Box(Modifier.fillMaxSize().graphicsLayer { clip=true }) {
                Picture(path(i),1600,Modifier.fillMaxSize().transformable(state,canPan={zoom>1f})
                    .graphicsLayer { scaleX=zoom;scaleY=zoom
                        translationX=pan.x.coerceIn(-size.width*(zoom-1)/2,size.width*(zoom-1)/2)
                        translationY=pan.y.coerceIn(-size.height*(zoom-1)/2,size.height*(zoom-1)/2)
                    })
            }
        }
        if(message!=0) Text(stringResource(message))
        Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
            Text(stringResource(R.string.page,pager.currentPage+1,visible.size))
            if(pdf!=null) TextButton({readOriginal=true}){ Text(stringResource(R.string.original_pdf)) }
            else FilterChip(original,{original=!original},{Text(stringResource(if(original) R.string.original else R.string.output))})
            PdfExport(doc.title,visible.indices.map { path(it) },!busy)
            TextButton(enabled=!busy,onClick={try { pending=path(pager.currentPage);picker.launch("AraVision.jpg") } catch(_:Exception){pending=null;message=R.string.unavailable}}){Text(stringResource(R.string.export_image))}
            TextButton(enabled=!busy,onClick={export(path(pager.currentPage),null)}){Text(stringResource(R.string.share))}
        }
    }
}
