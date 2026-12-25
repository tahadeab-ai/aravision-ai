package ai.tahadeab.aravision.core.opencv

import android.graphics.Bitmap
import java.io.File
import java.security.MessageDigest
import org.opencv.android.OpenCVLoader
import org.opencv.core.*
import org.opencv.imgproc.Imgproc

data class DetectionResult(val quad:Array<Geometry.Pt>, val detector:String)

// UV contains one interleaved U,V pair per sampled pixel. Output remains in
// sensor coordinates. CameraX applies the viewport rotation exactly once.
interface DocumentDetector {
    val id:String
    fun isReady():Boolean
    fun detect(yPlane:ByteArray,uvPlane:ByteArray?,width:Int,height:Int,rotationDeg:Int):DetectionResult?
    fun release() {}
}

// Sample a sparse grid first. Uniform chroma cannot provide a page boundary.
internal fun chromaVaries(uv:ByteArray):Boolean {
    var lo=Int.MAX_VALUE
    var hi=Int.MIN_VALUE
    for(i in 0 until uv.size-1 step 22) {
        val value=kotlin.math.abs((uv[i].toInt() and 255)-128)+
            kotlin.math.abs((uv[i+1].toInt() and 255)-128)
        lo=minOf(lo,value)
        hi=maxOf(hi,value)
        if(hi-lo>=12)return true
    }
    return false
}

class OpenCvDocumentDetector:DocumentDetector {
    override val id="opencv"
    private val available by lazy { runCatching { OpenCVLoader.initLocal() }.getOrDefault(false) }
    override fun isReady()=available
    override fun detect(yPlane:ByteArray,uvPlane:ByteArray?,width:Int,height:Int,rotationDeg:Int):DetectionResult? {
        if(!available || width<16 || height<16 || yPlane.size!=width*height)return null
        val gray=Mat(height,width,CvType.CV_8UC1)
        try {
            gray.put(0,0,yPlane)
            val luma=Detector.detect(gray)
            val color=if(uvPlane!=null && uvPlane.size==2*yPlane.size && chromaVaries(uvPlane)) {
                val saturation=ByteArray(yPlane.size) { i ->
                    val u=(uvPlane[2*i].toInt() and 255)-128
                    val v=(uvPlane[2*i+1].toInt() and 255)-128
                    minOf(255,2*(kotlin.math.abs(u)+kotlin.math.abs(v))).toByte()
                }
                gray.put(0,0,saturation)
                Detector.detect(gray)
            } else null
            val best=if(color!=null && (luma==null || Geometry.area(color)>Geometry.area(luma)*1.12)) color else luma
            return best?.let { DetectionResult(it,id) }
        } finally { gray.release() }
    }
}

// Supplied only by a trusted, independently authenticated edge-modelops-registry
// revision. Hashes from the same writable directory as the weights are never trusted.
data class DetectorPins(val param:String,val bin:String, val paramBytes:Long?=null, val binBytes:Long?=null)
fun interface DetectorRegistry { fun approvedPins(model:String):DetectorPins? }

