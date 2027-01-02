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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.rotate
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

typealias ScannerGlass = @Composable (content: @Composable () -> Unit) -> Unit

@Composable
fun ScannerEntry(dao:LibraryDao,defaultAuto:Boolean,initialMode:Int,openGallery:Boolean,language:()->Unit,close:()->Unit,glass:ScannerGlass,done:()->Unit){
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
        if(session.replacing){session.begin();return}
        if(session.count==0){session.discard();close()} else { leaving=true; session.confirm=true }
    }
    BackHandler { exit() }
    if(session.confirm) AlertDialog(onDismissRequest={session.confirm=false;leaving=false},
        title={Text(stringResource(R.string.confirm_clear))},
        confirmButton={TextButton(onClick={session.confirm=false;session.discard { if(leaving)close() }}){Text(stringResource(R.string.clear))}},
        dismissButton={
            if(leaving) TextButton(onClick={session.confirm=false;leaving=false;close()}){
                Text(stringResource(R.string.keep_scan))
            }
            TextButton(onClick={session.confirm=false;leaving=false}){Text(stringResource(R.string.cancel_clear))}
        })
    Column(Modifier.fillMaxSize().padding(horizontal=if(openGallery || session.review!=null) 12.dp else 0.dp),horizontalAlignment=Alignment.CenterHorizontally){
        if(session.failed) Text(stringResource(R.string.failure),color=MaterialTheme.colorScheme.error)
        else if(session.skippedImports>0) Text(stringResource(R.string.skipped_imports,session.skippedImports))
        if(session.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        val review=session.review
        if(review!=null) key(review.shot.file,review.shot.page) {
            if(review.shot.split) Spread(session,review,!openGallery,glass)
            else Editor(session,review,dao,!openGallery,glass,done)
        }
        else if(openGallery) ImportOnly(session,initialMode,::exit)
        else Capture(session,defaultAuto,initialMode,language,glass,::exit)
    }
}

@Composable
private fun SliderRow(content:@Composable RowScope.()->Unit){
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp),
        verticalAlignment=Alignment.CenterVertically,content=content)
}

