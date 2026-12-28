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

// Keep the first four indices stable for existing workspace preferences.
internal enum class Mode(val label:Int, val preset:Preset=Preset.ORIGINAL,
                         val guide:Float?=null, val fullFrame:Boolean=false) {
    AUTO(R.string.auto),
    DOCUMENT_BOOK(R.string.book),
    RECEIPT(R.string.receipt,Preset.BW_HIGH_CONTRAST,fullFrame=true),
    BATCH(R.string.batch),
    DOCUMENT(R.string.general_document,Preset.AUTO),
    ID(R.string.identity,guide=85.60f/53.98f,fullFrame=true),
    BUSINESS(R.string.business,guide=90f/50f,fullFrame=true),
    WHITEBOARD(R.string.whiteboard,Preset.MAGIC_COLOR),
    PHOTO(R.string.photo,fullFrame=true),
    RESTORE(R.string.smart_restore,Preset.MAGIC_COLOR);

    fun reviewingAfter(total:Int,replace:Boolean)=replace ||
        (this!=BATCH && this!=RECEIPT && (guide==null || total>=2))

    companion object {
        fun restore(name:String)=if(name=="RECEIPT_ID") RECEIPT else valueOf(name)
    }
}
internal data class Shot(val file:File,val split:Boolean,val preset:Preset,val hash:String,var edit:Edit?=null,val page:BookPage?=null)
internal data class Review(val shot:Shot,val original:Bitmap,val corners:Array<Pt>,
    val preset:Preset=shot.preset,val turns:Int=0,val editing:Boolean=true, val detected:Array<Pt> = corners,val tune:Tune=Tune())