internal fun verifiedModel(file:File,expected:String, bytes:Long?=null):Boolean {
    if(bytes!=null && file.length()!=bytes)return false
    if(!expected.matches(Regex("[a-f0-9]{64}")) || !file.isFile ||
        file.canonicalFile!=file.absoluteFile || file.length() !in 1..64000000L)return false
    val digest=MessageDigest.getInstance("SHA-256")
    file.inputStream().buffered().use { input ->
        val buf=ByteArray(65536)
        while(true){
            val n=input.read(buf)
            if(n<0)break
            digest.update(buf,0,n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }==expected
}

class NcnnYoloSegDetector(filesDir:File,registry:DetectorRegistry):DocumentDetector {
    override val id="yolo11n_doc_seg"
    private var handle=0L
    companion object {
        private val activeLock = Any()
        private val activeInstances = java.util.Collections.newSetFromMap(
            java.util.WeakHashMap<NcnnYoloSegDetector, Boolean>()
        )

        /**
         * Single-Model-In-Memory enforcement: genuinely closes every live active
         * C++ NCNN detector instance before spawning AraDegDoc VLM (`libllama_mtmd.so`).
         */
        fun releaseActive(): Int {
            val snapshot = synchronized(activeLock) {
                activeInstances.toList().also { activeInstances.clear() }
            }
            var released = 0
            for (detector in snapshot) {
                if (detector.isReady()) {
                    detector.release()
                    released++
                }
            }
            return released
        }
    }
    init {
        try {
            val pins=registry.approvedPins(id)
            val dir=File(filesDir.canonicalFile,"models/detector")
            val param=File(dir,"$id.param")
            val bin=File(dir,"$id.bin")
            if(pins!=null && verifiedModel(param,pins.param,pins.paramBytes) && verifiedModel(bin,pins.bin,pins.binBytes) &&
                OpenCVLoader.initLocal()){
                System.loadLibrary("aradetector")
                handle=create(param.path,bin.path)
                if(handle!=0L) synchronized(activeLock) { activeInstances.add(this) }
            }
        } catch(_:Exception) { handle=0 } catch(_:LinkageError) { handle=0 }
    }
    private external fun create(param:String,bin:String):Long
    private external fun infer(handle:Long,y:ByteArray,uv:ByteArray?,w:Int,h:Int,rotation:Int):ByteArray?
    private external fun destroy(handle:Long)
    @Synchronized override fun isReady()=handle!=0L
    @Synchronized override fun release(){
        synchronized(activeLock) { activeInstances.remove(this) }
        if(handle!=0L){ destroy(handle); handle=0 }
    }
    @Synchronized override fun detect(yPlane:ByteArray,uvPlane:ByteArray?,width:Int,height:Int,rotationDeg:Int):DetectionResult? {
        if(!isReady())return null
        val mask=infer(handle,yPlane,uvPlane,width,height,rotationDeg) ?: return null
        val binary=Mat(80,80,CvType.CV_8UC1)
        val contours=mutableListOf<MatOfPoint>()
        val hierarchy=Mat()
        val curve=MatOfPoint2f()
        val poly=MatOfPoint2f()
        try {
            binary.put(0,0,mask)
            Imgproc.findContours(binary,contours,hierarchy,Imgproc.RETR_EXTERNAL,Imgproc.CHAIN_APPROX_SIMPLE)
            val largest=contours.maxByOrNull { Imgproc.contourArea(it) } ?: return null
            if(Imgproc.contourArea(largest)<512)return null
            val hullIdx=MatOfInt()
            val hullPoints=try {
                Imgproc.convexHull(largest,hullIdx)
                val srcPts=largest.toArray()
                hullIdx.toArray().map { srcPts[it] }.toTypedArray()
            } finally { hullIdx.release() }
            val hullCurve=MatOfPoint2f(*hullPoints)
            try {
                val peri=Imgproc.arcLength(hullCurve,true)
                var bestQuad:Array<Point>?=null
                for(eps in doubleArrayOf(0.015,0.02,0.025,0.035,0.045,0.06,0.08)) {
                    Imgproc.approxPolyDP(hullCurve,poly,peri*eps,true)
                    if(poly.total()==4L) {
                        bestQuad=poly.toArray()
                        break
                    }
                }
                val points=bestQuad ?: Array(4){Point()}.also { Imgproc.minAreaRect(hullCurve).points(it) }
                val rawQuad=Geometry.order(points.map { Geometry.Pt((it.x/79).coerceIn(0.0,1.0),(it.y/79).coerceIn(0.0,1.0)) }.toTypedArray())
                val refined=refineCornersWithGradient(rawQuad,yPlane,width,height)
                return if(Geometry.validCrop(refined))DetectionResult(refined,id)
                    else if(Geometry.validCrop(rawQuad))DetectionResult(rawQuad,id)
                    else null
            } finally { hullCurve.release() }
        } finally {
            contours.forEach { it.release() }
            hierarchy.release(); curve.release(); poly.release(); binary.release()
        }
    }
}

internal class FallbackDetector(private val primary:DocumentDetector,private val fallback:DocumentDetector):DocumentDetector {
    override val id get()=if(primary.isReady())primary.id else fallback.id
    override fun isReady()=primary.isReady() || fallback.isReady()
    override fun detect(yPlane:ByteArray,uvPlane:ByteArray?,width:Int,height:Int,rotationDeg:Int):DetectionResult? {
        if(primary.isReady())try {
            primary.detect(yPlane,uvPlane,width,height,rotationDeg)?.let { return it }
        } catch(_:Exception) { primary.release() } catch(_:LinkageError) { primary.release() }
        return fallback.detect(yPlane,uvPlane,width,height,rotationDeg)
    }
    override fun release(){ try { primary.release() } finally { fallback.release() } }
}

fun documentDetector(filesDir:File,registry:DetectorRegistry=DetectorModels):DocumentDetector =
    FallbackDetector(NcnnYoloSegDetector(filesDir,registry),OpenCvDocumentDetector())

fun DocumentDetector.detectBitmap(bitmap:Bitmap):Array<Geometry.Pt>? {
    val w=bitmap.width
    val h=bitmap.height
    val pixels=IntArray(w*h)
    bitmap.getPixels(pixels,0,w,0,0,w,h)
    val y=ByteArray(w*h)
    val uv=ByteArray(w*h*2)
    pixels.forEachIndexed { i,p ->
        val r=(p shr 16) and 255
        val g=(p shr 8) and 255
        val b=p and 255
        y[i]=((77*r+150*g+29*b) shr 8).toByte()
        uv[2*i]=(128+((-43*r-85*g+128*b) shr 8)).coerceIn(0,255).toByte()
        uv[2*i+1]=(128+((128*r-107*g-21*b) shr 8)).coerceIn(0,255).toByte()
    }
    return detect(y,uv,w,h,0)?.quad
}

// Local gradient-edge refinement snaps coarse 80x80 mask corners toward crisp page edges.
internal fun refineCornersWithGradient(
    quad:Array<Geometry.Pt>,
    yPlane:ByteArray,
    width:Int,
    height:Int,
    radiusPx:Int=8
):Array<Geometry.Pt> {
    if(width<32 || height<32 || yPlane.size!=width*height) return quad
    return Array(quad.size) { idx ->
        val cx=(quad[idx].x*(width-1)).toInt().coerceIn(radiusPx+1,width-radiusPx-2)
        val cy=(quad[idx].y*(height-1)).toInt().coerceIn(radiusPx+1,height-radiusPx-2)
        var bestX=cx
        var bestY=cy
        var bestScore=-1
        for(dy in -radiusPx..radiusPx) {
            val y=cy+dy
            val row=y*width
            for(dx in -radiusPx..radiusPx) {
                val x=cx+dx
                val gx=kotlin.math.abs((yPlane[row+x+1].toInt() and 255)-(yPlane[row+x-1].toInt() and 255))
                val gy=kotlin.math.abs((yPlane[row+width+x].toInt() and 255)-(yPlane[row-width+x].toInt() and 255))
                val score=gx+gy
                if(score>bestScore) {
                    bestScore=score
                    bestX=x
                    bestY=y
                }
            }
        }
        if(bestScore>=28) Geometry.Pt(bestX.toDouble()/(width-1),bestY.toDouble()/(height-1)) else quad[idx]
    }
}
