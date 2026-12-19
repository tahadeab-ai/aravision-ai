package ai.tahadeab.aravision.core.opencv

import org.junit.Test
import org.junit.Assert.*
import ai.tahadeab.aravision.core.opencv.Geometry.Pt

class TrackerTest {
    @Test fun bridgeBriefLossThenExpireAndReacquire(){
        val t=Tracker()
        t.update(q,false,100)
        t.update(null,false,200)
        assertNotNull(t.smooth)
        t.update(null,false,400)
        assertNull(t.smooth)
        t.update(q,false,500)
        val moved=q.copyOf()
        moved[0]=Pt(.24,.14)
        moved[1]=Pt(.83,.12)
        t.update(moved,false,600)
        assertEquals(.83,t.smooth!![1].x,1e-6)
    }
    private val q=arrayOf(Pt(.1,.1),Pt(.8,.1),Pt(.8,.8),Pt(.1,.8))
    @Test fun stableLockOnlyOnce(){
        val tracker=Tracker()
        for(t in 0L..1400L step 100L) assertFalse(tracker.update(q,true,t))
        assertTrue(tracker.update(q,true,1500))
        assertFalse(tracker.update(q,true,1700))
        assertFalse(tracker.update(null,true,2400))
        assertNull(tracker.smooth)
        for(t in 2500L..3900L step 100L)assertFalse(tracker.update(q,true,t))
        assertTrue(tracker.update(q,true,4000))
    }
    @Test fun newPageRequiresFreshLock() {
        val tracker=Tracker()
        for(t in 0L..1500L step 100L) tracker.update(q,true,t)
        assertTrue(tracker.fired)
        val shifted=q.map { Pt(it.x+.14,it.y) }.toTypedArray()
        for(t in 1600L..3000L step 100L) assertFalse(tracker.update(shifted,true,t))
        assertTrue(tracker.update(shifted,true,3100))
        assertFalse(tracker.update(shifted,true,3200))
    }
    @Test fun lowConfidenceResetsLock(){
        val tracker=Tracker()
        for(t in 0L..1400L step 100L)assertFalse(tracker.update(q,true,t))
        assertFalse(tracker.update(null,true,1500))
        for(t in 1600L..3000L step 100L)assertFalse(tracker.update(q,true,t))
        assertTrue(tracker.update(q,true,3100))
    }
    @Test fun movingOrDisabled(){
        val tracker=Tracker()
        for(t in 0L..2000L step 100L)assertFalse(tracker.update(q,false,t))
        for(t in 2100L..3300L step 100L)assertFalse(tracker.update(q,true,t))
        val moved=q.copyOf().apply { this[0]=Pt(.15,.1) }
        assertFalse(tracker.update(moved,true,3500))
        assertEquals(.1175,tracker.smooth!![0].x,1e-6)
    }
}