@Composable
private fun ColumnScope.ImportOnly(s:Session,initialMode:Int,exit:()->Unit) {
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
            s.mode=if(initialMode==Mode.RESTORE.ordinal) Mode.RESTORE else Mode.AUTO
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
private fun ColumnScope.Capture(s:Session,defaultAuto:Boolean,initialMode:Int,language:()->Unit,glass:ScannerGlass,exit:()->Unit){
    val ctx=LocalContext.current
    val perm=Manifest.permission.CAMERA
    fun granted()=ContextCompat.checkSelfPermission(ctx,perm)==PackageManager.PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(granted()) }
    var resumed by remember { mutableStateOf(false) }
    var unavailable by remember { mutableStateOf(false) }
    val gate=s.gate
    val auto=s.automatic ?: defaultAuto
    val stability=remember { mutableFloatStateOf(0f) }
    var phase by remember { mutableStateOf(gate.phase) }
    var guidance by remember { mutableStateOf<Guidance?>(null) }
    var requestId by remember { mutableStateOf<Long?>(null) }
    fun cancel(){
        gate.cancel()
        guidance=null
        stability.floatValue=0f
        requestId=null
        s.taking=false
        phase=gate.phase
    }
    LifecycleResumeEffect(Unit){
        allowed=granted()
        resumed=true
        onPauseOrDispose { resumed=false;cancel() }
    }
    val request=rememberLauncherForActivityResult(RequestPermission()){allowed=it && granted();unavailable=false}
    var started by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val gallery=rememberLauncherForActivityResult(PickMultipleVisualMedia()){ if(it.isNotEmpty())s.import(it) }
    LaunchedEffect(Unit){ if(!started){
        started=true
        if(s.count==0 && !s.busy && !s.initialized)s.mode=Mode.entries[initialMode.coerceIn(0,Mode.entries.lastIndex)]
        if(!s.busy)s.checkpoint()
    }}
    var camera by remember { mutableStateOf<ImageCapture?>(null) }
    var streaming by remember { mutableStateOf(false) }
    var flashOn by remember { mutableStateOf(false) }
    var flash by remember { mutableStateOf(false) }
    var torch by remember { mutableStateOf(false) }

    val taking=s.taking
    fun shoot(manual:Boolean){
        val c=camera ?: return
        if(!streaming || !resumed || unavailable || s.taking || s.busy || s.confirm || s.review!=null)return
        if(!granted()){allowed=false;cancel();return}
        val id=gate.start(manual) ?: return
        requestId=id
        s.taking=true
        phase=gate.phase
        fun failShot(){
            if(requestId!=id)return
            gate.finish(id,android.os.SystemClock.elapsedRealtime(),false)
            requestId=null
            s.taking=false
            phase=gate.phase
            s.setAuto(false)
            s.failed=true
        }
        val f=try { s.captureStage() } catch(_:Exception){ failShot();return }
        try {
            c.flashMode=if(flash && flashOn && !torch) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
            c.takePicture(ImageCapture.OutputFileOptions.Builder(f).build(),
                ContextCompat.getMainExecutor(ctx),object:ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(result:ImageCapture.OutputFileResults){
                        if(requestId!=id || camera!==c || !resumed || !granted() || s.busy || !gate.saved(id)){
                            failShot()
                            f.delete()
                            return
                        }
                        requestId=null
                        s.taking=false
                        phase=gate.phase
                        s.capture(f,id)
                    }
                    override fun onError(exception:ImageCaptureException){ failShot();f.delete() }
                })
        } catch(_:Exception){ failShot();f.delete() }
    }
    LaunchedEffect(requestId){
        val id=requestId ?: return@LaunchedEffect
        kotlinx.coroutines.delay(12_000)
        if(requestId==id){
            unavailable=true
            s.setAuto(false)
            cancel()
        }
    }
    LaunchedEffect(s.busy,s.confirm,s.failed,s.mode){
        if(!s.taking){
            if(s.failed)s.setAuto(false)
            cancel()
        }
    }
    val capture:()->Unit={shoot(true)}
    val available=!s.busy && !taking && !s.confirm
    val ready=allowed && resumed && !unavailable && streaming && camera!=null
    val sidePicker=rememberLauncherForActivityResult(PickVisualMedia()){ uri ->
        if(uri!=null) s.import(listOf(uri))
    }
    val pick:()->Unit={
        try {
            val request=PickVisualMediaRequest(PickVisualMedia.ImageOnly)
            if(s.mode.guide!=null) sidePicker.launch(request) else gallery.launch(request)
        }
        catch(_:android.content.ActivityNotFoundException){s.failed=true}
        catch(_:SecurityException){s.failed=true}
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF090D16))) {
        val landscape=maxWidth>maxHeight
        val dockHeight=maxHeight*.46f
        val rail=if(landscape) minOf(288.dp,maxWidth*.46f) else 0.dp
        // Keep the preview bounds stable when pages, feedback or controls change.
        if(resumed && allowed && !unavailable)
            Live(Modifier.fillMaxSize(),torch,
                { reading,time ->
                    if(auto && streaming && !s.busy && !s.taking && !s.confirm && !s.failed && !unavailable && resumed){
                        val fire=gate.frame(reading,time)
                        guidance=gate.guidance
                        stability.floatValue=gate.progress
                        phase=gate.phase
                        if(fire)shoot(false)
                    }
                },
                { c,has,live ->
                    if(c!==camera || c==null)cancel()
                    else if(!live && !s.taking)cancel()
                    camera=c; flash=has; streaming=live
                    if(!has){torch=false;flashOn=false}
                },{allowed=granted();unavailable=true})
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.mandatorySystemGestures).padding(8.dp)) {
            Column(Modifier.fillMaxSize().padding(end=rail),
                horizontalAlignment=Alignment.CenterHorizontally) {
                Surface(
                    color = Color(0xA60B1020),
                    contentColor = Color.White,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                ) {
                    SliderRow {
                        TextButton(
                            onClick = exit,
                            enabled = available,
                            colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
                        ) { Text(stringResource(R.string.exit_scan), color = Color.White) }
                        if(ready) Toggle(R.string.lock_capture,auto,available){
                            cancel()
                            s.failed=false
                            s.setAuto(!auto)
                        }
                        if(flash && ready){
                            Toggle(R.string.flash,flashOn,available){flashOn=!flashOn;torch=false}
                            Toggle(R.string.torch,torch,available){torch=!torch;flashOn=false}
                        }

                        TextButton(
                            onClick = language,
                            enabled = available,
                            colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
                        ) { Text(stringResource(R.string.switch_language), color = Color.White) }
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center){
                    if(ready) s.mode.guide?.let { ratio ->
                        Canvas(Modifier.fillMaxSize().padding(16.dp)){
                            val w=minOf(size.width,size.height*ratio)
                            val h=w/ratio
                            drawRect(Color.White,Offset((size.width-w)/2,(size.height-h)/2),
                                androidx.compose.ui.geometry.Size(w,h),
                                style=androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                        }
                    }
                    if(resumed && (!allowed || unavailable)) glass {
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                            horizontalAlignment=Alignment.CenterHorizontally){
                            Text(stringResource(if(allowed) R.string.camera_error else R.string.rationale))
                            if(allowed) Button(onClick={allowed=granted();unavailable=false}){
                                Text(stringResource(R.string.retry_camera))
                            } else {
                                Button(onClick={request.launch(perm)}){Text(stringResource(R.string.allow))}
                                TextButton(onClick={
                                    ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        android.net.Uri.parse("package:"+ctx.packageName)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                                }){Text(stringResource(R.string.permissions))}
                            }
                        }
                    } else if(ready && auto && !taking && !s.busy){
                        Box(Modifier.align(Alignment.BottomCenter).padding(bottom=8.dp)){
                            glass {
                                Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.padding(start=10.dp)){
                                CircularProgressIndicator(progress={stability.floatValue},
                                    modifier=Modifier.size(20.dp),strokeWidth=2.dp,
                                    color=Color(0xFF38DDED),trackColor=MaterialTheme.colorScheme.onSurface.copy(alpha=.18f))
                                Text(stringResource(when(phase){
                                    Phase.DETECTED -> when(guidance) {
                                        Guidance.CORNERS -> R.string.capture_corners
                                        Guidance.CLOSER -> R.string.capture_closer
                                        Guidance.LEVEL -> R.string.capture_level
                                        Guidance.LIGHT -> R.string.capture_light
                                        Guidance.GLARE -> R.string.capture_glare
                                        Guidance.SHADOW -> R.string.capture_shadow
                                        Guidance.STEADY -> R.string.capture_steady
                                        null -> R.string.detected_page
                                    }
                                    Phase.STABILIZING -> R.string.hold_still
                                    Phase.READY -> R.string.ready_page
                                    Phase.COOLDOWN -> R.string.remove_page
                                    Phase.RECOVERY -> R.string.manual_page
                                    else -> R.string.search_page
                                }),Modifier.padding(10.dp).semantics { liveRegion=LiveRegionMode.Polite })
                                }
                            }
                        }
                    } else if(!ready || taking || s.replacing) glass {
                        Text(stringResource(when {
                            taking->R.string.capturing
                            s.replacing->R.string.retake
                            else->R.string.starting
                        }),Modifier.padding(12.dp).semantics { liveRegion=LiveRegionMode.Polite })
                    }
                }
                if(!landscape) Dock(s,glass,available,ready,pick,capture,Modifier.fillMaxWidth().heightIn(max=dockHeight))
            }
            if(landscape) Dock(s,glass,available,ready,pick,capture,
                Modifier.align(Alignment.CenterEnd).width(rail-8.dp))
        }
    }
}

