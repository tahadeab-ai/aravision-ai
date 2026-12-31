package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.pdf.*
import ai.tahadeab.aravision.feature.scanner.decode
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File
import java.util.concurrent.CancellationException

internal fun checkPdf(cache:File) {
    val dir=File(cache,"pdf-test-"+java.util.UUID.randomUUID())
    check(dir.mkdir())
    try {
        fun source(name:String,color:Int):File {
            val image=Bitmap.createBitmap(160,80,Bitmap.Config.ARGB_8888)
            image.eraseColor(color)
            return File(dir,name).also { f ->
                f.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG,100,it)) }
                image.recycle()
            }
        }
        val red=source("red.png",Color.RED)
        val blue=source("blue.png",Color.BLUE)
        val pages=listOf(blue,red)
        val target=File(dir,"result.pdf")
        fun verify(options:PdfOptions,w:Int,h:Int,vararg colors:Int) {
            val progress=mutableListOf<Int>()
            createPdf(target,List(colors.size) { pages[it % pages.size] },options,::decode,progress={progress.add(it)})
            check(progress==(1..colors.size).toList())
            val reader=ReadingSession(target)
            reader.use {
                check(it.count==colors.size)
                check(it.image(0,160)===it.image(0,160))
                check(runCatching { it.image(it.count,160) }.isFailure)
                check(pageIndex("0",it.count)==null && pageIndex("1",it.count)==0)
                check(pageIndex((it.count+1).toString(),it.count)==null)
            }
            check(runCatching { reader.image(0,160) }.isFailure)
            check(runCatching { ReadingSession(red).use {} }.isFailure)
            PdfRenderer(ParcelFileDescriptor.open(target,ParcelFileDescriptor.MODE_READ_ONLY)).use { pdf ->
                check(pdf.pageCount==colors.size)
                colors.forEachIndexed { i,color ->
                    pdf.openPage(i).use { page ->
                        check(page.width==w && page.height==h)
                        val bmp=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val pixel=bmp.getPixel(w/2,h/2)
                        check(if(color==Color.RED) Color.red(pixel)>220 && Color.blue(pixel)<30
                              else Color.blue(pixel)>220 && Color.red(pixel)<30)
                        if(options.margin>0) {
                            check(bmp.getPixel(1,1)==Color.WHITE)
                            check((bmp.getPixel(w/2,options.margin+5)==Color.WHITE)!=options.fill)
                        }
                        bmp.recycle()
                    }
                }
            }
            check(target.delete())
        }
        // Exercise export, reopen, progress and every rendered page with bounded fixtures.
        verify(PdfOptions(Paper.ORIGINAL),160,80,*IntArray(100) { if (it % 2 == 0) Color.BLUE else Color.RED })
        verify(PdfOptions(Paper.ORIGINAL),160,80,Color.BLUE)
        verify(PdfOptions(orientation=Orientation.PORTRAIT,margin=18),595,842,Color.BLUE,Color.RED)
        verify(PdfOptions(Paper.LETTER,Orientation.LANDSCAPE,true,24),792,612,Color.BLUE,Color.RED)
        var stop=false
        check(runCatching {
            createPdf(target,pages,PdfOptions(),::decode,{if(stop) throw CancellationException()},{stop=true})
        }.exceptionOrNull() is CancellationException)
        val bad=File(dir,"bad").apply { writeText("invalid") }
        for(input in listOf(emptyList(),listOf(red,bad))) {
            check(runCatching { createPdf(target,input,PdfOptions(),::decode) }.isFailure)
        }
        check(runCatching { createPdf(target,pages,PdfOptions(margin=300),::decode) }.isFailure)
        val context=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        check(ranges("٢، 1-2",2)==listOf(1..1,0..1))
        for(s in listOf("","0","3","2-1","1-3","1,","1--2","x"))
            check(runCatching { ranges(s,2) }.isFailure)
        val other=File(dir,"other.pdf")
        createPdf(target,pages,PdfOptions(Paper.ORIGINAL),::decode)
        createPdf(other,listOf(red),PdfOptions(Paper.ORIGINAL),::decode)
        val originals=listOf(target,other)
        val bytes=originals.map { it.readBytes() }
        val output=File(dir,"merged.pdf")
        check(rasterSize(50000,50000,3200).let { it.first*it.second<=6000000 })
        check(rasterSize(1,100000,3200)==(1 to 3200))
        for(png in listOf(true,false)) {
            convertImage(target,output,2,png,Quality.STANDARD,120)
            val image=android.graphics.BitmapFactory.decodeFile(output.path)
            check(image.width==120 && image.height==60 && Color.red(image.getPixel(60,30))>220)
            image.recycle()
            val resized=File(dir,"small")
            convertImage(output,resized,null,!png,Quality.SMALL,60)
            val small=android.graphics.BitmapFactory.decodeFile(resized.path)
            check(small.width==60 && small.height==30)
            small.recycle()
            check(output.delete() && resized.delete())
        }
        var calls=0
        check(runCatching {
            convertImage(red,output,null,false,Quality.HIGH,100){ if(++calls==3) throw CancellationException() }
        }.exceptionOrNull() is CancellationException && !output.exists())
        check(runCatching { convertImage(target,output,3,true,Quality.HIGH,100) }.isFailure && !output.exists())
        check(runCatching { transferBytes(byteArrayOf(1,2).inputStream(),java.io.ByteArrayOutputStream(),1){} }.isFailure)
        val padded=File(dir,"padded.pdf")
        padded.writeBytes(bytes.first()+ByteArray(1024){32})
        val size=optimizePdf(context,padded,output){_,_->}
        check(size==output.length() && size<padded.length() && inspectPdf(context,output)==2)
        check(output.delete() && padded.delete())
        check(runCatching { optimizePdf(context,target,output){_,_->throw CancellationException()} }
            .exceptionOrNull() is CancellationException && !output.exists())
        val refs=listOf(SheetRef(1,0),SheetRef(0,0,90),SheetRef(0,1))
        val extracted=ranges("2,1,2",3).flatMap { refs.slice(it) }
        organize(context,originals,extracted,output)
        ReadingSession(output).use { result ->
            check(result.count==3)
            repeat(3){ i ->
                val bmp=result.image(i,160)
                check((bmp.height>bmp.width)==(i!=1))
                val pixel=bmp.getPixel(bmp.width/2,bmp.height/2)
                check(if(i==1) Color.red(pixel)>220 else Color.blue(pixel)>220)
            }
        }
        check(output.delete())
        check(runCatching { organize(context,originals,refs,output){throw CancellationException()} }.exceptionOrNull() is CancellationException)
        check(!output.exists() && runCatching { inspectPdf(context,bad) }.isFailure)
        originals.forEachIndexed { i,f -> check(bytes[i].contentEquals(f.readBytes()) && f.delete()) }
        check(dir.listFiles()?.toSet()==setOf(red,blue,bad))
    } finally { dir.deleteRecursively() }
}
