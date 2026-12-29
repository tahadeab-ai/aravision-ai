package ai.tahadeab.aravision.feature.scanner

import ai.tahadeab.aravision.core.opencv.Geometry.Pt
import org.junit.Assert.*
import org.junit.Test

class CaptureGateTest {
    private fun page(x:Double=.1)=arrayOf(Pt(x,.1),Pt(.9,.1),Pt(.9,.9),Pt(x,.9))
    private val good=Reading(page(),.9,160,12.0,IntArray(256){160})
    private val gate=CaptureGate()

    @Test fun progressTracksHoldAndResetsWhenPageDisappears(){
        gate.frame(good,0)
        gate.frame(good,150)
        gate.frame(good,300)
        assertEquals(.5f,gate.progress,.001f)
        gate.frame(null,400)
        assertEquals(0f,gate.progress,0f)
        ready(500)
        assertEquals(1f,gate.progress,0f)
    }

    @Test fun corruptReadingsInvalidateReadinessAndPreview() {
        for (invalid in listOf(good.copy(weakestEdge=Double.NaN), good.copy(confidence=Double.NaN),
            good.copy(perspective=Double.NaN), good.copy(patch=IntArray(257)),
            good.copy(quad=arrayOf(Pt(.1,.1),Pt(.9,.1),Pt(.3,.3),Pt(.1,.9))))) {
            gate.cancel()
            ready()
            assertFalse(gate.frame(invalid, 750))
            assertNull(gate.start(false))
        }
        val corners=PreviewCorners()
        assertNotNull(corners.update(good, 0))
        assertNull(corners.update(good.copy(quad=emptyArray()), 100))
        assertNull(corners.update(good.copy(confidence=Double.NaN), 200))
    }

    private fun ready(start:Long=0){
        for(i in 0..6){
            assertFalse(gate.frame(good,start+i*100L))
            assertEquals(when(i){
                0 -> Phase.DETECTED
                6 -> Phase.READY
                else -> Phase.STABILIZING
            },gate.phase)
        }
        assertTrue(gate.frame(good,start+700))
    }

    @Test fun oneOwnerThroughProcessingAndRemoval(){
        ready()
        val id=requireNotNull(gate.start(false))
        assertEquals(Phase.CAPTURING,gate.phase)
        assertNull(gate.start(true))
        assertFalse(gate.frame(good,800))
        assertTrue(gate.saved(id))
        assertFalse(gate.saved(id))
        gate.cancel()
        assertEquals(Phase.PROCESSING,gate.phase)
        assertNull(gate.start(true))
        gate.finish(id,900,true)
        gate.cancel()
        for(i in 10..40)assertFalse(gate.frame(good,i*100L))
        assertEquals(Phase.COOLDOWN,gate.phase)
        for(i in 41..47)assertFalse(gate.frame(null,i*100L))
        assertFalse(gate.frame(good,4800))
        assertEquals(Phase.COOLDOWN,gate.phase)
        for(i in 49..57)assertFalse(gate.frame(null,i*100L))
        assertEquals(Phase.SEARCHING,gate.phase)
        ready(5800)
    }

    @Test fun removalCannotShortenCooldown(){
        val id=requireNotNull(gate.start(true))
        assertTrue(gate.saved(id))
        gate.finish(id,0,true)
        for(i in 0..14)assertFalse(gate.frame(null,i*100L))
        assertEquals(Phase.COOLDOWN,gate.phase)
        gate.frame(null,1500)
        assertEquals(Phase.SEARCHING,gate.phase)
    }

    @Test fun cancelledCallbacksCannotCompleteNewRequest(){
        ready()
        gate.cancel()
        assertNull(gate.start(false))
        val old=requireNotNull(gate.start(true))
        gate.cancel()
        val current=requireNotNull(gate.start(true))
        assertFalse(gate.saved(old))
        gate.finish(old,1000,false)
        assertTrue(gate.saved(current))
        gate.finish(current,1100,false)
        assertEquals(Phase.RECOVERY,gate.phase)
        assertNotNull(gate.start(true))
    }

    @Test fun poorQualityNeverFiresAndManualRemainsAvailable(){
        val crossed=page().apply { val a=this[1];this[1]=this[2];this[2]=a }
        for(bad in listOf(good.copy(quad=crossed),good.copy(quad=page(.005)),
            good.copy(quad=page(.85)),good.copy(confidence=.4),good.copy(sharpness=1.0),
            good.copy(exposure=15),good.copy(exposure=250))){
            gate.cancel()
            for(i in 0..50)assertFalse(gate.frame(bad,i*100L))
            assertEquals(Phase.RECOVERY,gate.phase)
            assertNull(gate.start(false))
            assertNotNull(gate.start(true))
        }
    }