@Composable
private fun Toggle(label:Int,checked:Boolean,enabled:Boolean,change:()->Unit){
    val icon=when(label){
        R.string.flash -> R.drawable.scanner_flash
        R.string.torch -> R.drawable.scanner_torch
        else -> R.drawable.scanner_auto
    }
    val state=stringResource(if(checked) R.string.control_on else R.string.control_off)
    val description=stringResource(label)
    FilledTonalIconToggleButton(checked, {change()},enabled=enabled,
        modifier=Modifier.size(48.dp).semantics {
            contentDescription=description
            stateDescription=state
        }){
        Icon(androidx.compose.ui.res.painterResource(icon),null)
    }
}

@Composable
private fun Dock(s:Session,glass:ScannerGlass,available:Boolean,ready:Boolean,
                 pick:()->Unit,capture:()->Unit,modifier:Modifier){
    Box(modifier){
        glass {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState(),reverseScrolling=true).padding(8.dp),
                horizontalAlignment=Alignment.CenterHorizontally){
                if(s.count>0 && !s.replacing) {
                    val shots=s.pending
                    val list=rememberLazyListState()
                    LaunchedEffect(shots.size){if(shots.isNotEmpty()) list.scrollToItem(shots.lastIndex)}
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr){
                        LazyRow(Modifier.fillMaxWidth(),state=list,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                            itemsIndexed(shots,key={_,shot->shot.file.name+shot.page?.right}){ index,shot ->
                                val bitmap by produceState<Bitmap?>(null,shot.file){
                                    value=withContext(Dispatchers.IO){
                                        try { decode(shot.file,120) }
                                        catch(_:Exception){null}
                                        catch(_:OutOfMemoryError){null}
                                    }
                                }
                                Box(Modifier.size(48.dp).clickable(enabled=available){
                                    if(s.mode==Mode.BATCH)s.select(index) else s.begin()
                                }){
                                    if(s.mode==Mode.BATCH) Text((index+1).toString(),
                                        Modifier.align(Alignment.BottomEnd).background(Color.Black).padding(horizontal=3.dp)
                                            .then(Modifier.zIndex(1f)),color=Color.White,style=MaterialTheme.typography.labelSmall)
                                    bitmap?.let { Image(it.asImageBitmap(),stringResource(R.string.review,s.count),Modifier.fillMaxSize()) }
                                }
                            }
                        }
                    }
                    SliderRow {
                        Text(stringResource(R.string.pages,s.count),Modifier
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha=.09f),CircleShape)
                            .border(1.dp,Color.White.copy(alpha=.32f),CircleShape)
                            .padding(horizontal=12.dp,vertical=6.dp)
                            .semantics {liveRegion=LiveRegionMode.Polite})
                        TextButton(enabled=available,onClick=s::removeLast){Text(stringResource(R.string.remove_last))}
                    }
                }
                if(s.mode.guide!=null) Text(stringResource(
                    if(if(s.replacing) s.position==1L else s.count==0) R.string.card_front else R.string.card_back))
                if(s.mode==Mode.RECEIPT) Text(stringResource(R.string.long_receipt))
                SliderRow {
                    Mode.entries.forEach { m ->
                        FilterChip(s.mode==m,{s.mode=m;s.split=false;s.checkpoint()},{Text(stringResource(m.label))},
                            enabled=available && !s.replacing && s.count==0)
                    }
                    if(s.mode==Mode.DOCUMENT_BOOK)
                        FilterChip(s.split,{s.split=!s.split;s.checkpoint()},{Text(stringResource(R.string.split))},
                            enabled=available && !s.replacing && s.count==0)
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    TextButton(modifier=Modifier.weight(1f),enabled=available && !s.replacing,onClick=pick,
                        contentPadding=PaddingValues(0.dp)){
                        Column(horizontalAlignment=Alignment.CenterHorizontally){
                            Icon(androidx.compose.ui.res.painterResource(R.drawable.scanner_photo),null,
                                Modifier.size(28.dp))
                            Text(stringResource(R.string.gallery),style=MaterialTheme.typography.labelMedium)
                        }
                    }
                    val label=stringResource(R.string.shutter)
                    val enabled=ready && available
                    // Recreate the accessibility node when the preview becomes
                    // interactive, so services never retain a disabled action.
                    key(enabled) {
                        Box(Modifier.size(76.dp).testTag("scanner-shutter").semantics {
                            contentDescription=label
                            if(!enabled) disabled()
                        }
                            .background(remember { Brush.radialGradient(listOf(Color(0xFF98F9FF),Color(0xFF103751))) },CircleShape)
                            .border(3.dp,if(enabled) Color(0xFF6BF6FF) else Color.Gray,CircleShape)
                            .clickable(enabled=enabled,role=Role.Button,onClick=capture),contentAlignment=Alignment.Center){
                            Box(Modifier.size(if(s.taking) 46.dp else 60.dp)
                                .background(remember(enabled) { Brush.linearGradient(if(enabled) listOf(Color.White,Color(0xFF94E9FF))
                                    else listOf(Color.LightGray,Color.Gray)) },CircleShape)
                                .border(2.dp,Color.White.copy(alpha=.75f),CircleShape))
                        }
                    }
                    if(s.count>0) TextButton(modifier=Modifier.weight(1f),enabled=available,onClick=s::begin,
                        contentPadding=PaddingValues(0.dp)){
                        Text(stringResource(if(s.replacing) R.string.cancel_clear else R.string.proceed))
                    } else Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.Spread(s:Session,r:Review,fromCamera:Boolean,glass:ScannerGlass) {
    val defaultRtl=LocalLayoutDirection.current==LayoutDirection.Rtl
    var rtl by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(defaultRtl) }
    var gutter by androidx.compose.runtime.saveable.rememberSaveable { mutableFloatStateOf(.5f) }
    val bitmap=remember(r.original){r.original.asImageBitmap()}
    val label=stringResource(R.string.gutter)
    BackHandler(enabled=!s.busy){s.adjust(null)}
    Text("$label · ${(gutter*100).toInt()}%")
    Canvas(Modifier.weight(1f).fillMaxWidth().padding(12.dp)){
        val odd=r.turns%2!=0
        val scale=minOf(size.width/(if(odd)bitmap.height else bitmap.width),
            size.height/(if(odd)bitmap.width else bitmap.height))
        val w=bitmap.width*scale
        val h=bitmap.height*scale
        rotate(r.turns*90f){
            drawImage(bitmap,dstOffset=IntOffset((center.x-w/2).toInt(),(center.y-h/2).toInt()),
                dstSize=IntSize(w.toInt().coerceAtLeast(1),h.toInt().coerceAtLeast(1)))
        }
        val x=center.x+(gutter-.5f)*(if(odd)h else w)
        val half=(if(odd)w else h)/2
        val top=Offset(x,center.y-half)
        val bottom=Offset(x,center.y+half)
        drawLine(Color.Black,top,bottom,4.dp.toPx())
        drawLine(Color(0xFF5AF2BF),top,bottom,2.dp.toPx())
    }
    // The slider always tracks the physical left-to-right position on the photo.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr){
        Slider(gutter,{gutter=it},Modifier.semantics { contentDescription=label },
            enabled=!s.busy,valueRange=0.1f..0.9f)
    }
    SliderRow {
        FilterChip(!rtl,{rtl=false},{Text(stringResource(R.string.left_first))},enabled=!s.busy)
        FilterChip(rtl,{rtl=true},{Text(stringResource(R.string.right_first))},enabled=!s.busy)
    }
    glass { SliderRow {
        Button(enabled=!s.busy,onClick={s.divide(gutter.toDouble(),r.turns,rtl)}){Text(stringResource(R.string.split))}
        TextButton(enabled=!s.busy,onClick={gutter=.5f}){Text(stringResource(R.string.center_book))}
        TextButton(enabled=!s.busy,onClick={s.adjust(r.copy(turns=(r.turns+1)%4));gutter=.5f}){Text(stringResource(R.string.rotate))}
        if(fromCamera && s.canRetake) TextButton(enabled=!s.busy,onClick={s.replacing=true;s.adjust(null)}){Text(stringResource(R.string.retake))}
        TextButton(enabled=!s.busy,onClick={s.confirm=true}){Text(stringResource(R.string.clear))}
    } }
}

