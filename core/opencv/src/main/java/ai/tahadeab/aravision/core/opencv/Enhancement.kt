package ai.tahadeab.aravision.core.opencv

import android.graphics.Bitmap
import kotlinx.coroutines.*
import kotlin.math.*

enum class Preset { ORIGINAL, MAGIC_COLOR, GRAYSCALE, BW_HIGH_CONTRAST, AUTO, BINARY, ERASE_HANDWRITING }
data class Tune(val light:Int=0,val contrast:Int=0,val saturation:Int=0,val sharp:Int=0,
                val noise:Int=0,val shadows:Int=0,val warmth:Int=0) {
    init {
        require(listOf(light,contrast,saturation,warmth).all { it in -100..100 })
        require(listOf(sharp,noise,shadows).all { it in 0..100 })
    }
}

private fun luma(c:Int)=((c shr 16 and 255)*77+(c shr 8 and 255)*150+(c and 255)*29) shr 8

// The integral image includes a halo on both sides of each strip.
internal fun process(pixels:IntArray,width:Int,first:Int,rows:Int,p:Preset,t:Tune,radius:Int,paperLight:((Int,Int)->Int)?=null):IntArray {
    val height=pixels.size/width
    val stride=width+1
    val sum=IntArray(stride*(height+1))
    for(y in 0 until height){
        var line=0
        for(x in 0 until width){
            line+=luma(pixels[y*width+x])
            sum[(y+1)*stride+x+1]=line+sum[y*stride+x+1]
        }
    }
    fun mean(x:Int,y:Int,r:Int):Int {
        val a=max(0,x-r)
        val b=min(width,x+r+1)
        val top=max(0,y-r)
        val end=min(height,y+r+1)
        return (sum[end*stride+b]-sum[end*stride+a]-sum[top*stride+b]+sum[top*stride+a])/((b-a)*(end-top))
    }
    val document=p==Preset.MAGIC_COLOR
    val auto=p==Preset.AUTO
    val eraseInk=p==Preset.ERASE_HANDWRITING
    val contrast=100+t.contrast+if(document) 15 else if(auto) 10 else if(eraseInk) 18 else 0
    val saturation=100+t.saturation+if(auto) 12 else 0
    fun tone(value:Int)=((value-128)*contrast/100+128+t.light*2/3).coerceIn(0,255)
    return IntArray(width*rows){ i ->
        val x=i%width
        val y=first+i/width
        val c=pixels[y*width+x]
        val gray=luma(c)
        val local=mean(x,y,radius)
        val bg=paperLight?.let { (it(x,y)*3+local)/4 } ?: local
        val detail=gray-mean(x,y,1)
        val smooth=if(abs(detail)<36) t.noise else 0
        val lift=(245-bg).coerceAtLeast(0)*gray/max(60,bg)
        // Estimate paper illumination on neutral areas without bleaching coloured artwork.
        val red=c shr 16 and 255
        val green=c shr 8 and 255
        val blue=c and 255
        val chroma=maxOf(red,green,blue)-minOf(red,green,blue)
        val paper=if(document) (90-2*chroma).coerceAtLeast(0) else 0
        val strength=paper+(100-paper)*t.shadows/100
        val adjusted=gray+(t.sharp-smooth)*detail/100+lift*strength/100+
            (if(auto) (255-gray)*gray/650 else 0)
        val level=tone(adjusted)
        val maxChannel=maxOf(red,green,blue)
        val sat=if(maxChannel==0) 0 else chroma*255/maxChannel
        // Suppress colored pen ink (blue/red/green/purple) and faint gray pencil strokes,
        // while keeping dark neutral printed text crisp on white paper.
        val isColoredInk=eraseInk && sat>=52 && chroma>=28 && (blue>red+18 || red>blue+18 || green>red+22)
        val isFaintPencil=eraseInk && gray>=115 && gray<=230 && chroma<30 && (bg-gray)<58
        val mono=when(p){
            Preset.GRAYSCALE -> level
            Preset.BINARY -> if(level>=128)255 else 0
            Preset.BW_HIGH_CONTRAST -> if(level>=bg-12)255 else 0
            Preset.ERASE_HANDWRITING -> when {
                isColoredInk -> 255
                isFaintPencil -> 255
                gray < 105 && chroma < 45 -> (gray * 3 / 5).coerceIn(0, 255)
                else -> maxOf(level, (level + 255) / 2).coerceIn(0, 255)
            }
            else -> -1
        }
        fun channel(shift:Int,bias:Int)=if(mono>=0) mono else
            tone(adjusted+((c shr shift and 255)-gray)*saturation/100+bias)
        (c and -0x1000000) or (channel(16,t.warmth/3) shl 16) or
            (channel(8,0) shl 8) or channel(0,-t.warmth/3)
    }
}

private val worker=Dispatchers.Default.limitedParallelism(1)
suspend fun enhance(source:Bitmap,p:Preset,t:Tune=Tune()):Bitmap=withContext(worker){
    if(p==Preset.ORIGINAL && t==Tune()) return@withContext source
    val w=source.width
    val h=source.height
    val light=if(p==Preset.MAGIC_COLOR) paperLight(source) else null
    val radius=(min(w,h)/45).coerceIn(2,64)
    val out=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
    try {
        for(y in 0 until h step 96){
            ensureActive()
            val rows=min(96,h-y)
            val top=max(0,y-radius)
            val count=min(h,y+rows+radius)-top
            for(x in 0 until w step 1024){
                ensureActive()
                val cols=min(1024,w-x)
                val left=max(0,x-radius)
                val span=min(w,x+cols+radius)-left
                val input=IntArray(span*count)
                source.getPixels(input,0,span,left,top,span,count)
                val result=process(input,span,y-top,rows,p,t,radius,light?.let { sample -> { u,v -> sample(left+u,top+v) } })
                out.setPixels(result,x-left,span,x,y,cols,rows)
            }
        }
        out
    } catch(e:Throwable){ out.recycle();throw e }
}
