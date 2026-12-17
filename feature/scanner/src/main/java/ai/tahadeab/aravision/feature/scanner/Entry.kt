package ai.tahadeab.aravision.feature.scanner

import androidx.compose.ui.semantics.*
import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.compose.*
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.*
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import ai.tahadeab.aravision.core.database.LibraryDao
import ai.tahadeab.aravision.core.opencv.*
import ai.tahadeab.aravision.core.opencv.Geometry.Pt
import kotlinx.coroutines.CancellationException
import java.text.DateFormat
import java.util.Date

@Composable
fun ScannerEntry(dao:LibraryDao,defaultAuto:Boolean,initialMode:Int,openGallery:Boolean,language:()->Unit,close:()->Unit,done:()->Unit){
    val session=viewModel<Session>()
    LaunchedEffect(session){ if(!session.restored)session.restore(dao) }
    if(!session.restored) {
        if(session.failed) {
            Text(stringResource(R.string.failure))
            Button(onClick={session.restore(dao)}){Text(stringResource(R.string.retry_camera))}
        } else LinearProgressIndicator()
        TextButton(onClick=close){Text(stringResource(R.string.exit_scan))}
        return
    }
    var leaving by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    fun exit() {
        if(session.busy || session.taking)return
        if(session.count==0){session.discard();close()} else { leaving=true; session.confirm=true }
    }
    BackHandler { exit() }
    if(session.confirm) AlertDialog(onDismissRequest={session.confirm=false;leaving=false},
        title={Text(stringResource(R.string.confirm_clear))},
        confirmButton={TextButton(onClick={session.confirm=false;session.discard();if(leaving)close()}){Text(stringResource(R.string.clear))}},
        dismissButton={TextButton(onClick={session.confirm=false;leaving=false}){Text(stringResource(R.string.cancel_clear))}})
    Column(Modifier.fillMaxSize().padding(horizontal=12.dp),horizontalAlignment=Alignment.CenterHorizontally){
        if(session.failed) Text(stringResource(R.string.failure),color=MaterialTheme.colorScheme.error)
        if(session.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        val review=session.review
        if(review!=null) Editor(session,review,dao,done)
        else if(openGallery) ImportOnly(session,::exit)
        else Capture(session,defaultAuto,initialMode,language,::exit)
    }
}

@Composable
private fun SliderRow(content:@Composable RowScope.()->Unit){
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp),
        verticalAlignment=Alignment.CenterVertically,content=content)
}