@Composable
private fun ColumnScope.Editor(s:Session,r:Review,dao:LibraryDao,fromCamera:Boolean,glass:ScannerGlass,done:()->Unit) {
    val rtl=LocalLayoutDirection.current==LayoutDirection.Rtl
    var undo by remember(r.shot.file){ mutableStateOf<Review?>(null) }
    val baseline=remember(r.shot.file,r.editing){r}
    var reset by remember { mutableIntStateOf(0) }
    fun change(next:Review){
        undo=r
        reset++
        s.adjust(next)
    }
    fun restore(){
        reset++
        undo=null
        s.adjust(baseline)
    }
    var divider by remember(r.shot.file) { mutableFloatStateOf(.5f) }
    var before by remember { mutableStateOf(false) }
    var base by remember(r.original,r.corners,r.turns,r.editing){mutableStateOf<Bitmap?>(null)}
    var rendered by remember(base){mutableStateOf<Pair<Review,Bitmap>?>(null)}
    // The base already includes the crop and rotation. Original needs no worker pass.
    val originalOnly=r.preset==Preset.ORIGINAL && r.tune==Tune()
    val result=if(originalOnly) base else rendered?.takeIf { it.first==r }?.second
    BackHandler(enabled=!s.busy){ when {
        !r.editing -> s.adjust(baseline.copy(editing=true))
        r!=baseline -> restore()
        else -> s.adjust(null)
    } }
    LaunchedEffect(r.original,r.corners,r.turns,r.editing){
        if(!r.editing)try {
            base=if(r.copy(preset=Preset.ORIGINAL,tune=Tune()).unchanged()) r.original
                else Vision.render(r.original,r.corners,Preset.ORIGINAL,r.turns)
        } catch(e:CancellationException){throw e}
        catch(e:Exception){s.failed=true}
        catch(_:LinkageError){s.failed=true}
        catch(_:OutOfMemoryError){s.failed=true}
    }
    LaunchedEffect(base,r){
        if(originalOnly) return@LaunchedEffect
        val source=base ?: return@LaunchedEffect
        try {
            kotlinx.coroutines.delay(45)
            rendered=r to enhance(source,r.preset,r.tune)
        } catch(e:CancellationException){throw e}
        catch(_:Exception){s.failed=true}
        catch(_:OutOfMemoryError){s.failed=true}
    }
    val image=if(r.editing) r.original else if(before) base else result ?: base
    val locale=LocalConfiguration.current.locales[0]
    val timestamp=remember(r.shot.file,locale){
        java.time.LocalDate.now().toString()
    }
    val title=stringResource(when(s.mode) {
        Mode.AUTO,Mode.DOCUMENT,Mode.RESTORE -> R.string.document
        else -> s.mode.label
    }).replace(' ','_')+"_"+timestamp
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())){
        Text(stringResource(R.string.page_position,s.position,s.count))
        if(s.mode.guide!=null) Text(stringResource(if(s.position==1L) R.string.front_side else R.string.back_side)+" · ")
        r.shot.page?.let { Text(stringResource(if(it.right) R.string.book_right else R.string.book_left)+" · ") }
        Text(stringResource(if(r.editing)R.string.adjust else R.string.enhance))
    }
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(14.dp),contentAlignment=Alignment.Center){
        if(image==null && s.failed) Text(stringResource(R.string.failure)) else if(image==null) CircularProgressIndicator() else if(r.editing) {
            key(image,r.turns,reset) {
                Handles(image,r.corners,r.turns,!s.busy,{undo=r},s::checkpoint){
                    s.adjust(r.copy(corners=it),false)
                }
            }
        } else {
            val ratio=image.width.toFloat()/image.height
            val width=minOf(maxWidth,maxHeight*ratio)
            Box(Modifier.size(width,width/ratio)){
                Image(image.asImageBitmap(),null,Modifier.fillMaxSize())
                val source=base
                if(!before && source!=null && result!=null){
                    val original=remember(source){source.asImageBitmap()}
                    val label=stringResource(R.string.compare_images)
                    Canvas(Modifier.matchParentSize().semantics {
                        contentDescription=label
                        progressBarRangeInfo=ProgressBarRangeInfo(divider,0f..1f)
                        setProgress { divider=it.coerceIn(0f,1f); true }
                    }.pointerInput(source){
                        detectHorizontalDragGestures(onDragStart={ divider=(it.x/size.width).coerceIn(0f,1f) }) { change,_ ->
                            change.consume()
                            divider=(change.position.x/size.width).coerceIn(0f,1f)
                        }
                    }){
                        val x=size.width*divider
                        clipRect(right=x) {
                            drawImage(original,dstSize=IntSize(size.width.toInt(),size.height.toInt()))
                        }
                        drawLine(Color.White,Offset(x,0f),Offset(x,size.height),2.dp.toPx())
                        val knob=Offset(x,center.y)
                        drawCircle(Color(0xDC15263F),17.dp.toPx(),knob)
                        for(sign in listOf(-1,1)){
                            val tip=knob+Offset(sign*10.dp.toPx(),0f)
                            for(vertical in listOf(-1,1))drawLine(Color.White,tip,
                                knob+Offset(sign*4.dp.toPx(),vertical*6.dp.toPx()),2.dp.toPx())
                        }
                    }
                    Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(6.dp),
                        horizontalArrangement=Arrangement.SpaceBetween){
                        val labels=listOf(R.string.before_image,R.string.after_image)
                        for(id in if(rtl) labels.reversed() else labels){
                            Text(stringResource(id),Modifier.background(Color(0xCF142138),MaterialTheme.shapes.small)
                                .padding(horizontal=8.dp,vertical=3.dp),color=Color.White,style=MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
    if(!r.editing) EnhancementPanel(r,base,!s.busy,s::adjust,s::checkpoint)
    glass { SliderRow {
        if(r.editing){
            Button(enabled=!s.busy,onClick={s.adjust(r.copy(editing=false))}){Text(stringResource(R.string.next))}
        } else Button(enabled=result!=null && !s.busy,onClick={if(s.review===r && !s.busy)s.save(dao,rtl,title,done)}){
            Text(stringResource(if(s.mode==Mode.BATCH) R.string.finish_batch else if(s.finalShot) R.string.accept_page else R.string.next_page))
        }
        if(s.mode==Mode.BATCH) BatchActions(s,r)
        if(fromCamera && s.canRetake && r.editing)
            TextButton(enabled=!s.busy,onClick={s.replacing=true;s.adjust(null)}){Text(stringResource(R.string.retake))}
        TextButton(enabled=!s.busy,onClick={s.confirm=true}){Text(stringResource(R.string.clear))}
        if(r.editing){
            TextButton(enabled=!s.busy && undo!=null,onClick={undo?.let { reset++;s.adjust(it);undo=null }}){Text(stringResource(R.string.undo_crop))}
            TextButton(enabled=!s.busy,onClick={change(r.copy(corners=r.shot.page?.bounds() ?: Vision.full))}){Text(stringResource(if(r.shot.page==null) R.string.reset else R.string.reset_page))}
        }
        if(r.editing){
            if(r.shot.page==null) TextButton(enabled=!s.busy,onClick={change(r.copy(corners=r.detected))}){Text(stringResource(R.string.auto_edges))}
            TextButton(enabled=!s.busy,onClick={change(r.copy(turns=(r.turns+3)%4))}){Text(stringResource(R.string.turn_left))}
            TextButton(enabled=!s.busy,onClick={change(r.copy(turns=(r.turns+1)%4))}){Text(stringResource(R.string.turn_right))}
            TextButton(enabled=!s.busy,onClick={restore()}){Text(stringResource(R.string.cancel_crop))}
        }
        if(!r.editing){
                TextButton(enabled=!s.busy,onClick={s.adjust(baseline.copy(editing=true))}){Text(stringResource(R.string.tone_cancel))}
                TextButton(enabled=!s.busy,onClick={s.adjust(r.copy(editing=true))}){Text(stringResource(R.string.crop))}
                TextButton(enabled=!s.busy,onClick={s.adjust(r.copy(turns=(r.turns+1)%4))}){Text(stringResource(R.string.rotate))}
                Text(stringResource(R.string.hold),Modifier.pointerInput(Unit){
                    detectTapGestures(onPress={before=true;try {tryAwaitRelease()} finally {before=false}})
                }.padding(14.dp))
        }
    } }
}

@Composable
private fun BatchActions(s:Session,r:Review){
    val index=s.position.toInt()-1
    var deleting by remember { mutableStateOf(false) }
    var applying by remember { mutableStateOf(false) }
    val enabled=!s.busy
    TextButton(enabled=enabled,onClick={s.adjust(null)}){Text(stringResource(R.string.add_scan))}
    TextButton(enabled=enabled && index>0,onClick={s.select(index-1)}){Text(stringResource(R.string.prev_scan))}
    TextButton(enabled=enabled && !s.finalShot,onClick={s.select(index+1)}){Text(stringResource(R.string.next_page))}
    if(!r.editing && s.count>1) TextButton(enabled=enabled,onClick={applying=true}){
        Text(stringResource(R.string.copy_filter))
    }
    TextButton(enabled=enabled && index>0,onClick={s.movePage(-1)}){Text(stringResource(R.string.move_earlier))}
    TextButton(enabled=enabled && !s.finalShot,onClick={s.movePage(1)}){Text(stringResource(R.string.move_later))}
    TextButton(enabled=enabled && s.count < 50,onClick=s::duplicatePage){Text(stringResource(R.string.duplicate_scan))}
    TextButton(enabled=enabled,onClick={deleting=true}){Text(stringResource(R.string.delete_scan))}
    if(deleting) AlertDialog(onDismissRequest={deleting=false},
        title={Text(stringResource(R.string.delete_scan)+" "+(index+1)+"?")},
        confirmButton={TextButton(onClick={deleting=false;s.deletePage()}){Text(stringResource(R.string.delete_scan))}},
        dismissButton={TextButton(onClick={deleting=false}){Text(stringResource(R.string.cancel_clear))}})
    if(applying){
        val targets=remember { (0 until s.count).toSet()-index }
        var selected by remember { mutableStateOf(targets) }
        AlertDialog(onDismissRequest={applying=false},title={Text(stringResource(R.string.copy_filter))},
            text={
                Column {
                    TextButton(onClick={selected=if(selected.isEmpty()) targets else emptySet()}){
                        Text(stringResource(if(selected.isEmpty()) R.string.select_scans else R.string.unselect_scans))
                    }
                    androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max=280.dp)){
                        items(targets.toList()){ i ->
                            Row(Modifier.fillMaxWidth().clickable {
                                selected=if(i in selected) selected-i else selected+i
                            },verticalAlignment=Alignment.CenterVertically){
                                Checkbox(i in selected,null,Modifier.padding(12.dp))
                                Text(stringResource(R.string.page_position,i+1,s.count))
                            }
                        }
                    }
                }
            },
            confirmButton={TextButton(enabled=selected.isNotEmpty(),onClick={applying=false;s.applyFilter(selected)}){
                Text(stringResource(R.string.copy_filter)+" ("+selected.size+")")
            }},
            dismissButton={TextButton(onClick={applying=false}){Text(stringResource(R.string.cancel_clear))}})
    }
}

@Composable
private fun Handles(image:Bitmap,points:Array<Pt>,turns:Int,enabled:Boolean,
                    startEdit:()->Unit,finish:()->Unit,update:(Array<Pt>)->Unit){
    val bitmap=remember(image){image.asImageBitmap()}
    val current by rememberUpdatedState(points)
    val start by rememberUpdatedState(startEdit)
    val send by rememberUpdatedState(update)
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var active by remember { mutableIntStateOf(-1) }
    val odd=turns%2!=0
    val iw=if(odd) image.height else image.width
    val ih=if(odd) image.width else image.height
    val margin=with(LocalDensity.current){14.dp.toPx()}
    fun extent(w:Float,h:Float,z:Float):Offset {
        val scale=minOf((w-2*margin).coerceAtLeast(1f)/iw,(h-2*margin).coerceAtLeast(1f)/ih)*z
        return Offset(iw*scale,ih*scale)
    }
    fun project(p:Pt,center:Offset,span:Offset):Offset {
        val u=Geometry.rotate(p,90*turns)
        return center+Offset((u.x.toFloat()-.5f)*span.x,(u.y.toFloat()-.5f)*span.y)
    }
    Canvas(Modifier.fillMaxSize().clipToBounds().testTag("crop-canvas").pointerInput(enabled){
        if(!enabled)return@pointerInput
        val w=size.width.toFloat()
        val h=size.height.toFloat()
        val mid=Offset(w/2,h/2)
        awaitEachGesture {
            val down=awaitFirstDown()
            var next=current
            fun distance(i:Int)=(project(next[i],mid+pan,extent(w,h,zoom))-down.position).getDistance()
            active=next.indices.minBy { distance(it) }.takeIf { distance(it)<=26.dp.toPx() } ?: -1
            var edited=false
            do {
                val event=awaitPointerEvent()
                if(event.changes.size>1) active=-1
                val delta=event.calculatePan()
                if(active>=0 && delta!=Offset.Zero){
                    val span=extent(w,h,zoom)
                    val u=Geometry.rotate(next[active],90*turns)
                    val moved=Pt((u.x+delta.x/span.x).coerceIn(0.0,1.0),
                        (u.y+delta.y/span.y).coerceIn(0.0,1.0))
                    val candidate=next.copyOf()
                    candidate[active]=Geometry.rotate(moved,(4-turns)%4*90)
                    if(Geometry.validCrop(candidate)){
                        if(!edited)start()
                        edited=true
                        next=candidate
                        send(next)
                    }
                } else if(active<0 && event.changes.any { it.pressed && it.previousPressed }){
                    val z=(zoom*event.calculateZoom()).coerceIn(1f,6f)
                    val focus=event.calculateCentroid(useCurrent=false)-mid
                    val offset=focus+(pan-focus)*(z/zoom)+delta
                    val span=extent(w,h,z)
                    val x=maxOf(0f,(span.x-w)/2+margin)
                    val y=maxOf(0f,(span.y-h)/2+margin)
                    pan=Offset(offset.x.coerceIn(-x,x),offset.y.coerceIn(-y,y))
                    zoom=z
                }
                event.changes.forEach { it.consume() }
            } while(event.changes.any { it.pressed })
            active=-1
            if(edited)finish()
        }
    }){
        val span=extent(size.width,size.height,zoom)
        val origin=center+pan
        val raw=if(odd) Offset(span.y,span.x) else span
        fun androidx.compose.ui.graphics.drawscope.DrawScope.photo(at:Offset,scale:Float){
            val corner=at-raw*(scale/2)
            rotate(turns*90f,at){
                drawImage(bitmap,dstOffset=IntOffset(corner.x.toInt(),corner.y.toInt()),
                    dstSize=IntSize((raw.x*scale).toInt().coerceAtLeast(1),(raw.y*scale).toInt().coerceAtLeast(1)),
                    filterQuality=FilterQuality.Medium)
            }
        }
        photo(origin,1f)
        fun pos(i:Int)=project(points[i],origin,span)
        val shade=Path().apply {
            fillType=PathFillType.EvenOdd
            addRect(androidx.compose.ui.geometry.Rect(origin-span/2f,origin+span/2f))
            moveTo(pos(0).x,pos(0).y)
            for(i in 1..3)lineTo(pos(i).x,pos(i).y)
            close()
        }
        drawPath(shade,Color.Black.copy(alpha=.45f))
        val mint=Color(0xFF5AF2BF)
        for(i in points.indices)drawLine(mint,pos(i),pos((i+1)%4),2.dp.toPx())
        for(i in points.indices){
            drawCircle(Color(0xFF113A42),11.dp.toPx(),pos(i))
            drawCircle(if(active==i)Color.White else mint,7.dp.toPx(),pos(i))
        }
        if(active in points.indices){
            val side=minOf(104.dp.toPx(),size.minDimension*.48f)
            val left=if(pos(active).x<center.x)size.width-side else 0f
            val target=Offset(left+side/2,side/2)
            clipRect(left,0f,left+side,side){
                drawRect(Color.Black)
                photo(target+(origin-pos(active))*2.75f,2.75f)
                drawCircle(Color.White,5.dp.toPx(),target,style=androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
            }
        }
    }
}
