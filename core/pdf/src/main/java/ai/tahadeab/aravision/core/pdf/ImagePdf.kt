package ai.tahadeab.aravision.core.pdf

import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import kotlin.math.roundToInt

enum class Paper { A4, LETTER, ORIGINAL }
enum class Orientation { AUTO, PORTRAIT, LANDSCAPE }
enum class Quality(val edge:Int) { SMALL(1280), STANDARD(2048), HIGH(3200) }
data class PdfOptions(
    val paper:Paper = Paper.A4, val orientation:Orientation = Orientation.AUTO,
    val fill:Boolean = false, val margin:Int = 0, val quality:Quality = Quality.STANDARD
)

private data class Sheet(val w:Int, val h:Int, val margin:Int, val image:RectF)

private fun PdfOptions.layout(width:Int, height:Int):Sheet {
    require(width>0 && height>0)
    val (a,b) = when(paper) {
        Paper.A4 -> 595 to 842
        Paper.LETTER -> 612 to 792
        Paper.ORIGINAL -> minOf(width,height) to maxOf(width,height)
    }
    val landscape = orientation==Orientation.LANDSCAPE || (orientation==Orientation.AUTO && width>height)
    val w = if(landscape) b else a
    val h = if(landscape) a else b
    require(margin>=0 && margin<a/2f)
    val sx = (w-2*margin).toFloat()/width
    val sy = (h-2*margin).toFloat()/height
    val scale = if(fill) maxOf(sx,sy) else minOf(sx,sy)
    val x = (w-width*scale)/2
    val y = (h-height*scale)/2
    return Sheet(w,h,margin,RectF(x,y,w-x,h-y))
}

// The decoder supplies upright pixels and transfers bitmap ownership to this call.
fun createPdf(target:File, sources:List<File>, options:PdfOptions,
              decode:(File,Int)->Bitmap, checkActive:()->Unit = {}, progress:(Int)->Unit = {}) {
    require(sources.isNotEmpty() && !target.exists())
    val tmp = File.createTempFile("pdf-", ".part", requireNotNull(target.parentFile))
    try {
        val sheets = mutableListOf<Sheet>()
        fun page(i:Int, draw:(Bitmap,Sheet)->Unit) {
            checkActive()
            val file = sources[i]
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds=true }
            BitmapFactory.decodeFile(file.path,bounds)
            require(bounds.outWidth>0 && bounds.outHeight>0)
            val bitmap = decode(file,options.quality.edge)
            try {
                checkActive()
                val swapped = (bitmap.width>bitmap.height)!=(bounds.outWidth>bounds.outHeight)
                val sheet = if(swapped) options.layout(bounds.outHeight,bounds.outWidth)
                            else options.layout(bounds.outWidth,bounds.outHeight)
                sheets.add(sheet)
                draw(bitmap,sheet)
            } finally { bitmap.recycle() }
            progress(i+1)
        }
        if(sources.size==1) {
            page(0) { bitmap,s ->
                val pdf = PdfDocument()
                try {
                    val p = pdf.startPage(PdfDocument.PageInfo.Builder(s.w,s.h,1).create())
                    try {
                        p.canvas.drawColor(Color.WHITE)
                        p.canvas.clipRect(s.margin,s.margin,s.w-s.margin,s.h-s.margin)
                        p.canvas.drawBitmap(bitmap,null,s.image,Paint(Paint.FILTER_BITMAP_FLAG))
                    } finally { pdf.finishPage(p) }
                    tmp.outputStream().use { pdf.writeTo(it); it.fd.sync() }
                } finally { pdf.close() }
            }
        } else {
            // PdfDocument can retain page pictures until writeTo. Stream JPEG objects
            // straight to disk instead, keeping only offsets and layout metadata.
            RandomAccessFile(tmp,"rw").use { out ->
                val writer = StreamPdf(out,sources.size)
                sources.indices.forEach { i -> page(i,writer::append) }
                writer.finish()
                out.fd.sync()
            }
        }
        checkActive()
        ParcelFileDescriptor.open(tmp,ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { pdf ->
                check(pdf.pageCount==sheets.size)
                sheets.forEachIndexed { i,s ->
                    checkActive()
                    pdf.openPage(i).use { p ->
                        check(p.width==s.w && p.height==s.h)
                        val preview = Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888)
                        try { p.render(preview,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
                        finally { preview.recycle() }
                    }
                }
            }
        }
        checkActive()
        Files.move(tmp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE)
    } finally { tmp.delete() }
}

