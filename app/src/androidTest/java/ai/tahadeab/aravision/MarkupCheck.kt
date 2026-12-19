package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.pdf.*
import android.content.Context
import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import java.io.File

internal fun checkMarkup(ctx:Context,source:File,rotated:File,output:File){
    check(pointAt(Offset(75f,250f),Offset(-25f,50f),400f,400f)==Offset(.25f,.5f))
    val pen=Mark(0,MarkupTool.Pen,listOf(Offset(.1f,.25f),Offset(.4f,.25f)))
    val moved=pen.transform(Offset(.8f,.1f),2f)
    check(kotlin.math.abs(moved.bounds.width()-.6f)<.001f && moved.bounds.right<=1.001f)
    val history=MarkHistory()
    history.apply(listOf(pen))
    history.apply(listOf(moved))
    history.undo()
    check(history.marks.single()==pen)
    history.redo()
    check(history.marks.single()==moved)
    history.undo()
    history.apply(emptyList())
    history.redo()
    check(history.marks.isEmpty())
    organize(ctx,listOf(source),listOf(0,90,180,270).map {SheetRef(0,0,it)},rotated){}
    val original=rotated.readBytes()
    val text=Mark(-1,MarkupTool.Text,listOf(Offset(.2f,.55f),Offset(.8f,.69f)),"مراجعة PDF")
    annotatePdf(ctx,rotated,output){ i,aspect -> overlay(listOf(pen.copy(page=i),text),i,aspect) }
    check(original.contentEquals(rotated.readBytes()))
    check(runCatching { annotatePdf(ctx,rotated,rotated){_,_->null} }.isFailure)
    ReadingSession(output).use { pdf ->
        check(pdf.count==4)
        repeat(4){ i ->
            val bmp=pdf.image(i,800)
            val x=bmp.width/5
            check((-4..4).any { dy ->
                val color=bmp.getPixel(x,bmp.height/4+dy)
                Color.blue(color)>Color.red(color)+70
            }) { "Missing ink at rotation ${i*90}" }
            check(bmp.getPixel(5,5)==Color.WHITE)
            if(i==0) {
                fun dark(top:Int,bottom:Int)=(top..bottom).any { y ->
                    (60..720).any { Color.red(bmp.getPixel(it,y))<90 }
                }
                check(dark(80,150) && dark(630,755))
            }
        }
    }
}
