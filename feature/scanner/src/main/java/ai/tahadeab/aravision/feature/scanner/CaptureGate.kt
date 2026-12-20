package ai.tahadeab.aravision.feature.scanner

import ai.tahadeab.aravision.core.opencv.Geometry
import ai.tahadeab.aravision.core.opencv.Geometry.Pt
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class Phase { SEARCHING, DETECTED, STABILIZING, READY, CAPTURING, PROCESSING, COOLDOWN, RECOVERY }

internal data class Thresholds(
    val area:Double=.16, val margin:Double=.018, val confidence:Double=.65,
    val exposure:IntRange=45..238, val sharpness:Double=5.0, val motion:Double=9.0,
    val drift:Double=.018, val frames:Int=6, val holdMs:Long=600,
    val gapMs:Long=350, val timeoutMs:Long=4500, val cooldownMs:Long=1500,
    val removalMs:Long=800
)

internal data class Reading(val quad:Array<Pt>,val confidence:Double,val exposure:Int,
                            val sharpness:Double,val patch:IntArray)

// Sample 64 edge normals and a 16x16 interior grid on the existing low-resolution Y plane.
// Confidence is the fraction of supported boundary samples, not a model probability.
internal fun measure(y:ByteArray,w:Int,h:Int,q:Array<Pt>):Reading {
    fun pixel(x:Double,v:Double)=y[v.roundToInt().coerceIn(0,h-1)*w+x.roundToInt().coerceIn(0,w-1)].toInt() and 255
    var supported=0
    for(i in 0..3){
        val a=q[i]
        val b=q[(i+1)%4]
        val dx=(b.x-a.x)*w
        val dy=(b.y-a.y)*h
        val scale=4.0/kotlin.math.hypot(dx,dy).coerceAtLeast(1.0)
        for(j in 0..15){
            val x=a.x*w+dx*(j+.5)/16
            val v=a.y*h+dy*(j+.5)/16
            if(abs(pixel(x-dy*scale,v+dx*scale)-pixel(x+dy*scale,v-dx*scale))>=16) supported++
        }
    }
    var detail=0
    val patch=IntArray(256){ i ->
        val u=(i%16+.5)/16
        val v=(i/16+.5)/16
        fun blend(a:Double,b:Double,c:Double,d:Double)=
            (a*(1-u)+b*u)*(1-v)+(d*(1-u)+c*u)*v
        val x=blend(q[0].x,q[1].x,q[2].x,q[3].x)*w
        val z=blend(q[0].y,q[1].y,q[2].y,q[3].y)*h
        val p=pixel(x,z)
        detail+=abs(4*p-pixel(x-1,z)-pixel(x+1,z)-pixel(x,z-1)-pixel(x,z+1))
        p
    }
    return Reading(q,supported/64.0,patch.average().roundToInt(),detail/256.0,patch)
}

// Main-thread owned by Session. A ticket identifies exactly one CameraX callback.
internal class CaptureGate(private val t:Thresholds=Thresholds()){
    var phase=Phase.SEARCHING
        private set
    private var ticket=0L
    private var last:Long?=null
    private var attempt:Long?=null
    private var since=0L
    private var count=0
    private var anchor:Reading?=null
    private var previous:Reading?=null
    private var until=0L
    private var locked=false
    private var missing:Long?=null

    val progress:Float get() = when(phase) {
        Phase.READY -> 1f
        Phase.STABILIZING -> minOf(
            count.toFloat()/t.frames.coerceAtLeast(1),
            ((last ?: since)-since).toFloat()/t.holdMs.coerceAtLeast(1)
        ).coerceIn(0f,1f)
        else -> 0f
    }

    private fun reset(next:Phase){
        phase=next
        count=0
        anchor=null
        previous=null
    }

    fun cancel(){
        if(phase==Phase.PROCESSING)return
        ticket++
        last=null
        attempt=null
        missing=null
        reset(if(locked) Phase.COOLDOWN else Phase.SEARCHING)
    }

    fun frame(r:Reading?,now:Long):Boolean {
        if(phase==Phase.CAPTURING || phase==Phase.PROCESSING)return false
        val prior=last
        if(prior!=null && now<=prior)return false
        last=now
        if(prior!=null && now-prior>t.gapMs){
            missing=null
            reset(if(locked) Phase.COOLDOWN else Phase.SEARCHING)
        }
        if(locked){
            if(r!=null)missing=null
            else if(missing==null)missing=now
            if(now<until || now-(missing?:now)<t.removalMs)return false
            locked=false
            missing=null
            reset(Phase.SEARCHING)
        }
        if(r==null){
            attempt=null
            reset(Phase.SEARCHING)
            return false
        }
        if(attempt==null)attempt=now
        if(now-requireNotNull(attempt)>=t.timeoutMs){
            reset(Phase.RECOVERY)
            return false
        }
        val visible=t.margin..(1-t.margin)
        if(Geometry.area(r.quad)<t.area || r.quad.any { it.x !in visible || it.y !in visible } ||
            r.confidence<t.confidence || r.exposure !in t.exposure || r.sharpness<t.sharpness){
            reset(Phase.DETECTED)
            return false
        }
        val base=anchor
        val prev=previous
        if(base==null || prev==null || r.quad.indices.any { r.quad[it].distance(base.quad[it])>t.drift } ||
            r.patch.indices.sumOf { abs(r.patch[it]-prev.patch[it]) }>t.motion*r.patch.size){
            since=now
            count=0
            anchor=r
        }
        previous=r
        count++
        val stable=count>=t.frames && now-since>=t.holdMs
        val fire=stable && phase==Phase.READY
        phase=when {
            stable -> Phase.READY
            count==1 -> Phase.DETECTED
            else -> Phase.STABILIZING
        }
        return fire
    }

    fun start(manual:Boolean):Long? {
        if(phase==Phase.CAPTURING || phase==Phase.PROCESSING || (!manual && phase!=Phase.READY))return null
        reset(Phase.CAPTURING)
        return ++ticket
    }
    fun saved(id:Long):Boolean {
        if(ticket!=id || phase!=Phase.CAPTURING)return false
        phase=Phase.PROCESSING
        return true
    }
    fun finish(id:Long,now:Long,success:Boolean){
        if(ticket!=id || (phase!=Phase.PROCESSING && phase!=Phase.CAPTURING))return
        attempt=null
        missing=null
        locked=success || locked
        until=now+t.cooldownMs
        reset(if(success) Phase.COOLDOWN else Phase.RECOVERY)
    }
}