private class StreamPdf(private val out:RandomAccessFile, count:Int,private val jpeg:Int=95) {
    private val offsets = mutableListOf<Long>()
    private fun line(value:String) = out.writeBytes(value+"\n")
    private fun obj(body:String) {
        offsets.add(out.filePointer)
        line("${offsets.size} 0 obj\n$body")
    }
    init {
        line("%PDF-1.4")
        obj("<< /Type /Catalog /Pages 2 0 R >>\nendobj")
        val kids = (0 until count).joinToString(" ") { "${3+it*4} 0 R" }
        obj("<< /Type /Pages /Count $count /Kids [$kids] >>\nendobj")
    }
    fun append(bitmap:Bitmap,s:Sheet) {
        val id = offsets.size+1
        obj("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${s.w} ${s.h}] "+
            "/Resources << /XObject << /Im ${id+2} 0 R >> >> /Contents ${id+1} 0 R >>\nendobj")
        val m = s.margin
        val r = s.image
        val cmd = String.format(Locale.ROOT,"q %d %d %d %d re W n %.6f 0 0 %.6f %.6f %.6f cm /Im Do Q",
            m,m,s.w-2*m,s.h-2*m,r.width(),r.height(),r.left,r.top)
        obj("<< /Length ${cmd.length} >>\nstream\n$cmd\nendstream\nendobj")
        obj("<< /Type /XObject /Subtype /Image /Width ${bitmap.width} /Height ${bitmap.height} "+
            "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${id+3} 0 R >>\nstream")
        val start = out.filePointer
        val sink = object:java.io.OutputStream() {
            override fun write(b:Int) = out.write(b)
            override fun write(b:ByteArray,off:Int,len:Int) = out.write(b,off,len)
        }
        if(bitmap.hasAlpha()) {
            val flat = Bitmap.createBitmap(bitmap.width,bitmap.height,Bitmap.Config.ARGB_8888)
            try {
                flat.eraseColor(Color.WHITE)
                Canvas(flat).drawBitmap(bitmap,0f,0f,null)
                check(flat.compress(Bitmap.CompressFormat.JPEG,jpeg,sink))
            } finally { flat.recycle() }
        } else check(bitmap.compress(Bitmap.CompressFormat.JPEG,jpeg,sink))
        val length = out.filePointer-start
        line("\nendstream\nendobj")
        obj("$length\nendobj")
    }
    fun finish() {
        val start = out.filePointer
        val size = offsets.size+1
        line("xref\n0 $size\n0000000000 65535 f ")
        offsets.forEach { line(it.toString().padStart(10,'0')+" 00000 n ") }
        line("trailer\n<< /Size $size /Root 1 0 R >>\nstartxref\n$start\n%%EOF")
    }
}

// Only rendered pixels are written. No objects from the source PDF are copied.
fun rasterPdf(target:File,count:Int,jpeg:Int,render:(Int)->Bitmap) =
    writeRaster(target,count,jpeg,render)

suspend fun rasterPdfAsync(target:File,count:Int,jpeg:Int,render:suspend (Int)->Bitmap) =
    writeRaster(target,count,jpeg) { render(it) }

private inline fun writeRaster(target:File,count:Int,jpeg:Int,render:(Int)->Bitmap) {
    require(count in 1..500 && jpeg in 30..100 && !target.exists())
    stageRasterPdf(target) { staged ->
        RandomAccessFile(staged,"rw").use { out ->
            val writer=StreamPdf(out,count,jpeg)
            repeat(count) { i ->
                val bitmap=render(i)
                try {
                    val sheet=PdfOptions(paper=Paper.ORIGINAL).layout(bitmap.width,bitmap.height)
                    writer.append(bitmap,sheet)
                } finally { bitmap.recycle() }
            }
            writer.finish()
            out.fd.sync()
        }
    }
}

// Same-directory staging keeps incomplete raster pages out of the final export.
// Never replace a destination that appeared while pages were being rendered.
internal inline fun stageRasterPdf(target: File, write: (File) -> Unit) {
    require(!target.exists())
    val staged = File.createTempFile("pdf-raster-", ".part", target.absoluteFile.parentFile)
    try {
        write(staged)
        check(staged.length() > 0L)
        Files.move(staged.toPath(), target.toPath())
    } finally {
        staged.delete()
    }
}