@Composable
private fun ColumnScope.ImportOnly(s:Session,exit:()->Unit) {
    var launched by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val picker=rememberLauncherForActivityResult(PickMultipleVisualMedia()) { uris ->
        if(uris.isNotEmpty()) s.import(uris) else if(s.count==0) exit()
    }
    fun pick(){
        try { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
        catch(_:android.content.ActivityNotFoundException){ s.failed=true }
        catch(_:SecurityException){ s.failed=true }
    }
    LaunchedEffect(Unit) {
        if(!launched && !s.busy && s.count==0 && !s.failed){
            launched=true
            s.mode=Mode.AUTO
            s.checkpoint()
            pick()
        }
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.Center) {
        if(s.count>0) Button(enabled=!s.busy,onClick=s::begin){Text(stringResource(R.string.review,s.count))}
        Button(enabled=!s.busy,onClick={pick()}){Text(stringResource(R.string.gallery))}
        TextButton(enabled=!s.busy,onClick=exit){Text(stringResource(R.string.exit_scan))}
    }
}

@Composable
private fun ColumnScope.Capture(s:Session,defaultAuto:Boolean,initialMode:Int,language:()->Unit,exit:()->Unit){
    val ctx=LocalContext.current
    val perm=Manifest.permission.CAMERA
    fun granted()=ContextCompat.checkSelfPermission(ctx,perm)==PackageManager.PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(granted()) }
    var resumed by remember { mutableStateOf(false) }
    var unavailable by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit){
        allowed=granted()
        resumed=true
        onPauseOrDispose { resumed=false }
    }
    val request=rememberLauncherForActivityResult(RequestPermission()){allowed=it && granted();unavailable=false}
    var started by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val gallery=rememberLauncherForActivityResult(PickMultipleVisualMedia()){ if(it.isNotEmpty())s.import(it) }
    LaunchedEffect(Unit){ if(!started){
        started=true
        if(s.count==0 && !s.busy && !s.initialized)s.mode=Mode.entries[initialMode.coerceIn(0,3)]
        if(!s.busy)s.checkpoint()
    }}
    var camera by remember { mutableStateOf<ImageCapture?>(null) }
    var flash by remember { mutableStateOf(false) }
    var torch by remember { mutableStateOf(false) }
    var auto by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(defaultAuto) }
    val taking=s.taking
    DisposableEffect(camera) {
        onDispose { s.taking=false }
    }
    val capture:()->Unit=shoot@{
        val c=camera
        if(c!=null && !s.taking && !s.busy && !s.confirm){
            s.taking=true
            val f=try { s.target() } catch(_:Exception){ s.taking=false;s.failed=true;return@shoot }
            try { c.takePicture(ImageCapture.OutputFileOptions.Builder(f).build(),
                ContextCompat.getMainExecutor(ctx),object:ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(result:ImageCapture.OutputFileResults){ if(camera===c && resumed){s.taking=false;s.capture(f)} else f.delete() }
                    override fun onError(exception:ImageCaptureException){ if(camera===c){s.taking=false;unavailable=true};f.delete() }
                }) } catch(_:Exception) { s.taking=false;unavailable=true;f.delete() }
        }
    }
    val available=!s.busy && !taking && !s.confirm
    SliderRow {
        TextButton(onClick=exit,enabled=available){Text(stringResource(R.string.exit_scan))}
        TextButton(onClick=language,enabled=available){Text(stringResource(R.string.switch_language))}
        if(flash) FilterChip(torch,{torch=!torch},{Text(stringResource(R.string.torch)+" · "+
            stringResource(if(torch) R.string.control_on else R.string.control_off))})
        FilterChip(auto,{auto=!auto},{Text(stringResource(R.string.lock_capture)+" · "+
            stringResource(if(auto) R.string.control_on else R.string.control_off))})
        if(s.mode==Mode.DOCUMENT_BOOK)
            FilterChip(s.split,{s.split=!s.split;s.checkpoint()},{Text(stringResource(R.string.split))},enabled=available)
    }
    if(!resumed) Spacer(Modifier.weight(1f))
    else if(allowed && unavailable) Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.Center) {
        Text(stringResource(R.string.camera_error))
        Button(onClick={allowed=granted();unavailable=false}){Text(stringResource(R.string.retry_camera))}
    }
    else if(allowed) Live(Modifier.weight(1f).fillMaxWidth(),torch,auto && available,capture,
        { c,has -> camera=c; flash=has },{allowed=granted();unavailable=true})
    else Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.Center){
        Text(stringResource(R.string.rationale))
        Button(onClick={request.launch(perm)}){ Text(stringResource(R.string.allow)) }
        TextButton(onClick={
            ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:"+ctx.packageName)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }) { Text(stringResource(R.string.permissions)) }
    }
    val modes=listOf(R.string.auto,R.string.book,R.string.receipt,R.string.batch)
    SliderRow {
        Mode.entries.forEach { m ->
            FilterChip(s.mode==m,{s.mode=m;s.checkpoint()},{Text(stringResource(modes[m.ordinal]))},enabled=available)
        }
    }
    Row(Modifier.fillMaxWidth().heightIn(min=84.dp),verticalAlignment=Alignment.CenterVertically) {
        TextButton(modifier=Modifier.weight(1f),enabled=available,
            onClick={gallery.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))}){
            Text(stringResource(R.string.gallery),textAlign=androidx.compose.ui.text.style.TextAlign.Center)
        }
        Button(enabled=camera!=null && available,onClick=capture,shape=CircleShape,
            contentPadding=PaddingValues(6.dp),modifier=Modifier.size(72.dp)){
            Box(Modifier.size(56.dp).background(Color.White,CircleShape).semantics { contentDescription=ctx.getString(R.string.shutter) })
        }
        if(s.count>0) TextButton(modifier=Modifier.weight(1f),enabled=available,onClick=s::begin){
            Column(horizontalAlignment=Alignment.CenterHorizontally){
                s.thumb?.let { Image(it.asImageBitmap(),stringResource(R.string.review,s.count),Modifier.size(36.dp)) }
                Text(stringResource(R.string.shot_count,s.count))
            }
        } else Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun ColumnScope.Editor(s:Session,r:Review,dao:LibraryDao,done:()->Unit) {
    val rtl=LocalLayoutDirection.current==LayoutDirection.Rtl
    var undo by remember(r.shot.file){ mutableStateOf<Array<Pt>?>(null) }
    var before by remember { mutableStateOf(false) }
    var result by remember(r) { mutableStateOf<Bitmap?>(null) }
    BackHandler(enabled=!s.busy){ s.adjust(if(r.editing)null else r.copy(editing=true)) }
    LaunchedEffect(r){
        if(!r.editing)try {
            result=if(r.unchanged()) r.original else Vision.render(r.original,r.corners,r.preset,r.turns)
        } catch(e:CancellationException){throw e}
        catch(e:Exception){s.failed=true}
        catch(_:LinkageError){s.failed=true}
        catch(_:OutOfMemoryError){s.failed=true}
    }
    val image=if(before || r.editing)r.original else result
    val locale=LocalConfiguration.current.locales[0]
    val timestamp=remember(r.shot.file,locale){
        DateFormat.getDateTimeInstance(DateFormat.DEFAULT,DateFormat.DEFAULT,locale).format(Date())
    }
    val title=stringResource(R.string.document)+" "+timestamp
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())){
        Text(stringResource(R.string.page_position,s.position,s.count))
        if(r.shot.split) Text(stringResource(if(rtl) R.string.right_first else R.string.left_first)+" · ")
        Text(stringResource(if(r.editing)R.string.adjust else R.string.enhance))
    }
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(14.dp),contentAlignment=Alignment.Center){
        if(image==null && s.failed) Text(stringResource(R.string.failure)) else if(image==null) CircularProgressIndicator() else {
            val ratio=image.width.toFloat()/image.height
            val width=minOf(maxWidth,maxHeight*ratio)
            Box(Modifier.size(width,width/ratio)){
                Image(image.asImageBitmap(),null,Modifier.fillMaxSize())
                if(r.editing) Handles(image,r.corners,!s.busy,{undo=it},s::checkpoint){ s.adjust(r.copy(corners=it),false) }
                else if(r.shot.split && !before) Canvas(Modifier.fillMaxSize()){
                    if(r.turns%2==0)drawLine(Color(0xFF5AF2BF),Offset(size.width/2,0f),Offset(size.width/2,size.height),1.5.dp.toPx())
                    else drawLine(Color(0xFF5AF2BF),Offset(0f,size.height/2),Offset(size.width,size.height/2),1.5.dp.toPx())
                }
            }
        }
    }
    SliderRow {
        if(r.editing){
            Button(enabled=!s.busy,onClick={s.adjust(r.copy(editing=false))}){Text(stringResource(R.string.next))}
        } else Button(enabled=result!=null && !s.busy,onClick={if(s.review===r && !s.busy)s.save(dao,rtl,title,done)}){
            Text(stringResource(if(s.finalShot) R.string.accept_page else R.string.next_page))
        }
        TextButton(enabled=!s.busy,onClick={s.confirm=true}){Text(stringResource(R.string.clear))}
        if(r.editing){
            TextButton(enabled=!s.busy && undo!=null,onClick={undo?.let { s.adjust(r.copy(corners=it));undo=null }}){Text(stringResource(R.string.undo_crop))}
            TextButton(enabled=!s.busy,onClick={undo=r.corners;s.adjust(r.copy(corners=Vision.full))}){Text(stringResource(R.string.reset))}
        }
        if(!r.editing){
            val names=listOf(R.string.original,R.string.magic,R.string.gray,R.string.bw)
                Preset.entries.forEach { p -> FilterChip(r.preset==p,{s.adjust(r.copy(preset=p))},
                    {Text(stringResource(names[p.ordinal]))},enabled=!s.busy) }
                TextButton(enabled=!s.busy,onClick={s.adjust(r.copy(editing=true))}){Text(stringResource(R.string.crop))}
                TextButton(enabled=!s.busy,onClick={s.adjust(r.copy(turns=(r.turns+1)%4))}){Text(stringResource(R.string.rotate))}
                Text(stringResource(R.string.hold),Modifier.pointerInput(Unit){
                    detectTapGestures(onPress={before=true;try {tryAwaitRelease()} finally {before=false}})
                }.padding(14.dp))
        }
    }
}

