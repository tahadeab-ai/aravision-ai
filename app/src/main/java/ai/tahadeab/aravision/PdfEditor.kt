package ai.tahadeab.aravision

import ai.tahadeab.aravision.feature.scanner.readMedia
import ai.tahadeab.aravision.feature.scanner.PDF_TYPE

import ai.tahadeab.aravision.core.pdf.annotatePdf
import ai.tahadeab.aravision.feature.scanner.decode
import android.graphics.Bitmap
import android.graphics.RectF
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*

@Composable internal fun PdfEditor(pdf:ReadingSession,file:File,start:Int,sourceId:String = "",exit:()->Unit){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    val labels=ctx.getString(R.string.edit_tools).split('|')
    val history=remember { MarkHistory() }
    val marks=history.marks
    var page by remember { mutableIntStateOf(start) }
    var tool by remember { mutableStateOf(MarkupTool.Pen) }
    var selected by remember { mutableIntStateOf(-1) }
    var zoom by remember(page){ mutableFloatStateOf(1f) }
    var pan by remember(page){ mutableStateOf(Offset.Zero) }
    var draft by remember(page,tool){ mutableStateOf<Mark?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var opacity by remember { mutableFloatStateOf(.38f) }
    var angle by remember { mutableFloatStateOf(0f) }
    var pad by remember { mutableStateOf(false) }
    var images by remember { mutableIntStateOf(0) }
    val maxed=marks.size>=120 || marks.sumOf {it.points.size}>=30000
    fun close(){ if(!busy) { if(marks.isEmpty()) exit() else discard=true } }
    fun insert(mark:Mark){
        if(maxed) return
        history.apply(marks+mark)
        selected=marks.size
        tool=MarkupTool.Move
    }
    fun replace(mark:Mark?){
        if(selected !in marks.indices) return
        history.apply(marks.toMutableList().apply {
            if(mark==null) removeAt(selected) else set(selected,mark)
        })
        if(mark==null) selected=-1
    }
    fun work(action:suspend ()->Unit){
        busy=true
        message=""
        scope.launch {
            try { action() }
            catch(e:CancellationException){ throw e }
            catch(_:Exception){ message=ctx.getString(R.string.edit_file_error) }
            catch(_:OutOfMemoryError){ message=ctx.getString(R.string.edit_insufficient_memory) }
            finally { busy=false }
        }
    }
    val image=rememberLauncherForActivityResult(OpenDocument()){ uri ->
        if(uri!=null) work {
            val bitmap=withContext(Dispatchers.IO){
                val tmp=File.createTempFile("stamp",null,ctx.cacheDir)
                try {
                    require(readMedia(ctx.contentResolver,uri,tmp,8388608L)!=PDF_TYPE)
                    decode(tmp,768)
                } finally { tmp.delete() }
            }
            images++
            insert(Mark(page,MarkupTool.Image,listOf(Offset(.2f,.3f),Offset(.8f,.7f)),image=bitmap))
        }
    }
    val save=rememberLauncherForActivityResult(CreateDocument("application/pdf")){ uri ->
        if(uri!=null) work {
            withContext(Dispatchers.IO){
                require(uri.toString()!=sourceId)
                val tmp=File(ctx.cacheDir,"edited-"+UUID.randomUUID()+".pdf")
                try {
                    val job=currentCoroutineContext()
                    if(marks.any { it.tool==MarkupTool.Blackout }) {
                        val boxesByPage = mutableMapOf<Int, MutableList<ai.tahadeab.aravision.core.pdf.SecureRedactor.NormalizedRect>>()
                        for (i in 0 until pdf.count) {
                            val pageBlackouts = marks.filter { it.tool == MarkupTool.Blackout && it.visible(i) }
                            if (pageBlackouts.isNotEmpty()) {
                                boxesByPage[i] = pageBlackouts.map { m ->
                                    ai.tahadeab.aravision.core.pdf.SecureRedactor.NormalizedRect(
                                        left = m.bounds.left.coerceIn(0f, 1f),
                                        top = m.bounds.top.coerceIn(0f, 1f),
                                        right = m.bounds.right.coerceIn(0f, 1f),
                                        bottom = m.bounds.bottom.coerceIn(0f, 1f),
                                    )
                                }.toMutableList()
                            }
                        }
                        val nonBlackout = marks.filter { it.tool != MarkupTool.Blackout }
                        val annotated = if (nonBlackout.isNotEmpty()) {
                            File(ctx.cacheDir, "pre-redact-"+UUID.randomUUID()+".pdf").also { pre ->
                                annotatePdf(ctx, file, pre) { i, aspect -> job.ensureActive(); overlay(nonBlackout, i, aspect) }
                            }
                        } else file
                        try {
                            ai.tahadeab.aravision.core.pdf.SecureRedactor.redactPages(annotated, tmp, boxesByPage)
                        } finally {
                            if (annotated !== file) annotated.delete()
                        }
                    } else annotatePdf(ctx,file,tmp){ i,aspect -> job.ensureActive(); overlay(marks,i,aspect) }
                    job.ensureActive()
                    saveDocument(ctx,uri,tmp)
                } finally { tmp.delete() }
            }
            message=ctx.getString(R.string.edit_copy_saved)
        }
    }
    Dialog(::close,properties=DialogProperties(usePlatformDefaultWidth=false)){
        GlassWorkspace {
            Column(Modifier.safeDrawingPadding().padding(8.dp)){
                AraGlassSurface {
                    Row(Modifier.horizontalScroll(rememberScrollState())){
                        TextButton(::close,enabled=!busy){ Text(ctx.getString(R.string.edit_close)) }
                        Button({runCatching { save.launch("edited.pdf") }.onFailure { message=ctx.getString(R.string.edit_no_file_picker) }},
                            enabled=!busy && marks.isNotEmpty()){Text(ctx.getString(R.string.edit_save_copy))}
                        TextButton({history.undo();selected=-1},enabled=!busy){Text(ctx.getString(R.string.edit_undo))}
                        TextButton({history.redo();selected=-1},enabled=!busy){Text(ctx.getString(R.string.edit_redo))}
                    }
                }
                if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if(message.isNotEmpty()) Text(message)
                if(tool==MarkupTool.Blackout || marks.any { it.tool==MarkupTool.Blackout }) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    ) {
                        Text(
                            ctx.getString(R.string.secure_redact_badge),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
                Text(if(maxed) ctx.getString(R.string.edit_editing_limit_reached) else
                    ctx.getString(R.string.edit_safety),
                    style=MaterialTheme.typography.labelSmall)
                val bitmap by produceState<Bitmap?>(null,page){
                    value=null
                    try { value=withContext(Dispatchers.IO){ pdf.image(page,1600) } }
                    catch(e:CancellationException){ throw e }
                    catch(_:Exception){message=ctx.getString(R.string.edit_cannot_render_page)}
                    catch(_:OutOfMemoryError){message=ctx.getString(R.string.edit_insufficient_memory)}
                }
                val bmp=bitmap
                Box(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)){
                    if(bmp!=null) Canvas(Modifier.fillMaxSize().testTag("editor-page")
                        .pointerInput(page,tool,zoom,marks,busy,bmp){
                            if(busy) return@pointerInput
                            val scale=minOf(size.width.toFloat()/bmp.width,size.height.toFloat()/bmp.height)*zoom
                            val w=bmp.width*scale
                            val h=bmp.height*scale
                            val dx=(size.width-w)/2
                            val dy=(size.height-h)/2
                            fun at(p:Offset)=pointAt(p,Offset(dx,dy)+pan,w,h)
                            var first=Offset.Zero
                            var path=mutableListOf<Offset>()
                            detectDragGestures(onDragStart={ pos ->
                                first=at(pos)
                                path=mutableListOf(first)
                                if(tool==MarkupTool.Move) selected=marks.indexOfLast {
                                    it.visible(page) && RectF(it.bounds).apply { inset(-18.dp.toPx()/w,-18.dp.toPx()/h) }.contains(first.x,first.y)
                                }
                            },onDragCancel={draft=null},onDragEnd={
                                draft?.let { mark ->
                                    if(tool==MarkupTool.Move) replace(mark)
                                    else if(mark.bounds.width()+mark.bounds.height()>.002f){
                                        history.apply(marks+mark)
                                        selected=marks.size
                                    }
                                }
                                draft=null
                            }){ change,amount ->
                                change.consume()
                                val p=at(change.position)
                                if(tool==MarkupTool.Pan){
                                    pan=Offset((pan.x+amount.x).coerceIn(-kotlin.math.abs(dx),kotlin.math.abs(dx)),
                                        (pan.y+amount.y).coerceIn(-kotlin.math.abs(dy),kotlin.math.abs(dy)))
                                } else if(tool==MarkupTool.Move){
                                    draft=marks.getOrNull(selected)?.transform(p-first)
                                } else if(!maxed && first.x in 0f..1f && first.y in 0f..1f && path.size<2048){
                                    val end=Offset(p.x.coerceIn(0f,1f),p.y.coerceIn(0f,1f))
                                    if(tool==MarkupTool.Box || tool==MarkupTool.Oval || tool==MarkupTool.Blackout) path=mutableListOf(first)
                                    path.add(end)
                                    draft=Mark(page,tool,path.toList())
                                }
                            }
                        }){
                        val scale=minOf(size.width/bmp.width,size.height/bmp.height)*zoom
                        val w=bmp.width*scale
                        val h=bmp.height*scale
                        drawIntoCanvas { canvas ->
                            val c=canvas.nativeCanvas
                            c.save()
                            c.translate((size.width-w)/2+pan.x,(size.height-h)/2+pan.y)
                            c.clipRect(0f,0f,w,h)
                            c.drawBitmap(bmp,null,RectF(0f,0f,w,h),null)
                            marks.forEachIndexed { i,m ->
                                if(m.visible(page) && !(tool==MarkupTool.Move && selected==i && draft!=null)) m.paint(c,w,h,page)
                            }
                            draft?.paint(c,w,h,page)
                            val active=if(tool==MarkupTool.Move) draft ?: marks.getOrNull(selected) else null
                            active?.bounds?.let { b ->
                                c.drawRect(b.left*w,b.top*h,b.right*w,b.bottom*h,android.graphics.Paint().apply {
                                    style=android.graphics.Paint.Style.STROKE
                                    color=0xff408aff.toInt()
                                    strokeWidth=2f
                                })
                            }
                            c.restore()
                        }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                    if(selected in marks.indices){
                        TextButton({replace(null)},enabled=!busy){Text(ctx.getString(R.string.edit_remove))}
                        for(k in listOf(.8f,1.25f)) TextButton({replace(marks[selected].transform(factor=k))},enabled=!busy){
                            Text(if(k<1) ctx.getString(R.string.edit_smaller) else ctx.getString(R.string.edit_larger))
                        }
                    }
                    TextButton({page--;selected=-1},enabled=!busy && page>0){Text(ctx.getString(R.string.edit_prev))}
                    Text("${page+1} / ${pdf.count}")
                    TextButton({page++;selected=-1},enabled=!busy && page+1<pdf.count){Text(ctx.getString(R.string.edit_next))}
                    TextButton({zoom-=.5f;pan=Offset.Zero},enabled=zoom>1){Text("−")}
                    Text("${(zoom*100).toInt()}%")
                    TextButton({zoom+=.5f},enabled=zoom<4){Text("+")}
                }
                AraGlassSurface {
                    var menu by remember { mutableStateOf(false) }
                    fun enabled(item: MarkupTool) = !busy && (!maxed || item==MarkupTool.Move || item==MarkupTool.Pan) &&
                        (item!=MarkupTool.Image || images<3) && (item!=MarkupTool.Numbers || marks.none { it.page==-1 })
                    fun choose(item: MarkupTool) {
                        menu = false
                        message = ""
                        when (item) {
                            MarkupTool.Signature -> pad=true
                            MarkupTool.Image -> runCatching { image.launch(arrayOf("image/*")) }
                                .onFailure { message=ctx.getString(R.string.edit_no_file_picker) }
                            MarkupTool.Numbers -> insert(Mark(-1,item,listOf(Offset(.42f,.93f),Offset(.58f,.98f))))
                            else -> { tool=item; input=""; selected=-1 }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal=Ara.sm),
                        verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                        val quick = listOf(MarkupTool.Move, MarkupTool.Pan, MarkupTool.Pen)
                        quick.forEach { item ->
                            val label = labels[item.ordinal]
                            val modifier = Modifier.weight(1f).heightIn(min=Ara.target)
                            if (tool == item) FilledTonalButton({choose(item)},modifier,enabled=enabled(item),
                                contentPadding=PaddingValues(Ara.xs)) { Text(label) }
                            else TextButton({choose(item)},modifier,enabled=enabled(item),
                                contentPadding=PaddingValues(Ara.xs)) { Text(label) }
                        }
                        Box(Modifier.weight(1.5f)) {
                            TextButton({ menu=true },Modifier.fillMaxWidth(),enabled=!busy,
                                contentPadding=PaddingValues(Ara.xs)) {
                                Text(if (tool in quick) ctx.getString(R.string.home_more) else labels[tool.ordinal],
                                    maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            }
                            DropdownMenu(menu,{menu=false}) {
                                MarkupTool.values().filterNot { it in quick }.forEach { item ->
                                    DropdownMenuItem(text={ Text(labels[item.ordinal]) },enabled=enabled(item),
                                        onClick={choose(item)})
                                }
                            }
                        }
                    }
                }
            }
        }
        if(pad) SignaturePad({pad=false}) { strokes ->
            if(marks.size<120 && marks.sumOf { it.points.size }+strokes.sumOf { it.size }<=30000) {
                val points=strokes.flatten().map { Offset(.25f+it.x*.5f,.4f+it.y*.2f) }
                val breaks=strokes.runningFold(0) { n,stroke -> n+stroke.size }.dropLast(1).toSet()
                insert(Mark(page,MarkupTool.Signature,points,strokeStarts=breaks))
                pad=false
            } else { pad=false; message=ctx.getString(R.string.edit_insufficient_memory) }
        }
        if(tool==MarkupTool.Text || tool==MarkupTool.Watermark) AlertDialog({tool=MarkupTool.Move},
            title={Text(labels[tool.ordinal])},
            text={Column {
                OutlinedTextField(input,{input=it.replace("\n"," ").take(120)},singleLine=true)
                if(tool==MarkupTool.Watermark) {
                    Text(ctx.getString(R.string.water_opacity,(opacity*100).toInt()))
                    Slider(opacity,{opacity=it},valueRange=.05f..1f)
                    Text(ctx.getString(R.string.water_angle,angle.toInt()))
                    Slider(angle,{angle=it},valueRange=-90f..90f)
                }
            }},
            confirmButton={TextButton({
                val water=tool==MarkupTool.Watermark
                insert(Mark(page,tool,if(water) listOf(Offset(.08f,.4f),Offset(.92f,.6f))
                    else listOf(Offset(.2f,.45f),Offset(.8f,.51f)),input,opacity=opacity,angle=angle))
            },enabled=input.isNotBlank()){Text(ctx.getString(R.string.edit_add))}})
        if(discard) AlertDialog({discard=false},title={Text(ctx.getString(R.string.edit_discard))},
            confirmButton={TextButton(exit){Text(ctx.getString(R.string.edit_close))}},
            dismissButton={TextButton({discard=false}){Text(ctx.getString(R.string.edit_cancel))}})
    }
}

@Composable private fun SignaturePad(close:()->Unit,add:(List<List<Offset>>)->Unit) {
    val ctx=LocalContext.current
    val file=remember { android.util.AtomicFile(File(ctx.noBackupFilesDir,"signature-v1")) }
    var saved by remember { mutableStateOf(file.baseFile.exists()) }
    var failed by remember { mutableStateOf(false) }
    var keep by remember { mutableStateOf(false) }
    var strokes by remember { mutableStateOf<List<List<Offset>>>(emptyList()) }
    var current by remember { mutableStateOf<List<Offset>>(emptyList()) }
    LaunchedEffect(Unit) {
        if(saved) try {
            strokes=withContext(Dispatchers.IO) {
                java.io.DataInputStream(file.openRead()).use { stream ->
                    List(stream.readInt().also { require(it in 1..32) }) {
                        List(stream.readInt().also { require(it in 2..800) }) {
                            Offset(stream.readFloat(),stream.readFloat())
                        }
                    }
                }
            }
        } catch(_:java.io.IOException) { failed=true }
          catch(_:IllegalArgumentException) { failed=true }
    }
    AlertDialog(onDismissRequest=close,title={Text(ctx.getString(R.string.studio_sign))},
        text={ Column(Modifier.verticalScroll(rememberScrollState())) {
            Canvas(Modifier.fillMaxWidth().height(150.dp).background(androidx.compose.ui.graphics.Color.White)
                .pointerInput(Unit) {
                    fun relative(p:Offset)=Offset((p.x/size.width).coerceIn(0f,1f),(p.y/size.height).coerceIn(0f,1f))
                    detectDragGestures(onDragStart={current=listOf(relative(it))},
                        onDragCancel={current=emptyList()},
                        onDragEnd={
                            if(current.size>1 && strokes.size<32) strokes=strokes+listOf(current)
                            current=emptyList()
                        }) { change,_ ->
                            change.consume()
                            if(current.size<800) current=current+relative(change.position)
                        }
                }) {
                drawIntoCanvas { canvas ->
                    (strokes+listOf(current)).filter { it.size>1 }.forEach {
                        Mark(0,MarkupTool.Signature,it).paint(canvas.nativeCanvas,size.width,size.height,0)
                    }
                }
            }
            TextButton({strokes=emptyList()}) { Text(ctx.getString(R.string.pad_clear)) }
            Row { Checkbox(keep,{keep=it}); Text(ctx.getString(R.string.pad_save)) }
            if(saved) TextButton({file.delete();saved=file.baseFile.exists();failed=saved;strokes=emptyList()}) {
                Text(ctx.getString(R.string.pad_forget))
            }
            if(failed) Text(ctx.getString(R.string.edit_file_error))
        } },
        confirmButton={TextButton({
            try {
                if(keep) {
                    val out=file.startWrite()
                    try {
                        val stream=java.io.DataOutputStream(out.buffered())
                        stream.writeInt(strokes.size)
                        strokes.forEach { line ->
                            stream.writeInt(line.size)
                            line.forEach { stream.writeFloat(it.x);stream.writeFloat(it.y) }
                        }
                        stream.flush()
                        file.finishWrite(out)
                    } catch(e:java.io.IOException) { file.failWrite(out);throw e }
                }
                add(strokes)
            } catch(_:java.io.IOException) { failed=true }
        },enabled=strokes.isNotEmpty()) { Text(ctx.getString(R.string.edit_add)) }},
        dismissButton={TextButton(close){Text(ctx.getString(R.string.edit_cancel))}})
}
