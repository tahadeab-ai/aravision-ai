package ai.tahadeab.aravision.core.opencv

import android.graphics.Bitmap
import kotlinx.coroutines.*
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import ai.tahadeab.aravision.core.opencv.Geometry.Pt
import kotlin.math.*

enum class Preset { ORIGINAL, MAGIC_COLOR, GRAYSCALE, BW_HIGH_CONTRAST }

private class Pool {
    private val owned = mutableListOf<Mat>()
    fun <T:Mat> keep(mat:T):T { owned.add(mat); return mat }
    fun mat() = keep(Mat())
    fun release() = owned.asReversed().forEach { it.release() }
}
private val ready by lazy { OpenCVLoader.initLocal() }
private suspend fun <T> stage(block: Pool.()->T) = withContext(Dispatchers.Default) {
    check(ready)
    val pool = Pool()
    try { pool.block() } finally { pool.release() }
}

object Vision {
    val full get() = arrayOf(Pt(0.0,0.0),Pt(1.0,0.0),Pt(1.0,1.0),Pt(0.0,1.0))

    suspend fun detect(bytes:ByteArray,w:Int,h:Int) = stage {
        val gray = keep(Mat(h,w,CvType.CV_8UC1))
        gray.put(0,0,bytes)
        contours(gray)
    }

    suspend fun detect(bitmap:Bitmap) = stage {
        val rgba = mat()
        Utils.bitmapToMat(bitmap,rgba)
        val gray = mat()
        Imgproc.cvtColor(rgba,gray,Imgproc.COLOR_RGBA2GRAY)
        contours(gray)
    }

    private fun Pool.contours(gray:Mat):Array<Pt>? {
        val w=gray.cols().toDouble()
        val h=gray.rows().toDouble()
        val edges=mat()
        Imgproc.GaussianBlur(gray,edges,Size(5.0,5.0),0.0)
        Imgproc.Canny(edges,edges,45.0,135.0)
        val kernel=keep(Imgproc.getStructuringElement(Imgproc.MORPH_RECT,Size(5.0,5.0)))
        Imgproc.morphologyEx(edges,edges,Imgproc.MORPH_CLOSE,kernel)
        val list=mutableListOf<MatOfPoint>()
        var best:Array<Pt>?=null
        var score=.15
        val approx=keep(MatOfPoint2f())
        val curve=keep(MatOfPoint2f())
        try {
            Imgproc.findContours(edges,list,mat(),Imgproc.RETR_LIST,Imgproc.CHAIN_APPROX_SIMPLE)
            for (c in list) {
                if (Imgproc.contourArea(c)<.13*w*h) continue
                c.convertTo(curve,CvType.CV_32F)
                Imgproc.approxPolyDP(curve,approx,Imgproc.arcLength(curve,true)*.02,true)
                if (approx.total()!=4L) continue
                val q=Geometry.order(approx.toArray().map { Pt(it.x/w,it.y/h) }.toTypedArray())
                val area=Geometry.area(q)
                if (area>=score) { best=q; score=area }
            }
        } finally { list.forEach { it.release() } }
        return best
    }

    suspend fun render(source:Bitmap,q:Array<Pt>,preset:Preset,turns:Int,side:Pair<Int,Boolean>?=null) = stage {
        require(Geometry.area(q)>.001)
        val p=q.map { Pt(it.x*(source.width-1),it.y*(source.height-1)) }
        fun edge(a:Int,b:Int)=p[a].distance(p[b])
        val w=max(edge(0,1),edge(2,3)).roundToInt()+1
        val h=max(edge(0,3),edge(1,2)).roundToInt()+1
        require(w>=4 && h>=4 && w.toLong()*h<=32000000L)
        val from=keep(MatOfPoint2f(*p.map { Point(it.x,it.y) }.toTypedArray()))
        val to=keep(MatOfPoint2f(Point(),Point(w-1.0,0.0),Point(w-1.0,h-1.0),Point(0.0,h-1.0)))
        val transform=keep(Imgproc.getPerspectiveTransform(from,to))
        val raw=mat()
        Utils.bitmapToMat(source,raw)
        val warped=mat()
        Imgproc.warpPerspective(raw,warped,transform,Size(w.toDouble(),h.toDouble()))
        raw.release()
        val page=if(side==null) warped else {
            val range=Geometry.split(w,side.second)[side.first]
            keep(warped.colRange(range[0],range[1]))
        }
        var out=page
        if (preset!=Preset.ORIGINAL) {
            out=mat()
            val color=preset==Preset.MAGIC_COLOR
            Imgproc.cvtColor(page,out,if(color) Imgproc.COLOR_RGBA2RGB else Imgproc.COLOR_RGBA2GRAY)
            val bg=mat()
            val scale=min(1.0,900.0/max(out.cols(),out.rows()))
            Imgproc.resize(out,bg,Size(),scale,scale,Imgproc.INTER_AREA)
            val k=keep(Imgproc.getStructuringElement(Imgproc.MORPH_RECT,Size(9.0,9.0)))
            Imgproc.dilate(bg,bg,k)
            Imgproc.medianBlur(bg,bg,21)
            Imgproc.resize(bg,bg,out.size())
            Core.divide(out,bg,out,245.0)
            bg.release()
            if(color) {
                out.convertTo(out,-1,1.06,-7.0)
                Imgproc.cvtColor(out,out,Imgproc.COLOR_RGB2RGBA)
            } else if(preset==Preset.BW_HIGH_CONTRAST) {
                Imgproc.adaptiveThreshold(out,out,255.0,Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C,
                    Imgproc.THRESH_BINARY,31,12.0)
            }
        }
        if (turns!=0) {
            val rotated=mat()
            Core.rotate(out,rotated,when(turns){1->Core.ROTATE_90_CLOCKWISE;2->Core.ROTATE_180;else->Core.ROTATE_90_COUNTERCLOCKWISE})
            out=rotated
        }
        Bitmap.createBitmap(out.cols(),out.rows(),Bitmap.Config.ARGB_8888).also { Utils.matToBitmap(out,it) }
    }
}
