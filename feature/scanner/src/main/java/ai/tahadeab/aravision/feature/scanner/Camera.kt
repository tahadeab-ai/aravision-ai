package ai.tahadeab.aravision.feature.scanner

import android.os.SystemClock
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import ai.tahadeab.aravision.core.opencv.*
import ai.tahadeab.aravision.core.opencv.Geometry.Pt
import java.util.concurrent.Executors
import kotlin.math.*

// CameraX already crops all three use cases to the same FILL_CENTER viewport.
internal fun sampleLuma(buffer:java.nio.ByteBuffer,left:Int,top:Int,width:Int,height:Int,
                       rowStride:Int,pixelStride:Int,maxEdge:Int=480):Triple<ByteArray,Int,Int> {
    require(width>0 && height>0 && rowStride>0 && pixelStride>0)
    val scale=minOf(1.0,maxEdge.toDouble()/max(width,height))
    val w=max(1,(width*scale).roundToInt())
    val h=max(1,(height*scale).roundToInt())
    val origin=buffer.position()+top*rowStride+left*pixelStride
    val y=ByteArray(w*h)
    for(j in 0 until h){
        val start=origin+((j+.5)*height/h).toInt()*rowStride
        for(i in 0 until w)y[j*w+i]=buffer.get(start+((i+.5)*width/w).toInt()*pixelStride)
    }
    return Triple(y,w,h)
}

// Plane coordinates refer to the full image, even for odd viewport origins.
// Do not assume that two chroma rows are contiguous or have pixel stride 2.
internal fun sampleChroma(buffer:java.nio.ByteBuffer,rowStride:Int,pixelStride:Int,
    left:Int,top:Int,width:Int,height:Int,w:Int,h:Int,out:ByteArray,channel:Int) {
    val origin=buffer.position()
    for(j in 0 until h) {
        val row=origin+((top+((j+.5)*height/h).toInt())/2)*rowStride
        for(i in 0 until w) {
            val x=(left+((i+.5)*width/w).toInt())/2
            out[2*(j*w+i)+channel]=buffer.get(row+x*pixelStride)
        }
    }
}

private fun analyze(frame:ImageProxy,detector:DocumentDetector):Reading? {
    val crop=frame.cropRect
    val plane=frame.planes[0]
    val sample=sampleLuma(plane.buffer,crop.left,crop.top,crop.width(),crop.height(),plane.rowStride,plane.pixelStride,maxEdge=320)
    val (y,w,h)=sample
    val uv=if(frame.planes.size>=3) ByteArray(w*h*2).also { bytes ->
        for(channel in 0..1){
            val chroma=frame.planes[channel+1]
            sampleChroma(chroma.buffer,chroma.rowStride,chroma.pixelStride,
                crop.left,crop.top,crop.width(),crop.height(),w,h,bytes,channel)
        }
    } else null
    val quad=detector.detect(y,uv,w,h,frame.imageInfo.rotationDegrees)?.quad ?: return null
    val ordered=Geometry.order(quad.map { Geometry.map(it,frame.imageInfo.rotationDegrees,1.0,1.0) }.toTypedArray())
    return measure(y,w,h,quad).copy(quad=ordered)
}

internal data class CameraViewport(val aspect:Double,val rotation:Int)

internal fun cameraViewport(width:Int,height:Int,rotation:Int):CameraViewport? =
    if(width>0 && height>0) CameraViewport(width.toDouble()/height,rotation) else null

internal fun overlayOffset(horizontal:Double,vertical:Double,width:Float,height:Float)=
    Offset(horizontal.toFloat()*width,vertical.toFloat()*height)

