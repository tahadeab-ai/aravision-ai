package ai.tahadeab.aravision.feature.scanner

import ai.tahadeab.aravision.core.opencv.Geometry
import ai.tahadeab.aravision.core.opencv.Geometry.Pt

// Bounds live in EXIF-normalized source space. Keep the crop in source corner
// order because the renderer applies the requested rotation after perspective.
internal data class BookPage(val gutter:Double,val turns:Int,val right:Boolean) {
    init {
        require(gutter in 0.1..0.9 && turns in 0..3)
    }

    fun bounds():Array<Pt> {
        val l=if(right) gutter else 0.0
        val r=if(right) 1.0 else gutter
        val upright=arrayOf(Pt(l,0.0),Pt(r,0.0),Pt(r,1.0),Pt(l,1.0))
        return Array(4){ Geometry.rotate(upright[(it+turns)%4],(4-turns)%4*90) }
    }
}

internal fun bookOrder(gutter:Double,turns:Int,rtl:Boolean)=
    listOf(BookPage(gutter,turns,rtl),BookPage(gutter,turns,!rtl))
