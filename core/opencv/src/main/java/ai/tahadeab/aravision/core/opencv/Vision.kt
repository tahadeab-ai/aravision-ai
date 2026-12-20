package ai.tahadeab.aravision.core.opencv

import android.graphics.Bitmap
import kotlinx.coroutines.*
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import ai.tahadeab.aravision.core.opencv.Geometry.Pt
import kotlin.math.*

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
        Detector.detect(gray)
    }

    suspend fun detect(bitmap:Bitmap) = stage {
        val rgba = mat()
        Utils.bitmapToMat(bitmap,rgba)
        val gray = mat()
        Imgproc.cvtColor(rgba,gray,Imgproc.COLOR_RGBA2GRAY)
        Detector.detect(gray)
    }

    suspend fun render(source:Bitmap,q:Array<Pt>,preset:Preset,turns:Int,side:Pair<Int,Boolean>?=null, tune:Tune=Tune()) = stage {
        require(turns in 0..3)
        val (w,h)=Geometry.outputSize(q,source.width,source.height,Int.MAX_VALUE)
        require(w.toLong()*h<=32_000_000)
        require(w>=4 && h>=4)
        val p=q.map { Pt(it.x*(source.width-1),it.y*(source.height-1)) }
        val from=keep(MatOfPoint2f(*p.map { Point(it.x,it.y) }.toTypedArray()))
        val to=keep(MatOfPoint2f(Point(),Point(w-1.0,0.0),Point(w-1.0,h-1.0),Point(0.0,h-1.0)))
        val transform=keep(Imgproc.getPerspectiveTransform(from,to))
        val raw=mat()
        Utils.bitmapToMat(source,raw)
        val warped=mat()
        Imgproc.warpPerspective(raw,warped,transform,Size(w.toDouble(),h.toDouble()),
            Imgproc.INTER_CUBIC,Core.BORDER_REPLICATE)
        raw.release()
        val page=if(side==null) warped else {
            val range=Geometry.split(w,side.second)[side.first]
            keep(warped.colRange(range[0],range[1]))
        }
        var out=page
        if (turns!=0) {
            val rotated=mat()
            Core.rotate(out,rotated,when(turns){1->Core.ROTATE_90_CLOCKWISE;2->Core.ROTATE_180;else->Core.ROTATE_90_COUNTERCLOCKWISE})
            out=rotated
        }
        Bitmap.createBitmap(out.cols(),out.rows(),Bitmap.Config.ARGB_8888).also { Utils.matToBitmap(out,it) }
    }.let { base ->
        if(preset==Preset.ORIGINAL && tune==Tune()) base
        else try { enhance(base,preset,tune) } finally { base.recycle() }
    }
}