@Composable
internal fun Live(modifier:Modifier,torch:Boolean,
    observe:(Reading?,Long)->Unit,ready:(ImageCapture?,Boolean,Boolean)->Unit,fail:()->Unit){
    val latest by rememberUpdatedState(observe)
    val owner=LocalLifecycleOwner.current
    var compatible by remember { mutableStateOf(false) }
    var view by remember { mutableStateOf<PreviewView?>(null) }
    var viewport by remember { mutableStateOf<CameraViewport?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var corners by remember { mutableStateOf<Array<Pt>?>(null) }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
      Box(modifier,propagateMinConstraints=true){
        AndroidView(factory={ ctx ->
            PreviewView(ctx).apply {
                implementationMode=if(compatible) PreviewView.ImplementationMode.COMPATIBLE
                    else PreviewView.ImplementationMode.PERFORMANCE
                scaleType=PreviewView.ScaleType.FILL_CENTER
                addOnLayoutChangeListener { target,left,top,right,bottom,_,_,_,_ ->
                    viewport=target.display?.let { cameraViewport(right-left,bottom-top,it.rotation) }
                }
                view=this
            }
        },modifier=Modifier.fillMaxSize())
        Canvas(Modifier.matchParentSize()){
            corners?.let { q ->
                fun offset(point:Pt)=overlayOffset(point.x,point.y,size.width,size.height)
                val cyan=Color(0xFF75FAFF)
                for(i in q.indices){
                    val start=offset(q[i])
                    val end=offset(q[(i+1)%4])
                    drawLine(cyan.copy(alpha=.15f),start,end,10.dp.toPx())
                    drawLine(cyan.copy(alpha=.32f),start,end,5.dp.toPx())
                    drawLine(cyan,start,end,1.8.dp.toPx())
                    drawCircle(cyan.copy(alpha=.24f),12.dp.toPx(),start)
                    drawCircle(cyan,6.dp.toPx(),start)
                    drawCircle(Color.White,3.dp.toPx(),start)
                }
            }
        }
      }
    }
    val v=view?:return
    LaunchedEffect(torch,camera){
        val current=camera ?: return@LaunchedEffect
        if(current.cameraInfo.hasFlashUnit()){
            val result=current.cameraControl.enableTorch(torch)
            result.addListener({
                if(camera===current && !result.isCancelled){
                    try { result.get() } catch(_:Exception){ fail() }
                }
            },ContextCompat.getMainExecutor(v.context))
        }
    }
    DisposableEffect(v){
        val manager=v.context.getSystemService(android.content.Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager
        val listener=object:android.hardware.display.DisplayManager.DisplayListener {
            override fun onDisplayAdded(id:Int) {}
            override fun onDisplayRemoved(id:Int) {}
            override fun onDisplayChanged(id:Int){
                val display=v.display ?: return
                if(id==display.displayId)viewport=cameraViewport(v.width,v.height,display.rotation)
            }
        }
        manager.registerDisplayListener(listener,android.os.Handler(android.os.Looper.getMainLooper()))
        onDispose { manager.unregisterDisplayListener(listener) }
    }
    val geometry=viewport?:return
    val modelVersion by DetectorModels.version.collectAsState()
    DisposableEffect(owner,v,geometry,compatible,modelVersion){
        // Some Camera2 providers display SurfaceView frames but never report
        // STREAMING. Retry with TextureView once, without enabling a blind shutter.
        v.implementationMode=if(compatible) PreviewView.ImplementationMode.COMPATIBLE
            else PreviewView.ImplementationMode.PERFORMANCE
        val main=ContextCompat.getMainExecutor(v.context)
        val provider=try { ProcessCameraProvider.getInstance(v.context) }
        catch(_:Exception) { fail(); return@DisposableEffect onDispose {} }
        catch(_:LinkageError) { fail(); return@DisposableEffect onDispose {} }
        val preview=Preview.Builder().setTargetRotation(geometry.rotation).build().apply { setSurfaceProvider(v.surfaceProvider) }
        val capture=ImageCapture.Builder().setTargetRotation(geometry.rotation).setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setJpegQuality(97).build()
        val analysis=ImageAnalysis.Builder().setTargetRotation(geometry.rotation)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        val tracker=PreviewCorners()
        // Only this analyzer posts to this Handler. A blocked UI retains at most
        // one pending reading, never a camera buffer or an ImageProxy.
        val overlays = android.os.Handler(android.os.Looper.getMainLooper())
        val clearOverlay = Runnable { tracker.reset(); corners=null }
        val executor=Executors.newSingleThreadExecutor { task -> Thread(task,"AraVision-Analyzer") }
        val detector=lazy { documentDetector(v.context.applicationContext.filesDir) }
        var nextFrame=0L
        var active=true
        var streaming=false
        val retryPreview=Runnable {
            if(active && !streaming && owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)){
                if(!compatible) compatible=true else fail()
            }
        }
        val observer=androidx.lifecycle.Observer<CameraState> { state ->
            if(active && state.error!=null) fail()
        }
        val stream=androidx.lifecycle.Observer<PreviewView.StreamState> { state ->
            val current=camera
            if(active && current!=null){
                streaming=state==PreviewView.StreamState.STREAMING
                v.removeCallbacks(retryPreview)
                if(!streaming) {
                    overlays.removeCallbacksAndMessages(null)
                    clearOverlay.run()
                    v.postDelayed(retryPreview,if(compatible) 8000L else 3500L)
                }
                ready(capture,current.cameraInfo.hasFlashUnit(),streaming)
            }
        }
        var bound:ProcessCameraProvider?=null
        provider.addListener({
            if(active)try {
                val group=UseCaseGroup.Builder().setViewPort(requireNotNull(v.viewPort))
                    .addUseCase(preview).addUseCase(capture).addUseCase(analysis).build()
                val p=provider.get()
                check(p.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA))
                bound=p
                val cam=p.bindToLifecycle(owner,CameraSelector.DEFAULT_BACK_CAMERA,group)
                camera=cam
                cam.cameraInfo.cameraState.observe(owner,observer)
                v.postDelayed(retryPreview,if(compatible) 8000L else 3500L)
                v.previewStreamState.observe(owner,stream)
                analysis.setAnalyzer(executor){ frame ->
                    try {
                        val start=SystemClock.elapsedRealtimeNanos()
                        if(start<nextFrame)return@setAnalyzer
                        nextFrame=start+100_000_000L
                        val q=analyze(frame,detector.value)
                        val elapsed=SystemClock.elapsedRealtimeNanos()-start
                        if(BuildConfig.DEBUG && android.util.Log.isLoggable("AraVisionCV",android.util.Log.DEBUG))
                            android.util.Log.d("AraVisionCV","analysis_ns=$elapsed")
                        overlays.removeCallbacksAndMessages(null)
                        overlays.post {
                            if(active && streaming && owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)){
                                val remaining = overlayLifetimeMs(start, SystemClock.elapsedRealtimeNanos())
                                if(remaining > 0L) {
                                    corners=tracker.update(q, start/1_000_000L)
                                    if (corners != null) overlays.postDelayed(clearOverlay, remaining)
                                    latest(q,start/1_000_000L)
                                } else clearOverlay.run()
                            }
                        }
                    } catch(e:Exception){
                        overlays.removeCallbacksAndMessages(null)
                        overlays.post { if(active) clearOverlay.run() }
                    } catch(_:LinkageError){
                        overlays.removeCallbacksAndMessages(null)
                        overlays.post { if(active) clearOverlay.run() }
                    } finally { frame.close() }
                }
            } catch(e:Exception){ fail() }
            catch(_:LinkageError){ fail() }
        },main)
        onDispose {
            active=false
            v.removeCallbacks(retryPreview)
            v.previewStreamState.removeObserver(stream)
            camera?.cameraInfo?.cameraState?.removeObserver(observer)
            corners=null
            analysis.clearAnalyzer()
            overlays.removeCallbacksAndMessages(null)
            executor.execute { if(detector.isInitialized()) detector.value.release() }
            executor.shutdown()
            bound?.unbind(preview,capture,analysis)
            camera=null
            ready(null,false,false)
        }
    }
}
