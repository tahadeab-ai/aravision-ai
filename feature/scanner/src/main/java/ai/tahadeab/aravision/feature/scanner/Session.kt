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
internal fun Review.unchanged() = !shot.split && turns==0 && preset==Preset.ORIGINAL &&
    Vision.full.withIndex().all { (i,p) -> p.distance(corners[i])<1e-8 }

fun decode(f:File, limit:Int=0):Bitmap {
    val opts=BitmapFactory.Options().apply { inJustDecodeBounds=true }
    BitmapFactory.decodeFile(f.path,opts)
    require(opts.outWidth>0 && opts.outHeight>0)
    if(limit>0) while(maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize.coerceAtLeast(1)>limit*2 ||
        opts.outWidth.toLong()*opts.outHeight / opts.inSampleSize.coerceAtLeast(1) / opts.inSampleSize.coerceAtLeast(1)>8_000_000L)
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

internal class Session(app:Application,private val state:androidx.lifecycle.SavedStateHandle):AndroidViewModel(app) {
    private val token=state.get<String>("token") ?: UUID.randomUUID().toString().also { state["token"]=it }
    private val temp=File(app.cacheDir,"session-"+token).apply { mkdirs() }
    private val queue=ArrayDeque<Shot>()
    private val pages=mutableListOf<PageEntity>()
    private var doc=UUID.randomUUID().toString()
    var mode by mutableStateOf(Mode.valueOf(state["mode"] ?: "AUTO"))
    var split by mutableStateOf(state.get<Boolean>("split") ?: false)
    var count by mutableIntStateOf(0)
    var thumb by mutableStateOf<Bitmap?>(null)
    var review by mutableStateOf<Review?>(null)
    var taking by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var failed by mutableStateOf(false)
    val finalShot get()=queue.size==1
    val position get()=pages.size+1
    var confirm by mutableStateOf(false)
    private val sources=mutableListOf<Shot>()
    val initialized get()=state.contains("mode")
    fun checkpoint() {
        state["mode"]=mode.name
        state["split"]=split
        state["sources"]=ArrayList(sources.map { it.file.name+"|"+it.split+"|"+it.preset.name })
    }
    init {
        val saved=state.get<ArrayList<String>>("sources").orEmpty()
        if(saved.isNotEmpty()) task {
            for(item in saved) {
                val parts=item.split('|')
                val file=File(temp,parts[0])
                if(!file.isFile){failed=true;continue}
                val shot=Shot(file,parts[1].toBoolean(),Preset.valueOf(parts[2]))
                sources.add(shot)
                queue.add(shot)
                count+=if(shot.split) 2 else 1
            }
            if(queue.isNotEmpty()) open()
        }
    }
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
            catch(_:LinkageError){ failed=true }
            finally { busy=false }
        }
    }
    private suspend fun add(file:File){
        val tiny=withContext(Dispatchers.Default){ decode(file,120) }
        val book=mode==Mode.DOCUMENT_BOOK && split
        queue.add(Shot(file,book,if(mode==Mode.RECEIPT_ID) Preset.BW_HIGH_CONTRAST else Preset.ORIGINAL))
        sources.add(queue.last())
        checkpoint()
        count+=if(book) 2 else 1
        thumb=tiny
    }
    fun capture(file:File)=task {
        add(file)
        if(mode!=Mode.BATCH) open()
    }
    fun import(uris:List<Uri>)=task {
        for(uri in uris){
            var file=target()
            var accepted=false
            try {
                withContext(Dispatchers.IO) {
                    require(uri.scheme=="content")
                    val resolver=getApplication<Application>().contentResolver
                    requireNotNull(resolver.openInputStream(uri)).use { input ->
                        file.outputStream().use { output ->
                            val buffer=ByteArray(65536)
                            while(true){
                                ensureActive()
                                val n=input.read(buffer)
                                if(n<0) break
                                output.write(buffer,0,n)
                            }
                        }
                    }
                    val opts=BitmapFactory.Options().apply { inJustDecodeBounds=true }
                    BitmapFactory.decodeFile(file.path,opts)
                    require(opts.outWidth>0 && opts.outHeight>0)
                    val mime=requireNotNull(opts.outMimeType)
                    val ext=when(mime){
                        "image/jpeg" -> "jpg"
                        "image/png" -> "png"
                        "image/webp" -> "webp"
                        else -> requireNotNull(android.webkit.MimeTypeMap.getSingleton()
                            .getExtensionFromMimeType(mime)?.takeIf { it.matches(Regex("[a-zA-Z0-9]+")) })
                    }
                    val typed=File(temp,file.nameWithoutExtension+"."+ext)
                    if(typed!=file) check(file.renameTo(typed))
                    file=typed
                }
                add(file)
                accepted=true
            } catch(e:CancellationException){ throw e }
            catch(_:Exception){ failed=true }
            catch(_:OutOfMemoryError){ failed=true }
            finally { if(!accepted) file.delete() }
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
            val corners=try { Vision.detect(small) }
            catch(e:CancellationException){ throw e }
            catch(_:LinkageError){ null }
            catch(_:Exception){ null }
            finally { if(small!==bmp)small.recycle() }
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
                        val output=if(r.unchanged()) source else Vision.render(source,r.corners,r.preset,r.turns,
                            if(r.shot.split) index to rtl else null)
                        try { proc.outputStream().use { check(output.compress(Bitmap.CompressFormat.JPEG,95,it)) } }
                        finally { if(output!==source) output.recycle() }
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
            queue.removeFirst()
            review=null
            if(last){
                pages.clear()
                sources.forEach { it.file.delete() }
                sources.clear()
                checkpoint()
                doc=UUID.randomUUID().toString()
                count=0
                thumb=null
                state.remove<String>("mode")
                done()
            } else open()
        } finally { if(!committed)created.forEach { it.delete() } }
    }
    fun discard(){
        if(busy)return
        pages.forEach { File(it.originalPath).delete(); it.processedPath?.let { p->File(p).delete() } }
        pages.clear()
        sources.forEach { it.file.delete() }
        sources.clear()
        checkpoint()
        queue.clear()
        count=0
        thumb=null
        review=null
        failed=false
        state.remove<String>("mode")
    }
    override fun onCleared(){ if(!busy) { discard();temp.deleteRecursively() } }
}