internal fun Review.unchanged() = !shot.split && turns==0 && tune==Tune() && preset==Preset.ORIGINAL &&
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
    private val store=DraftStore(File(app.noBackupFilesDir,"drafts"),File(app.filesDir,"scans"))
    init { viewModelScope.launch(Dispatchers.IO){ runCatching { store.cleanStages() } } }
    var automatic by mutableStateOf(state.get<Boolean>("automatic"))
        private set
    fun setAuto(enabled:Boolean){
        automatic=enabled
        state["automatic"]=enabled
    }
    fun captureStage()=store.captureStage(doc)
    private var doc=UUID.randomUUID().toString()
    private val sources=mutableStateListOf<Shot>()
    val pending get()=if(mode==Mode.BATCH) sources.toList() else sources.drop(cursor)
    var replacing by mutableStateOf(false)
    val canRetake get()=mode==Mode.BATCH || mode.guide!=null || mode==Mode.RECEIPT || finalShot || sources.getOrNull(cursor)?.page!=null
    private var cursor by mutableIntStateOf(0)
    var mode by mutableStateOf(state.get<String>("mode")?.let { Mode.restore(it) } ?: Mode.AUTO)
    var split by mutableStateOf(state.get<Boolean>("split") ?: false)
    var count by mutableIntStateOf(0)
    var review by mutableStateOf<Review?>(null)
        private set
    internal val gate=CaptureGate()
    var taking by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var skippedImports by mutableIntStateOf(0)
        private set
    var failed by mutableStateOf(false)
    var restored by mutableStateOf(!File(app.noBackupFilesDir,"drafts/current.json").exists())
    val finalShot get()=cursor==sources.lastIndex
    val position get()=1+sources.take(cursor).sumOf { if(it.split) 2L else 1L }
    var confirm by mutableStateOf(false)
    val initialized get()=sources.isNotEmpty() || state.contains("mode")
    private fun snapshot()=Draft(doc,mode,split,sources.map { it.copy() },cursor,review!=null)
    fun checkpoint() {
        state["mode"]=mode.name
        state["split"]=split
        if(sources.isNotEmpty()) {
            val pending=snapshot()
            draftQueue.edit({ store.write(pending) }) {
                viewModelScope.launch { if(doc==pending.id) failed=true }
            }
        }
    }
    fun adjust(next:Review?,persist:Boolean=true) {
        review=next
        if(next!=null) sources[cursor].edit=Edit(next.corners,next.preset,next.turns,next.editing,false,next.tune)
        if(persist) checkpoint()
    }
    fun restore(dao:LibraryDao)=task {
        val job=draftQueue.transaction { store.read() }
        if(job!=null){
            if(dao.pages(job.id).isNotEmpty()){
                draftQueue.transaction { store.retire(job.id) }
            } else {
                withContext(Dispatchers.IO){
                    job.shots.forEach(store::validate)
                    store.cleanPending(job)
                }
                doc=job.id
                sources.clear()
                sources.addAll(job.shots)
                mode=job.mode
                split=job.split
                cursor=job.cursor
                count=sources.size+sources.count { it.split }
                if(job.reviewing) open()
            }
        }
        restored=true
    }
    fun target()=store.target(doc)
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
    private suspend fun add(file:File,replace:Boolean=false){
        withContext(Dispatchers.Default){ decode(file,120).recycle() }
        val old=if(replace) sources[cursor] else null
        val book=mode==Mode.DOCUMENT_BOOK && split && (old==null || old.split)
        val shot=withContext(Dispatchers.IO) {
            java.io.RandomAccessFile(file,"rw").use { it.fd.sync() }
            Shot(file,book,mode.preset,store.digest(file))
        }
        if(mode==Mode.BATCH) require(sources.none { it.hash==shot.hash })
        val updated=sources.toMutableList()
        if(replace) updated[cursor]=shot else updated.add(shot)
        val next=snapshot().copy(shots=updated,reviewing=mode.reviewingAfter(updated.size,replace))
        withContext(NonCancellable) {
            draftQueue.transaction { store.write(next) }
            if(old!=null) {
                sources[cursor]=shot
                count-=if(old.split) 2 else 1
                replacing=false
                if(sources.none { it.file==old.file }) withContext(Dispatchers.IO){old.file.delete()}
            } else sources.add(shot)
        }
        count+=if(book) 2 else 1
    }
    fun capture(file:File,id:Long)=task {
        try {
            if(file.name.endsWith(".part")){
                val completed=try { store.completeCapture(doc,file) } finally { file.delete() }
                processCapture(completed)
            } else processCapture(file)
        } finally {
            gate.finish(id,android.os.SystemClock.elapsedRealtime(),sources.any { it.file.name==file.name.removeSuffix(".part") })
        }
    }
    private suspend fun processCapture(file:File){
        val replace=replacing
        try { add(file,replace) }
        finally { if(sources.none { it.file==file }) file.delete() }
        if(mode.reviewingAfter(count,replace)) open()
    }
    fun import(uris:List<Uri>)=task {
        skippedImports=0
        var skipped=0
        require(uris.size<=50)
        var remaining=128L*1024*1024
        require(mode.guide==null || count+uris.size<=2)
        for(uri in uris){
            var file=target()
            var accepted=false
            try {
                withContext(Dispatchers.IO) {
                    require(uri.scheme=="content")
                    val resolver=getApplication<Application>().contentResolver
                    val mime=readMedia(resolver,uri,file,remaining)
                    require(mime != PDF_TYPE)
                    remaining-=file.length()
                    val ext=when(mime){
                        "image/jpeg" -> "jpg"
                        "image/png" -> "png"
                        "image/webp" -> "webp"
                        else -> requireNotNull(android.webkit.MimeTypeMap.getSingleton()
                            .getExtensionFromMimeType(mime)?.takeIf { it.matches(Regex("[a-zA-Z0-9]+")) })
                    }
                    val typed=File(store.directory(doc),file.nameWithoutExtension+"."+ext)
                    if(typed!=file) check(file.renameTo(typed))
                    file=typed
                }
                add(file)
                accepted=true
            } catch(e:CancellationException){ throw e }
            catch(_:Exception){ skipped++ }
            catch(_:OutOfMemoryError){ skipped++ }
            finally { if(!accepted && sources.none { it.file==file }) file.delete() }
        }
        // A rejected input is separate from a journal, render or save error.
        if(sources.isEmpty() && skipped>0) failed=true else skippedImports=skipped
        if(sources.isNotEmpty() && mode.reviewingAfter(count,false)) open()
    }
    fun removeLast(){
        if(busy || taking || replacing || sources.isEmpty()) return
        if(sources.size==1) {
            val current=mode
            val spread=split
            discard {
                mode=current
                split=spread
                checkpoint()
            }
            return
        }
        task {
            val removed=sources.last()
            val remaining=sources.dropLast(1)
            val next=snapshot().copy(shots=remaining,cursor=minOf(cursor,remaining.lastIndex),reviewing=false)
            withContext(NonCancellable) {
                draftQueue.transaction { store.write(next) }
                sources.removeAt(sources.lastIndex)
                cursor=next.cursor
                count-=if(removed.split) 2 else 1
                review=null
                if(remaining.none { it.file==removed.file }) withContext(Dispatchers.IO){removed.file.delete()}
            }
        }
    }
    fun divide(gutter:Double,turns:Int,rtl:Boolean)=task {
        val current=requireNotNull(review)
        require(current.shot.split)
        val pair=bookOrder(gutter,turns,rtl).map { page ->
            current.shot.copy(split=false,page=page,edit=Edit(page.bounds(),current.preset,
                turns,true,rtl,current.tune))
        }
        val updated=sources.take(cursor)+pair+sources.drop(cursor+1)
        val job=snapshot().copy(shots=updated)
        withContext(NonCancellable) {
            draftQueue.transaction { store.write(job) }
            sources.removeAt(cursor)
            sources.addAll(cursor,pair)
            val first=pair.first()
            review=current.copy(shot=first,corners=first.edit!!.corners,turns=turns,
                editing=true,detected=first.edit!!.corners)
        }
    }
    fun select(index:Int)=task {
        require(mode==Mode.BATCH && index in sources.indices && !taking)
        val before=cursor
        cursor=index
        try { open() } catch(error:Throwable){ cursor=before; throw error }
    }

    // Publish the journal before changing the visible order or releasing a source.
    private fun updateBatch(shots:List<Shot>,index:Int,removed:Shot?=null)=task {
        require(mode==Mode.BATCH && !taking && !replacing)
        val next=snapshot().copy(shots=shots,cursor=index,reviewing=removed==null)
        withContext(NonCancellable){
            draftQueue.transaction { store.write(next) }
            sources.clear()
            sources.addAll(shots)
            cursor=index
            count=shots.size
            if(removed!=null){
                review=null
                if(shots.none { it.file==removed.file }) withContext(Dispatchers.IO){removed.file.delete()}
            }
        }
    }
    // Explicit duplication is separate from automatic duplicate-capture rejection.
    fun duplicatePage() = task {
        require(mode == Mode.BATCH && !taking && !replacing && sources.size < 50)
        val original = sources[cursor]
        val target = store.target(doc)
        val copy = target.resolveSibling(target.nameWithoutExtension + "." + original.file.extension)
        val nextIndex = cursor + 1
        var published = false
        try {
            withContext(Dispatchers.IO) {
                store.validate(original)
                require(copy.parentFile!!.usableSpace > original.file.length() + 1024L * 1024)
                store.publish(copy) { out -> original.file.inputStream().use { it.copyTo(out) } }
                check(store.digest(copy) == original.hash)
            }
            val duplicate = original.copy(file = copy, edit = original.edit?.let { it.copy(corners = it.corners.copyOf()) })
            val updated = sources.toMutableList().apply { add(nextIndex, duplicate) }
            val next = snapshot().copy(shots = updated, reviewing = true)
            withContext(NonCancellable) {
                draftQueue.transaction { store.write(next) }
                published = true
                sources.add(nextIndex, duplicate)
                count = sources.size
            }
        } finally {
            if (!published) copy.delete()
        }
    }

    fun movePage(delta:Int){
        val to=cursor+delta
        if(to !in sources.indices)return
        val list=sources.toMutableList()
        list.add(to,list.removeAt(cursor))
        updateBatch(list,to)
    }
    fun deletePage(){
        if(sources.size==1){removeLast();return}
        val list=sources.toMutableList()
        val removed=list.removeAt(cursor)
        updateBatch(list,minOf(cursor,list.lastIndex),removed)
    }
    fun applyFilter(indices:Set<Int>){
        val current=review ?: return
        val shots=sources.mapIndexed { i,shot ->
            if(i==cursor || i !in indices) shot else {
                val edit=shot.edit ?: Edit(Vision.full,shot.preset,0,true,false)
                shot.copy(edit=edit.copy(preset=current.preset,tune=current.tune))
            }
        }
        updateBatch(shots,cursor)
    }
    fun begin()=task { replacing=false; open() }
    private suspend fun open(){
        val shot=sources[cursor]
        review=withContext(Dispatchers.Default){
            val bmp=decode(shot.file,1200)
            val ratio=minOf(1.0,480.0/maxOf(bmp.width,bmp.height))
            val small=Bitmap.createScaledBitmap(bmp,(bmp.width*ratio).toInt().coerceAtLeast(1),
                (bmp.height*ratio).toInt().coerceAtLeast(1),true)
            val corners=try {
                val detector=documentDetector(getApplication<Application>().filesDir)
                try { detector.detectBitmap(small) } finally { detector.release() }
            }
            catch(e:CancellationException){ throw e }
            catch(_:LinkageError){ null }
            catch(_:Exception){ null }
            finally { if(small!==bmp)small.recycle() }
            val initial=shot.page?.bounds() ?: corners?.takeIf { Geometry.validCrop(it) } ?: Vision.full
            shot.edit?.let {
                Review(shot,bmp,it.corners.takeIf { q -> Geometry.validCrop(q) } ?: initial,
                    it.preset,it.turns,it.editing,initial,it.tune)
            } ?: Review(shot,bmp,if(mode.fullFrame || mode==Mode.BATCH) Vision.full else initial,detected=initial)
        }
        adjust(review)
    }
    fun save(dao:LibraryDao,rtl:Boolean,title:String,done:()->Unit)=task {
        val r=requireNotNull(review)
        sources[cursor].edit=Edit(r.corners,r.preset,r.turns,r.editing,rtl,r.tune)
        val job=snapshot()
        if(!finalShot && mode!=Mode.BATCH){
            draftQueue.transaction { store.write(job.copy(cursor=cursor+1)) }
            cursor++
            review=null
            open()
            return@task
        }
        draftQueue.transaction { store.write(job) }
        // A process may have died between the Room transaction and journal retirement.
        if(dao.pages(doc).isEmpty()){
            val pages=store.pages(job)
            var attempted=false
            try {
                withContext(Dispatchers.IO){
                    val dir=store.output(doc)
                    check(dir.isDirectory || dir.mkdirs())
                    val sheet=if(job.mode==Mode.ID && job.shots.size==2)
                        Bitmap.createBitmap(1654,2339,Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.WHITE) }
                    else null
                    try {
                    var index=0
                    for(shot in job.shots){
                        ensureActive()
                        store.validate(shot)
                        val edit=shot.edit ?: run {
                            require(job.mode==Mode.BATCH)
                            Edit(Vision.full,shot.preset,0,false,rtl)
                        }
                        val source=decode(shot.file)
                        try {
                            val plan=Review(shot,source,edit.corners,edit.preset,edit.turns,false,tune=edit.tune)
                            repeat(if(shot.split)2 else 1){ side ->
                                val page=pages[index++]
                                val orig=File(page.originalPath)
                                val proc=File(requireNotNull(page.processedPath))
                                shot.file.inputStream().use { input ->
                                    store.publish(orig){ input.copyTo(it) }
                                }
                                check(store.digest(orig)==shot.hash)
                                val output=if(plan.copy(preset=Preset.ORIGINAL,tune=Tune()).unchanged())
                                    enhance(source,edit.preset,edit.tune)
                                else Vision.render(source,edit.corners,
                                    edit.preset,edit.turns,if(shot.split) side to edit.rtl else null,edit.tune)
                                try {
                                    if(sheet!=null) {
                                        val y=if(index==1) 800f else 1539f
                                        val scale=minOf(674f/output.width,425f/output.height)
                                        val w=output.width*scale/2
                                        val h=output.height*scale/2
                                        android.graphics.Canvas(sheet).drawBitmap(output,null,
                                            android.graphics.RectF(827f-w,y-h,827f+w,y+h),
                                            android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                                    }
                                    if(sheet==null || index!=1) store.publish(proc){
                                    check(output.compress(Bitmap.CompressFormat.JPEG,getApplication<Application>().getSharedPreferences("workspace",0).getInt("quality",95).coerceIn(75,95),it))
                                } } finally { if(output!==source)output.recycle() }
                            }
                        } finally { source.recycle() }
                    }
                    if(sheet!=null) store.publish(File(requireNotNull(pages.first().processedPath))) {
                        check(sheet.compress(Bitmap.CompressFormat.JPEG,96,it))
                    }
                    } finally { sheet?.recycle() }
                }
                currentCoroutineContext().ensureActive()
                attempted=true
                withContext(NonCancellable){
                    dao.save(DocumentEntity(doc,title,System.currentTimeMillis()),pages)
                }
            } catch(error:Throwable){
                withContext(NonCancellable+Dispatchers.IO){
                    if(!attempted || dao.pages(doc).isEmpty()) store.cleanPending(job)
                }
                throw error
            }
        }
        withContext(NonCancellable){ draftQueue.transaction { store.retire(doc) } }
        reset()
        done()
    }
    private fun reset(){
        skippedImports=0
        sources.clear()
        replacing=false
        cursor=0
        doc=UUID.randomUUID().toString()
        count=0
        review=null
        failed=false
        split=false
        state.remove<String>("mode")
        automatic=null
        state.remove<Boolean>("automatic")
    }
    fun discard(done:()->Unit={}) {
        if(busy)return
        if(sources.isEmpty()){ reset(); done(); return }
        task {
            val id=doc
            withContext(NonCancellable) {
                draftQueue.transaction { store.retire(id) }
                reset()
                done()
            }
        }
    }
}