@Composable
private fun Handles(image:Bitmap,points:Array<Pt>,enabled:Boolean,startEdit:(Array<Pt>)->Unit,finish:()->Unit,update:(Array<Pt>)->Unit){
    var active by remember { mutableIntStateOf(-1) }
    val bitmap=remember(image){image.asImageBitmap()}
    val current by rememberUpdatedState(points)
    val send by rememberUpdatedState(update)
    Canvas(Modifier.fillMaxSize().pointerInput(enabled){
        if(!enabled)return@pointerInput
        var index=0
        detectDragGestures(onDragEnd={active=-1;finish()},onDragCancel={active=-1;finish()},onDragStart={start->
            startEdit(current)
            index=current.indices.minBy { i ->
                val p=current[i]
                (Offset((p.x*size.width).toFloat(),(p.y*size.height).toFloat())-start).getDistance()
            }
            active=index
        }){change,delta->
            change.consume()
            val p=current[index]
            val next=current.copyOf()
            next[index]=Pt((p.x+delta.x/size.width).coerceIn(0.0,1.0),
                (p.y+delta.y/size.height).coerceIn(0.0,1.0))
            if(Geometry.area(next)>.005)send(next)
        }
    }){
        fun pos(i:Int)=Offset((points[i].x*size.width).toFloat(),(points[i].y*size.height).toFloat())
        for(i in points.indices){
            drawLine(Color(0xFF5AF2BF),pos(i),pos((i+1)%4),1.5.dp.toPx())
            drawCircle(Color(0xFF113A42),10.dp.toPx(),pos(i))
            drawCircle(Color(0xFF5AF2BF),6.dp.toPx(),pos(i))
        }
        if(active in points.indices){
            val point=pos(active)
            val side=minOf(104.dp.toPx(),size.minDimension*.48f)
            val left=if(point.x<size.width/2) size.width-side else 0f
            val center=Offset(left+side/2,side/2)
            val zoom=2.75f
            val origin=center-point*zoom
            clipRect(left,0f,left+side,side){
                drawRect(Color.Black)
                drawImage(bitmap,dstOffset=IntOffset(origin.x.toInt(),origin.y.toInt()),
                    dstSize=IntSize((size.width*zoom).toInt().coerceAtLeast(1),(size.height*zoom).toInt().coerceAtLeast(1)))
                val cross=Offset(10.dp.toPx(),0f)
                val vertical=Offset(0f,cross.x)
                drawLine(Color.Red,center-cross,center+cross,2.dp.toPx())
                drawLine(Color.Red,center-vertical,center+vertical,2.dp.toPx())
            }
            drawRect(Color.White,Offset(left,0f),androidx.compose.ui.geometry.Size(side,side),
                style=androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
        }
    }
}