    @Test fun motionJitterAndSlowDriftTimeOut(){
        for(kind in 0..2){
            gate.cancel()
            for(i in 0..50){
                val r=when(kind){
                    0 -> good.copy(quad=page(.1+.05*(i%2)))
                    1 -> good.copy(patch=IntArray(256){160+30*(i%2)})
                    else -> good.copy(quad=page(.1+.005*i))
                }
                assertFalse(gate.frame(r,i*100L))
            }
            assertEquals(Phase.RECOVERY,gate.phase)
            gate.frame(null,5100)
            ready(5200)
        }
    }

    @Test fun gapDropoutAndDuplicateTimeBreakReadiness(){
        ready()
        assertFalse(gate.frame(good,700))
        assertFalse(gate.frame(good,1200))
        assertEquals(Phase.DETECTED,gate.phase)
        gate.frame(null,1300)
        ready(1400)
    }

    @Test fun overlayBudgetIncludesInferenceAndQueueTime(){
        val start = 1_000_000_000L
        assertEquals(350L, overlayLifetimeMs(start, start))
        assertEquals(10L, overlayLifetimeMs(start, start + 340_000_000L))
        assertEquals(0L, overlayLifetimeMs(start, start + 350_000_000L))
        assertEquals(0L, overlayLifetimeMs(start, start - 1L))
    }

    @Test fun replayInvalidatesReadyAndLongPauseStartsFreshHold(){
        ready()
        assertFalse(gate.frame(good,700))
        assertNull(gate.start(false))
        ready(6000)
    }

    @Test fun replayCannotProveRemovalDuringCooldown(){
        val id = requireNotNull(gate.start(true))
        assertTrue(gate.saved(id))
        gate.finish(id,0,true)
        for(i in 0..14) gate.frame(null,i*100L)
        gate.frame(null,1300L)
        gate.frame(null,1500L)
        assertEquals(Phase.COOLDOWN,gate.phase)
        for(i in 16..23) gate.frame(null,i*100L)
        assertEquals(Phase.SEARCHING,gate.phase)
    }

    @Test fun boundaryAndLumaMeasurements(){
        val pixels=ByteArray(200*200){ i ->
            if(i%200 in 20..179 && i/200 in 20..179)180.toByte() else 20
        }
        val blank=measure(pixels,200,200,page())
        assertEquals(1.0,blank.confidence,.001)
        assertEquals(180,blank.exposure)
        assertEquals(0.0,blank.sharpness,.001)
        for(i in pixels.indices)if(i%200 in 25..174 && i/200 in 25..174 && i%2==0)pixels[i]=80
        assertTrue(measure(pixels,200,200,page()).sharpness>5)
        assertEquals(0.0,measure(ByteArray(40000),200,200,page()).confidence,.001)
    }

    @Test fun qualityGuidanceAndBestRecentFrame() {
        val thresholds = Thresholds()
        assertEquals(Guidance.CLOSER, good.copy(quad=page(.85)).guidance(thresholds))
        assertEquals(Guidance.CORNERS, good.copy(weakestEdge=.05).guidance(thresholds))
        assertEquals(Guidance.LEVEL, good.copy(perspective=2.0).guidance(thresholds))
        assertEquals(Guidance.LIGHT, good.copy(exposure=50).guidance(thresholds))
        assertEquals(Guidance.GLARE, good.copy(exposure=250).guidance(thresholds))
        assertEquals(Guidance.STEADY, good.copy(sharpness=2.0).guidance(thresholds))
        val lowDetail = good.copy(sharpness=6.0)
        for(i in 0..6) assertFalse(gate.frame(good,i*100L))
        assertFalse(gate.frame(lowDetail,700))
        assertTrue(gate.frame(good,800))
    }

    @Test fun previewSmoothsJitterButNeverHidesRapidMotionOrDropouts() {
        val preview = PreviewCorners()
        assertSame(good.quad, preview.update(good, 0))
        val next = good.copy(quad = page(.11))
        val filtered = requireNotNull(preview.update(next,100))
        assertTrue(filtered[0].x > .10 && filtered[0].x < .11)
        val moving = good.copy(quad = page(.25))
        assertSame(moving.quad, preview.update(moving,200))
        assertNull(preview.update(null,300))
        assertSame(next.quad, preview.update(next,400))
        assertSame(good.quad, preview.update(good,800))
        assertNull(preview.update(good.copy(confidence=.1),900))
    }

    @Test fun pageOnlySamplesFlagUnevenLightingAndUnsupportedEdges() {
        val y=ByteArray(200*200) { i ->
            val x=i%200
            val row=i/200
            when {
                row !in 20..179 || x !in 20..179 -> 20
                x < 100 -> 80
                else -> 205.toByte()
            }
        }
        val shadow = measure(y,200,200,page())
        assertEquals(Guidance.SHADOW,shadow.guidance(Thresholds()))
        for(i in y.indices) if(i%200 in 20..99 && i/200 in 20..179) y[i]=255.toByte()
        assertEquals(Guidance.GLARE,measure(y,200,200,page()).guidance(Thresholds()))
        for(i in y.indices) if(i/200 < 20) y[i]=y[25*200+i%200]
        assertEquals(0.0,measure(y,200,200,page()).weakestEdge,.001)
    }
}
