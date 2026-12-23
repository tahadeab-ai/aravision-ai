package ai.tahadeab.aravision

import ai.tahadeab.aravision.workspaceString as stringResource
import ai.tahadeab.aravision.feature.scanner.readMedia
import ai.tahadeab.aravision.feature.scanner.PDF_TYPE

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import ai.tahadeab.aravision.core.pdf.*
import kotlinx.coroutines.*
import java.io.File

private data class InputPdf(val uri:Uri,val name:String,val file:File,val reader:ReadingSession)

@Composable internal fun rememberOrganizer():(Boolean)->Unit {
    var mode by remember { mutableStateOf<Boolean?>(null) }
    mode?.let { Organizer(it){mode=null} }
    return { mode=it }
}

@Composable private fun Organizer(merge:Boolean, exit:()->Unit) {
    val context=LocalContext.current
    val resolver=context.contentResolver
    val scope=rememberCoroutineScope()
    val inputs=remember { mutableStateListOf<InputPdf>() }
    val pages=remember { mutableStateListOf<SheetRef>() }
    var selection by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    var message by remember { mutableIntStateOf(0) }
    var pending by remember { mutableStateOf<List<List<SheetRef>>>(emptyList()) }
    var part by remember { mutableIntStateOf(1) }
    fun clear(){
        inputs.forEach { it.reader.close(); it.file.delete() }
        inputs.clear()
        pages.clear()
        selection=""
    }
    DisposableEffect(Unit){ onDispose { job?.cancel(); clear() } }
    fun run(block:suspend ()->Unit){
        message=0
        progress=0
        job=scope.launch(start=CoroutineStart.LAZY){
            try { block() }
            catch(e:CancellationException){ throw e }
            catch(_:Exception){message=R.string.structure_error}
            catch(_:OutOfMemoryError){message=R.string.structure_error}
            catch(_:StackOverflowError){message=R.string.structure_error}
            finally { job=null }
        }
        job?.start()
    }
    val picker=rememberLauncherForActivityResult(OpenMultipleDocuments()){ uris ->
        if(uris.isNotEmpty()) run {
            require(uris.size+inputs.size<=20 && (merge || uris.size==1))
            var bytes=inputs.sumOf { it.file.length() }
            for(uri in uris){
                val file=File.createTempFile("input-", ".pdf",context.cacheDir)
                var reader:ReadingSession?=null
                try {
                    val input=withContext(Dispatchers.IO){
                        require(uri.scheme=="content")
                        val name="PDF "+(inputs.size+1)
                        require(readMedia(resolver,uri,file,64L*1024*1024-bytes)==PDF_TYPE)
                        bytes+=file.length()
                        val count=inspectPdf(context,file)
                        val session=ReadingSession(file).also {reader=it}
                        require(count==session.count)
                        InputPdf(uri,name,file,session)
                    }
                    require(pages.size+input.reader.count<=500)
                    pages.addAll(List(input.reader.count){SheetRef(inputs.size,it)})
                    inputs.add(input)
                    progress++
                } finally {
                    if(inputs.none { it.file==file }) { reader?.close(); file.delete() }
                }
            }
        }
    }
    val save=rememberLauncherForActivityResult(CreateDocument("application/pdf")){ uri ->
        if(uri!=null && pending.isNotEmpty()) run {
            require(uri.scheme=="content" && inputs.none { it.uri==uri })
            val batch=pending.first()
            val files=inputs.map { it.file }
            withContext(Dispatchers.IO){
                val file=File(context.cacheDir,"organized-"+java.util.UUID.randomUUID()+".pdf")
                try {
                    organize(context,files,batch,file){ ensureActive(); progress=it }
                    ReadingSession(file).use { check(it.count==batch.size) }
                    ensureActive()
                    saveDocument(context,uri,file)
                } finally { file.delete() }
            }
            pending=pending.drop(1)
            part++
            message=R.string.structure_saved
        }
    }
    fun launchSave(){
        try { save.launch("AraVision-$part.pdf") } catch(_:Exception){message=R.string.structure_error}
    }
    fun export(split:Boolean){
        try {
            pending=if(split) ranges(selection,pages.size).map { pages.slice(it) } else listOf(pages.toList())
            part=1
            launchSave()
        } catch(_:IllegalArgumentException){message=R.string.range_error}
    }
    Dialog({if(job==null) exit() else job?.cancel()},properties=DialogProperties(usePlatformDefaultWidth=false)){
        GlassWorkspace {
            Column(Modifier.safeDrawingPadding().padding(12.dp)){
                Text(stringResource(if(merge) R.string.merge_docs else R.string.organize_docs),style=MaterialTheme.typography.titleLarge)
                if(message!=0) Text(stringResource(message))
                if(job!=null){
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("$progress")
                    Button({job?.cancel()}){Text(stringResource(R.string.pdf_cancel))}
                } else if(pending.isNotEmpty()){
                    Button(::launchSave){Text(stringResource(R.string.save_part,part,pending.size))}
                    TextButton({pending=emptyList()}){Text(stringResource(R.string.pdf_cancel))}
                } else {
                    LazyColumn(Modifier.weight(1f)){
                        item {
                            var expanded by remember { mutableStateOf(false) }
                            FilterChip(selected=expanded,onClick={expanded=!expanded},
                                label={Text(stringResource(R.string.structure_summary))})
                            if(expanded) Text(stringResource(R.string.structure_notice),style=MaterialTheme.typography.bodySmall)
                        }
                        if(merge) itemsIndexed(inputs){ i,input ->
                            AraGlassSurface(Modifier.fillMaxWidth(),raised=false) {
                                Row(Modifier.padding(8.dp)) {
                                    PdfTile(input.reader,0,144,Modifier.size(64.dp),true)
                                    Column(Modifier.weight(1f)) {
                                        Text(input.name)
                                        Text(stringResource(R.string.source_count,pages.count { it.source==i }))
                                    }
                                }
                            }
                            Moves(i,inputs.size){ j ->
                                val edited=pages.groupBy { inputs[it.source] }
                                inputs.add(j,inputs.removeAt(i))
                                pages.clear()
                                inputs.forEachIndexed { k,f -> pages.addAll(edited[f].orEmpty().map { it.copy(source=k) }) }
                            }
                        }
                        if(pages.isNotEmpty()) item {
                            OutlinedTextField(selection,{selection=it.take(3000)},label={Text(stringResource(R.string.range_hint))})
                            Row(Modifier.horizontalScroll(rememberScrollState())){
                                TextButton({export(true)}){Text(stringResource(R.string.split_pdf))}
                                fun select(remove:Boolean){
                                    try {
                                        val indices=ranges(selection,pages.size).flatMap { it.toList() }
                                        val result=if(remove) pages.filterIndexed { i,_ -> i !in indices } else indices.map {pages[it]}
                                        require(result.isNotEmpty())
                                        pages.clear()
                                        pages.addAll(result)
                                        selection=""
                                        message=0
                                    } catch(_:IllegalArgumentException){message=R.string.range_error}
                                }
                                TextButton({select(false)}){Text(stringResource(R.string.extract_pdf))}
                                TextButton({select(true)}){Text(stringResource(R.string.remove_pdf))}
                            }
                        }
                        itemsIndexed(pages){ i,page ->
                            val input=inputs[page.source]
                            HorizontalDivider()
                            Text("${i+1} · ${input.name} · #${page.index+1}")
                            Row {
                                key(input.file,page.index){
                                    var shift by remember(i) { mutableFloatStateOf(0f) }
                                    PdfTile(input.reader,page.index,160,Modifier.size(80.dp)
                                        .graphicsLayer { translationY=shift }
                                        .pointerInput(i,pages.size) {
                                            detectDragGesturesAfterLongPress(
                                                onDragCancel={shift=0f},
                                                onDragEnd={
                                                    val to=(i+(shift/120.dp.toPx()).roundToInt()).coerceIn(pages.indices)
                                                    shift=0f
                                                    if(i!=to) pages.add(to,pages.removeAt(i))
                                                }
                                            ) { change,delta -> change.consume(); shift+=delta.y }
                                        }.rotate(page.turn.toFloat()),true)
                                }
                                Column {
                                    Moves(i,pages.size){j -> pages.add(j,pages.removeAt(i))}
                                    Row(Modifier.horizontalScroll(rememberScrollState())){
                                        TextButton({pages[i]=page.copy(turn=(page.turn+90)%360)}){Text("↻ 90°")}
                                        TextButton({pages.add(i+1,page)},enabled=pages.size<500){Text(stringResource(R.string.duplicate_pdf))}
                                        TextButton({pages.removeAt(i)},enabled=pages.size>1){Text(stringResource(R.string.remove_pdf))}
                                    }
                                }
                            }
                        }
                    }
                    AraGlassSurface(Modifier.fillMaxWidth(),shape=Ara.sheet) {
                    Row(Modifier.horizontalScroll(rememberScrollState())){
                        if(merge || inputs.isEmpty()) Button({
                            try {picker.launch(arrayOf("application/pdf"))} catch(_:Exception){message=R.string.structure_error}
                        }){Text(stringResource(R.string.add_pdf))}
                        if(pages.isNotEmpty()){
                            Button({export(false)},enabled=!merge || inputs.size>=2){Text(stringResource(R.string.save_new,pages.size))}
                            TextButton({clear();message=0}){Text(stringResource(R.string.start_over_pdf))}
                        }
                        TextButton(exit){Text(stringResource(R.string.pdf_cancel))}
                    }
                    }
                }
            }
        }
    }
}

@Composable private fun Moves(i:Int,size:Int,move:(Int)->Unit){
    Row(Modifier.horizontalScroll(rememberScrollState())){
        TextButton({move(i-1)},enabled=i>0){Text(stringResource(R.string.earlier_pdf))}
        TextButton({move(i+1)},enabled=i+1<size){Text(stringResource(R.string.later_pdf))}
    }
}
