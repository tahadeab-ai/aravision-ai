package ai.tahadeab.aravision.feature.scanner

import ai.tahadeab.aravision.core.opencv.Geometry
import ai.tahadeab.aravision.core.opencv.Geometry.Pt
import ai.tahadeab.aravision.core.opencv.QualityAdvisor
import kotlin.math.abs
import kotlin.math.roundToInt

// The expiry budget includes inference and delivery to the main thread.
internal fun overlayLifetimeMs(startNanos: Long, nowNanos: Long): Long {
    val age = nowNanos - startNanos
    return if (age in 0L until 350_000_000L) (350_000_000L - age) / 1_000_000L else 0L
}

internal enum class Phase { SEARCHING, DETECTED, STABILIZING, READY, CAPTURING, PROCESSING, COOLDOWN, RECOVERY }

internal data class Thresholds(
    val area:Double=.16, val margin:Double=.018, val confidence:Double=.65,
    val exposure:IntRange=65..238, val sharpness:Double=5.0, val motion:Double=9.0,
    val drift:Double=.018, val frames:Int=6, val holdMs:Long=600,
    val gapMs:Long=350, val timeoutMs:Long=4500, val cooldownMs:Long=1500,
    val removalMs:Long=800
)

internal data class Reading(val quad:Array<Pt>,val confidence:Double,val exposure:Int,
                            val sharpness:Double,val patch:IntArray,
                            val weakestEdge:Double=confidence, val perspective:Double=1.0,
                            val light:QualityAdvisor.Lighting=QualityAdvisor.lighting(patch)) {
    // Rank recent eligible frames by measured detail and boundary support.
    // This is a relative quality score, never a detector probability.
    val quality: Double get() = sharpness * confidence * (1.0 - light.clipping)
}

internal enum class Guidance { CORNERS, CLOSER, LEVEL, LIGHT, GLARE, SHADOW, STEADY }

internal fun Reading.guidance(t: Thresholds): Guidance? {
    val visible = t.margin..(1-t.margin)
    return when {
        quad.size != 4 || !Geometry.validCrop(quad) || quad.any { it.x !in visible || it.y !in visible } -> Guidance.CORNERS
        Geometry.area(quad) < t.area -> Guidance.CLOSER
        exposure < t.exposure.first -> Guidance.LIGHT
        exposure > t.exposure.last || light.localizedGlare -> Guidance.GLARE
        light.shadow -> Guidance.SHADOW
        !perspective.isFinite() || perspective !in 1.0..1.85 -> Guidance.LEVEL
        confidence !in t.confidence..1.0 || weakestEdge !in .25..1.0 -> Guidance.CORNERS
        patch.size != 256 || patch.any { it !in 0..255 } || !sharpness.isFinite() || sharpness < t.sharpness -> Guidance.STEADY
        else -> null
    }
}

// Sample 64 edge normals and a 16x16 interior grid on the existing low-resolution Y plane.
// Confidence is the fraction of supported boundary samples, not a model probability.
internal fun measure(y:ByteArray,w:Int,h:Int,q:Array<Pt>):Reading {
    fun pixel(x:Double,v:Double)=y[v.roundToInt().coerceIn(0,h-1)*w+x.roundToInt().coerceIn(0,w-1)].toInt() and 255
    val sideLengths = DoubleArray(4)
    var weakest = 16
    var supported=0
    for(i in 0..3){
        val a=q[i]
        val b=q[(i+1)%4]
        val dx=(b.x-a.x)*w
        val dy=(b.y-a.y)*h
        sideLengths[i] = kotlin.math.hypot(dx,dy).coerceAtLeast(1.0)
        val scale=4.0/sideLengths[i]
        val before = supported
        for(j in 0..15){
            val x=a.x*w+dx*(j+.5)/16
            val v=a.y*h+dy*(j+.5)/16
            if(abs(pixel(x-dy*scale,v+dx*scale)-pixel(x+dy*scale,v-dx*scale))>=16) supported++
        }
        weakest = minOf(weakest, supported - before)
    }
    val perspective = (0..3).maxOf { sideLengths[it] / sideLengths[(it+2)%4] }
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
    return Reading(q,supported/64.0,patch.average().roundToInt(),detail/256.0,patch,weakest/16.0,perspective)
}

// Smooth the overlay only. Auto-capture must still see real motion and dropouts.
internal class PreviewCorners {
    private var previous: Array<Pt>? = null
    private var last = 0L
    fun reset() { previous = null; last = 0L }

    fun update(reading: Reading?, now: Long): Array<Pt>? {
        if (reading == null || reading.quad.size != 4 || !Geometry.validCrop(reading.quad) ||
            reading.confidence !in .25..1.0) {
            reset()
            return null
        }
        val current = reading.quad
        val prior = previous
        val gap = now - last
        last = now
        val motion = if (prior == null) 1.0 else current.indices.maxOf { current[it].distance(prior[it]) }
        val output = if (prior == null || gap !in 1L..250L || motion >= .055) current else {
            val gain = (.18 + .24 * reading.confidence + 9.0 * motion).coerceIn(.18, .90)
            Array(4) { i ->
                val p = prior[i]
                val q = current[i]
                Pt(p.x + gain * (q.x - p.x), p.y + gain * (q.y - p.y))
            }.takeIf { Geometry.validCrop(it) } ?: current
        }
        previous = output
        return output
    }
}

// Main-thread owned by Session. A ticket identifies exactly one CameraX callback.
internal class CaptureGate(private val t:Thresholds=Thresholds()){
    var phase=Phase.SEARCHING
        private set
    var guidance: Guidance? = null
        private set
    private var bestQuality = 0.0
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
        guidance=null
        bestQuality=0.0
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
        if(prior!=null && now<=prior){
            // Replayed timestamps cannot contribute to a hold or prove page removal.
            missing=null
            reset(if(locked) Phase.COOLDOWN else Phase.SEARCHING)
            return false
        }
        last=now
        if(prior!=null && now-prior>t.gapMs){
            attempt=null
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
        val issue = r.guidance(t)
        if(issue != null) {
            reset(Phase.DETECTED)
            guidance=issue
            return false
        }
        guidance=null
        val base=anchor
        val prev=previous
        if(base==null || prev==null || r.quad.indices.any { r.quad[it].distance(base.quad[it])>t.drift } ||
            r.patch.indices.sumOf { abs(r.patch[it]-prev.patch[it]) }>t.motion*r.patch.size){
            since=now
            count=0
            if (prev != null) guidance = Guidance.STEADY
            bestQuality = 0.0
            anchor=r
        }
        previous=r
        count++
        val stable=count>=t.frames && now-since>=t.holdMs
        // Never buffer image proxies. Wait for a fresh frame close to the recent
        // peak, decaying older peaks so a single noisy sample cannot stall capture.
        bestQuality = maxOf(r.quality, bestQuality * .88)
        val fire=stable && phase==Phase.READY && r.quality >= .80 * bestQuality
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
