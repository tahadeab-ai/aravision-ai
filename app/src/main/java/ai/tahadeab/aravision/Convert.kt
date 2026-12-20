package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.pdf.Quality
import ai.tahadeab.aravision.feature.scanner.decode
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal fun rasterSize(w:Int,h:Int,edge:Int):Pair<Int,Int> {
    require(w>0 && h>0 && edge in 1..3200)
    val scale=minOf(edge.toDouble()/maxOf(w,h),sqrt(6000000.0/w/h))
    return (w*scale).roundToInt().coerceAtLeast(1) to (h*scale).roundToInt().coerceAtLeast(1)
}

private fun render(source:File,page:Int,edge:Int):Bitmap =
    ParcelFileDescriptor.open(source,ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
        PdfRenderer(fd).use { pdf ->
            require(page in 1..pdf.pageCount)
            pdf.openPage(page-1).use { p ->
                val (w,h)=rasterSize(p.width,p.height,edge)
                Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888).apply {
                    eraseColor(Color.WHITE)
                    p.render(this,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                }
            }
        }
    }

internal fun convertImage(source:File,target:File,page:Int?,png:Boolean,quality:Quality,
                          edge:Int,active:()->Unit={}) {
    require(edge in 1..3200 && target.createNewFile())
    try {
        active()
        val raw=if(page==null) decode(source,edge) else render(source,page,edge)
        val bitmap=if(!png && raw.hasAlpha() && !raw.isMutable) {
            try { requireNotNull(raw.copy(Bitmap.Config.ARGB_8888,true)) } finally { raw.recycle() }
        } else raw
        try {
            active()
            if(!png && bitmap.hasAlpha()) Canvas(bitmap).drawColor(Color.WHITE,PorterDuff.Mode.DST_OVER)
            val format=if(png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            val level=when(quality){Quality.HIGH->95; Quality.STANDARD->84; Quality.SMALL->65}
            target.outputStream().use { check(bitmap.compress(format,level,it)) }
            active()
            val info=BitmapFactory.Options().apply { inJustDecodeBounds=true }
            BitmapFactory.decodeFile(target.path,info)
            check(info.outWidth==bitmap.width && info.outHeight==bitmap.height &&
                info.outMimeType==(if(png) "image/png" else "image/jpeg"))
        } finally { bitmap.recycle() }
    } catch(e:Throwable){ target.delete(); throw e }
}
