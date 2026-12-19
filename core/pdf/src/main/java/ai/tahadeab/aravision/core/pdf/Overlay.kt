package ai.tahadeab.aravision.core.pdf

import android.content.Context
import android.graphics.Bitmap
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.util.Matrix
import java.io.File

/** The callback supplies an upright transparent layer, owned by this writer. */
fun annotatePdf(context:Context, source:File, target:File, layer:(Int,Float)->Bitmap?) {
    require(source.length() in 1L..33554432L && target.createNewFile())
    try {
        val count=openPdf(context,source).use { doc ->
            require(doc.signatureDictionaries.isEmpty())
            var pixels=0L
            doc.pages.forEachIndexed { i,page ->
                require(page.annotations.none { it.subtype=="Redact" })
                val box=page.cropBox
                val x=box.lowerLeftX
                val y=box.lowerLeftY
                val w=box.width
                val h=box.height
                val rotation=Math.floorMod(page.rotation,360)
                require(w>0 && h>0 && rotation%90==0)
                val aspect=if(rotation%180==0) w/h else h/w
                require(aspect.isFinite() && aspect>0)
                val bitmap=layer(i,aspect) ?: return@forEachIndexed
                try {
                    pixels+=bitmap.width.toLong()*bitmap.height
                    require(pixels<=40000000)
                    // Invert the viewer's clockwise page rotation around the crop box.
                    val matrix=when(rotation){
                        90 -> Matrix(0f,h,-w,0f,x+w,y)
                        180 -> Matrix(-w,0f,0f,-h,x+w,y+h)
                        270 -> Matrix(0f,-h,w,0f,x,y+h)
                        else -> Matrix(w,0f,0f,h,x,y)
                    }
                    val image=LosslessFactory.createFromImage(doc,bitmap)
                    PDPageContentStream(doc,page,PDPageContentStream.AppendMode.APPEND,true,true).use {
                        it.drawImage(image,matrix)
                    }
                } finally { bitmap.recycle() }
            }
            doc.save(target)
            doc.numberOfPages
        }
        check(inspectPdf(context,target)==count)
    } catch(t:Throwable){ target.delete(); throw t }
}
