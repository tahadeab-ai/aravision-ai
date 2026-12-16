package ai.tahadeab.aravision.feature.scanner

import android.app.Application
import android.graphics.*
import android.net.Uri
import androidx.compose.runtime.*
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ai.tahadeab.aravision.core.database.*
import ai.tahadeab.aravision.core.opencv.*
import ai.tahadeab.aravision.core.opencv.Geometry.Pt
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*

internal enum class Mode { AUTO, DOCUMENT_BOOK, RECEIPT_ID, BATCH }
internal data class Shot(val file:File,val split:Boolean,val preset:Preset)
internal data class Review(val shot:Shot,val original:Bitmap,val corners:Array<Pt>,
    val preset:Preset=shot.preset,val turns:Int=0,val editing:Boolean=true)
fun decode(f:File, limit:Int=0):Bitmap {
    val opts=BitmapFactory.Options().apply { inJustDecodeBounds=true }
    BitmapFactory.decodeFile(f.path,opts)
    require(opts.outWidth>0 && opts.outHeight>0)
    if(limit>0) while(maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize.coerceAtLeast(1)>limit*2)
        opts.inSampleSize=opts.inSampleSize.coerceAtLeast(1)*2
    else require(opts.outWidth.toLong()*opts.outHeight<=32000000L)
    opts.inJustDecodeBounds=false
    opts.inPreferredConfig=Bitmap.Config.ARGB_8888
    val bmp=requireNotNull(BitmapFactory.decodeFile(f.path,opts))
    val exif=ExifInterface(f)
    val transform=Matrix().apply {
        if(exif.isFlipped) postScale(-1f,1f)
        postRotate(exif.rotationDegrees.toFloat())
        if(limit>0) {
            val factor=minOf(1f,limit.toFloat()/maxOf(bmp.width,bmp.height))
            postScale(factor,factor)
        }
    }
    return Bitmap.createBitmap(bmp,0,0,bmp.width,bmp.height,transform,true).also {
        if(it!==bmp) bmp.recycle()
    }
}

internal class Session(app:Application):AndroidViewModel(app) {
    private val temp=File(app.cacheDir,"session-"+UUID.randomUUID()).apply { mkdirs() }
    private val queue=ArrayDeque<Shot>()
    private val pages=mutableListOf<PageEntity>()
    private var doc=UUID.randomUUID().toString()
    var mode by mutableStateOf(Mode.AUTO)
    var split by mutableStateOf(false)
    var count by mutableIntStateOf(0)
    var thumb by mutableStateOf<Bitmap?>(null)
    var review by mutableStateOf<Review?>(null)
    var busy by mutableStateOf(false)
    var failed by mutableStateOf(false)
    val finalShot get()=queue.size==1
    val position get()=pages.size+1
    var confirm by mutableStateOf(false)
    fun target()=File(temp,UUID.randomUUID().toString()+".jpg")
    private fun task(block:suspend ()->Unit){
        if(busy)return
        busy=true
        failed=false
        viewModelScope.launch {
            try { block() }
            catch(e:CancellationException){ throw e }
            catch(e:Exception){ failed=true }
            catch(e:OutOfMemoryError){ failed=true }
            finally { busy=false }
        }
    }
    private suspend fun add(file:File){
        val tiny=withContext(Dispatchers.Default){ decode(file,120) }
        val book=mode==Mode.DOCUMENT_BOOK && split
        queue.add(Shot(file,book,if(mode==Mode.RECEIPT_ID) Preset.BW_HIGH_CONTRAST else Preset.ORIGINAL))
        count+=if(book) 2 else 1
        thumb=tiny
    }
    fun capture(file:File)=task {
        add(file)
        if(mode!=Mode.BATCH) open()
    }
    fun import(uris:List<Uri>)=task {
        for(uri in uris){
            val f=target()
            withContext(Dispatchers.IO){
                requireNotNull(getApplication<Application>().contentResolver.openInputStream(uri)).use { input ->
                    f.outputStream().use { input.copyTo(it) }
                }
            }
            val imported=withContext(Dispatchers.IO) {
                val opts=BitmapFactory.Options().apply { inJustDecodeBounds=true }
                BitmapFactory.decodeFile(f.path,opts)
                val mime=requireNotNull(opts.outMimeType)
                val ext=android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
                    ?.takeIf { it.matches(Regex("[a-zA-Z0-9]+")) } ?: "img"
                File(temp,f.nameWithoutExtension+"."+ext).also { if(it!=f) check(f.renameTo(it)) }
            }
            add(imported)
        }
        if(mode!=Mode.BATCH && queue.isNotEmpty()) open()
    }
    fun begin()=task { open() }
    private suspend fun open(){
        val shot=queue.first()
        review=withContext(Dispatchers.Default){
            val bmp=decode(shot.file,1200)
            val ratio=minOf(1.0,480.0/maxOf(bmp.width,bmp.height))
            val small=Bitmap.createScaledBitmap(bmp,(bmp.width*ratio).toInt().coerceAtLeast(1),
                (bmp.height*ratio).toInt().coerceAtLeast(1),true)
            val corners=try { Vision.detect(small) } finally { if(small!==bmp)small.recycle() }
            Review(shot,bmp,corners?:Vision.full)
        }
    }
    fun save(dao:LibraryDao,rtl:Boolean,title:String,done:()->Unit)=task {
        val r=requireNotNull(review)
        val dir=File(getApplication<Application>().filesDir,"scans/$doc")
        val pending=mutableListOf<PageEntity>()
        val created=mutableListOf<File>()
        var committed=false
        try {
            withContext(Dispatchers.Default){
                check(dir.isDirectory || dir.mkdirs())
                val source=decode(r.shot.file,2560)
                try {
                    repeat(if(r.shot.split)2 else 1){ index ->
                        val id=UUID.randomUUID().toString()
                        val orig=File(dir,"${id}_orig.${r.shot.file.extension}")
                        val proc=File(dir,"${id}_proc.jpg")
                        created.add(orig)
                        created.add(proc)
                        r.shot.file.copyTo(orig)
                        val output=Vision.render(source,r.corners,r.preset,r.turns,
                            if(r.shot.split) index to rtl else null)
                        try { proc.outputStream().use { check(output.compress(Bitmap.CompressFormat.JPEG,95,it)) } }
                        finally { output.recycle() }
                        pending.add(PageEntity(id,doc,pages.size+index,orig.path,proc.path))
                    }
                } finally { source.recycle() }
            }
            val last=queue.size==1
            if(last) withContext(NonCancellable) {
                dao.save(DocumentEntity(doc,title,System.currentTimeMillis()),pages+pending)
                committed=true
            } else {
                pages.addAll(pending)
                committed=true
            }
            queue.removeFirst().file.delete()
            review=null
            if(last){
                pages.clear()
                doc=UUID.randomUUID().toString()
                count=0
                thumb=null
                done()
            } else open()
        } finally { if(!committed)created.forEach { it.delete() } }
    }
    fun discard(){
        if(busy)return
        pages.forEach { File(it.originalPath).delete(); it.processedPath?.let { p->File(p).delete() } }
        pages.clear()
        queue.forEach { it.file.delete() }
        queue.clear()
        count=0
        thumb=null
        review=null
        failed=false
    }
    override fun onCleared(){ if(!busy) { discard();temp.deleteRecursively() } }
}
