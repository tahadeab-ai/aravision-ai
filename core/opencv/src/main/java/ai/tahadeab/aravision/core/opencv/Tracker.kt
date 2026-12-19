package ai.tahadeab.aravision.core.opencv

import ai.tahadeab.aravision.core.opencv.Geometry.Pt

class Tracker {
    var smooth:Array<Pt>?=null
    var reference:Array<Pt>?=null
    var since=0L
    var last=0L
    var fired=false
    private var captured:Array<Pt>?=null
    fun update(q:Array<Pt>?, enabled:Boolean,now:Long):Boolean {
        if(q==null){
            if(now-last>450) fired=false
            if(now-last>200) smooth=null
            reference=null
            return false
        }
        val previousShot=captured
        if(fired && previousShot!=null && q.indices.count { previousShot[it].distance(q[it])>.12 }>=3) {
            fired=false
            reference=null
        }
        val prev=smooth
        val anchor=reference
        if(now-last>500 || anchor==null || q.indices.any { anchor[it].distance(q[it])>.024 }){
            since=now
            reference=q
        }
        // Reset all corners together on motion or a gap.
        val gap=now-last
        last=now
        smooth=if(prev==null || gap>250 || q.indices.any { prev[it].distance(q[it])>.08 })q else Array(4){ i ->
            val p=prev[i]
            val t=q[i]
            Pt(.65*p.x+.35*t.x,.65*p.y+.35*t.y)
        }
        if(Geometry.area(smooth!!)<=0) smooth=q
        if(!enabled) since=now
        if(!enabled || fired || now-since<1500)return false
        captured=q.copyOf()
        fired=true
        return true
    }
}

