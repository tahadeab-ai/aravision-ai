package ai.tahadeab.aravision

import android.graphics.*
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.*
import kotlin.math.*

internal enum class MarkupTool { Move, Pan, Pen, Highlight, Box, Oval, Signature, Text, Watermark, Image, Numbers, Blackout }

// Points are fractions of the visible, rotated crop box, independent of zoom.
internal fun pointAt(touch:Offset, origin:Offset, width:Float, height:Float)=
    Offset((touch.x-origin.x)/width,(touch.y-origin.y)/height)

internal data class Mark(val page:Int,val tool:MarkupTool,val points:List<Offset>,
                         val text:String="",val image:Bitmap?=null,val opacity:Float=.38f,val angle:Float=0f, val strokeStarts:Set<Int> = emptySet()) {
    val bounds=RectF(points.minOf {it.x},points.minOf {it.y},points.maxOf {it.x},points.maxOf {it.y})
    fun visible(i:Int)=page==i || page==-1
    fun transform(delta:Offset=Offset.Zero, factor:Float=1f):Mark {
        val b=bounds
        val k=minOf(factor,1f/b.width(),1f/b.height())
        if(max(b.width(),b.height())*k<0.012f && factor<1f) return this
        val left=(b.left+delta.x).coerceIn(0f,max(0f,1-b.width()*k))
        val top=(b.top+delta.y).coerceIn(0f,max(0f,1-b.height()*k))
        return copy(points=points.map { Offset(left+(it.x-b.left)*k,top+(it.y-b.top)*k) })
    }
}

internal class MarkHistory {
    private val past=ArrayDeque<List<Mark>>()
    private val future=ArrayDeque<List<Mark>>()
    var marks by mutableStateOf(emptyList<Mark>())
        private set
    fun apply(next:List<Mark>){
        if(next==marks) return
        if(past.size==40) past.removeFirst()
        past.addLast(marks)
        marks=next
        future.clear()
    }
    fun undo(){ if(past.isNotEmpty()){ future.addLast(marks); marks=past.removeLast() } }
    fun redo(){ if(future.isNotEmpty()){ past.addLast(marks); marks=future.removeLast() } }
}

internal fun Mark.paint(c:Canvas,w:Float,h:Float,index:Int) {
    val b=RectF(bounds.left*w,bounds.top*h,bounds.right*w,bounds.bottom*h)
    val ink=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        color=if(tool==MarkupTool.Signature) Color.BLACK else Color.rgb(25,70,190)
        style=Paint.Style.STROKE
        strokeWidth=w*.004f
        strokeCap=Paint.Cap.ROUND
        strokeJoin=Paint.Join.ROUND
    }
    when(tool){
        MarkupTool.Blackout -> { ink.color=Color.BLACK; ink.style=Paint.Style.FILL; c.drawRect(b,ink) }
        MarkupTool.Box -> c.drawRect(b,ink)
        MarkupTool.Oval -> c.drawOval(b,ink)
        MarkupTool.Image -> image?.let {
            ink.alpha=95
            val scale=min(b.width()/it.width,b.height()/it.height)
            b.inset((b.width()-scale*it.width)/2,(b.height()-scale*it.height)/2)
            c.drawBitmap(it,null,b,ink)
        }
        MarkupTool.Text,MarkupTool.Watermark,MarkupTool.Numbers -> {
            val label=if(tool==MarkupTool.Numbers) (index+1).toString() else text
            val brush=TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize=100f
                color=if(tool==MarkupTool.Watermark) Color.argb((255*opacity).toInt(),85,85,85) else Color.BLACK
                typeface=Typeface.DEFAULT
            }
            val width=ceil(brush.measureText(label)).toInt().coerceAtLeast(1)+4
            val layout=StaticLayout.Builder.obtain(label,0,label.length,brush,width).build()
            val scale=min(b.width()/width,b.height()/layout.height)
            c.save()
            if(tool==MarkupTool.Watermark) c.rotate(angle,b.centerX(),b.centerY())
            c.translate(b.centerX()-width*scale/2,b.centerY()-layout.height*scale/2)
            c.scale(scale,scale)
            layout.draw(c)
            c.restore()
        }
        else -> {
            if(tool==MarkupTool.Highlight){ ink.color=0x70ffda00; ink.strokeWidth=w*.035f }
            val path=Path()
            points.forEachIndexed { i,p ->
                if(i==0 || i in strokeStarts) path.moveTo(p.x*w,p.y*h)
                else if(tool==MarkupTool.Signature) {
                    val prev=points[i-1]
                    path.quadTo(prev.x*w,prev.y*h,(prev.x+p.x)*w/2,(prev.y+p.y)*h/2)
                    if(i==points.lastIndex || i+1 in strokeStarts) path.lineTo(p.x*w,p.y*h)
                } else path.lineTo(p.x*w,p.y*h)
            }
            c.drawPath(path,ink)
        }
    }
}

internal fun overlay(marks:List<Mark>,index:Int,aspect:Float):Bitmap? {
    val visible=marks.filter { it.visible(index) }
    if(visible.isEmpty()) return null
    val edge=if(visible.all {it.tool==MarkupTool.Numbers}) 768 else 1800
    val w=(edge*min(1f,aspect)).roundToInt().coerceAtLeast(1)
    val h=(edge*min(1f,1/aspect)).roundToInt().coerceAtLeast(1)
    val bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
    val c=Canvas(bitmap)
    visible.forEach { it.paint(c,w.toFloat(),h.toFloat(),index) }
    return bitmap
}
