package ai.tahadeab.aravision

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

@Composable internal fun PdfEditor(pdf:ReadingSession,file:File,start:Int,exit:()->Unit){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    val rtl=LocalLayoutDirection.current==LayoutDirection.Rtl
    fun tr(en:String,ar:String)=if(rtl) ar else en
    val labels=tr("Move|Pan|Pen|Highlight|Rectangle|Oval|Signature|Text|Watermark|Image watermark|Page numbers",
        "تحريك|تنقل|قلم|تظليل|مستطيل|بيضاوي|توقيع|نص|علامة مائية|علامة بصورة|ترقيم الصفحات").split('|')
    val history=remember { MarkHistory() }
    val marks=history.marks
    var page by remember { mutableIntStateOf(start) }
    var tool by remember { mutableStateOf(Tool.Pen) }
    var selected by remember { mutableIntStateOf(-1) }
    var zoom by remember(page){ mutableFloatStateOf(1f) }
    var pan by remember(page){ mutableStateOf(Offset.Zero) }
    var draft by remember(page,tool){ mutableStateOf<Mark?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var images by remember { mutableIntStateOf(0) }
    val maxed=marks.size>=120 || marks.sumOf {it.points.size}>=30000
    fun close(){ if(!busy) { if(marks.isEmpty()) exit() else discard=true } }
    fun insert(mark:Mark){
        if(maxed) return
        history.apply(marks+mark)
        selected=marks.size
        tool=Tool.Move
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
            catch(_:Exception){ message=tr("Unavailable. Check file type, size and permissions.","تعذر التنفيذ. تحقق من نوع الملف وحجمه والصلاحيات.") }
            catch(_:OutOfMemoryError){ message=tr("Insufficient memory","الذاكرة غير كافية") }
            finally { busy=false }
        }
    }
    val image=rememberLauncherForActivityResult(OpenDocument()){ uri ->
        if(uri!=null) work {
            val bitmap=withContext(Dispatchers.IO){
                val tmp=File.createTempFile("stamp",null,ctx.cacheDir)
                try {
                    requireNotNull(ctx.contentResolver.openInputStream(uri)).use { src ->
                        tmp.outputStream().use { out ->
                            val buffer=ByteArray(16384)
                            var total=0
                            while(true){
                                val n=src.read(buffer)
                                if(n<0) break
                                total+=n
                                require(total<=8388608)
                                out.write(buffer,0,n)
                            }
                        }
                    }
                    decode(tmp,768)
                } finally { tmp.delete() }
            }
            images++
            insert(Mark(page,Tool.Image,listOf(Offset(.2f,.3f),Offset(.8f,.7f)),image=bitmap))
        }
    }
    val save=rememberLauncherForActivityResult(CreateDocument("application/pdf")){ uri ->
        if(uri!=null) work {
            withContext(Dispatchers.IO){
                val tmp=File(ctx.cacheDir,"edited-"+UUID.randomUUID()+".pdf")
                try {
                    val job=currentCoroutineContext()
                    annotatePdf(ctx,file,tmp){ i,aspect -> job.ensureActive(); overlay(marks,i,aspect) }
                    job.ensureActive()
                    requireNotNull(ctx.contentResolver.openOutputStream(uri,"wt")).use { out ->
                        tmp.inputStream().use { check(it.copyTo(out)==tmp.length()) }
                    }
                } finally { tmp.delete() }
            }
            message=tr("Copy saved","حُفظت النسخة")
        }
    }
    Dialog(::close,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize()){
            Column(Modifier.safeDrawingPadding().padding(8.dp)){
                AraGlassSurface {
                    Row(Modifier.horizontalScroll(rememberScrollState())){
                        TextButton(::close,enabled=!busy){ Text(tr("Close","إغلاق")) }
                        Button({runCatching { save.launch("edited.pdf") }.onFailure { message=tr("No file picker","منتقي الملفات غير متاح") }},
                            enabled=!busy && marks.isNotEmpty()){Text(tr("Save copy","حفظ نسخة"))}
                        TextButton({history.undo();selected=-1},enabled=!busy){Text(tr("Undo","تراجع"))}
                        TextButton({history.redo();selected=-1},enabled=!busy){Text(tr("Redo","إعادة"))}
                    }
                }
                if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if(message.isNotEmpty()) Text(message)
                Text(if(maxed) tr("Editing limit reached","بلغت حد العناصر") else
                    tr("Visual signatures only. No digital or legal validation. Marks do not redact data.",
                    "التوقيع مرئي فقط دون تحقق رقمي أو قانوني. العلامات لا تحذف البيانات المغطاة."),
                    style=MaterialTheme.typography.labelSmall)
                val bitmap by produceState<Bitmap?>(null,page){
                    value=null
                    try { value=withContext(Dispatchers.IO){ pdf.image(page,1600) } }
                    catch(e:CancellationException){ throw e }
                    catch(_:Exception){message=tr("Cannot render page","تعذر عرض الصفحة")}
                    catch(_:OutOfMemoryError){message=tr("Insufficient memory","الذاكرة غير كافية")}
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
                                if(tool==Tool.Move) selected=marks.indexOfLast {
                                    it.visible(page) && RectF(it.bounds).apply { inset(-18.dp.toPx()/w,-18.dp.toPx()/h) }.contains(first.x,first.y)
                                }
                            },onDragCancel={draft=null},onDragEnd={
                                draft?.let { mark ->
                                    if(tool==Tool.Move) replace(mark)
                                    else if(mark.bounds.width()+mark.bounds.height()>.002f){
                                        history.apply(marks+mark)
                                        selected=marks.size
                                    }
                                }
                                draft=null
                            }){ change,amount ->
                                change.consume()
                                val p=at(change.position)
                                if(tool==Tool.Pan){
                                    pan=Offset((pan.x+amount.x).coerceIn(-kotlin.math.abs(dx),kotlin.math.abs(dx)),
                                        (pan.y+amount.y).coerceIn(-kotlin.math.abs(dy),kotlin.math.abs(dy)))
                                } else if(tool==Tool.Move){
                                    draft=marks.getOrNull(selected)?.transform(p-first)
                                } else if(!maxed && first.x in 0f..1f && first.y in 0f..1f && path.size<2048){
                                    val end=Offset(p.x.coerceIn(0f,1f),p.y.coerceIn(0f,1f))
                                    if(tool==Tool.Box || tool==Tool.Oval) path=mutableListOf(first)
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
                                if(m.visible(page) && !(tool==Tool.Move && selected==i && draft!=null)) m.paint(c,w,h,page)
                            }
                            draft?.paint(c,w,h,page)
                            val active=if(tool==Tool.Move) draft ?: marks.getOrNull(selected) else null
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
                        TextButton({replace(null)},enabled=!busy){Text(tr("Remove","حذف"))}
                        for(k in listOf(.8f,1.25f)) TextButton({replace(marks[selected].transform(factor=k))},enabled=!busy){
                            Text(if(k<1) tr("Smaller","تصغير") else tr("Larger","تكبير"))
                        }
                    }
                    TextButton({page--;selected=-1},enabled=!busy && page>0){Text(tr("Prev","السابق"))}
                    Text("${page+1} / ${pdf.count}")
                    TextButton({page++;selected=-1},enabled=!busy && page+1<pdf.count){Text(tr("Next","التالي"))}
                    TextButton({zoom-=.5f;pan=Offset.Zero},enabled=zoom>1){Text("−")}
                    Text("${(zoom*100).toInt()}%")
                    TextButton({zoom+=.5f},enabled=zoom<4){Text("+")}
                }
                AraGlassSurface {
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        Tool.values().forEach { item ->
                            FilterChip(tool==item,{
                                message=""
                                when(item){
                                    Tool.Image -> runCatching { image.launch(arrayOf("image/*")) }.onFailure { message=tr("No file picker","منتقي الملفات غير متاح") }
                                    Tool.Numbers -> insert(Mark(-1,item,listOf(Offset(.42f,.93f),Offset(.58f,.98f))))
                                    else -> {tool=item;input="";selected=-1}
                                }
                            },{Text(labels[item.ordinal])},enabled=!busy && (!maxed || item==Tool.Move || item==Tool.Pan)
                                && (item!=Tool.Image || images<3) && (item!=Tool.Numbers || marks.none {it.page==-1}))
                        }
                    }
                }
            }
        }
        if(tool==Tool.Text || tool==Tool.Watermark) AlertDialog({tool=Tool.Move},
            title={Text(labels[tool.ordinal])},
            text={OutlinedTextField(input,{input=it.replace("\n"," ").take(120)},singleLine=true)},
            confirmButton={TextButton({
                val water=tool==Tool.Watermark
                insert(Mark(page,tool,if(water) listOf(Offset(.08f,.4f),Offset(.92f,.6f))
                    else listOf(Offset(.2f,.45f),Offset(.8f,.51f)),input))
            },enabled=input.isNotBlank()){Text(tr("Add","إضافة"))}})
        if(discard) AlertDialog({discard=false},title={Text(tr("Close and discard editor changes?","إغلاق وتجاهل تعديلات المحرر؟"))},
            confirmButton={TextButton(exit){Text(tr("Close","إغلاق"))}},
            dismissButton={TextButton({discard=false}){Text(tr("Cancel","إلغاء"))}})
    }
}
