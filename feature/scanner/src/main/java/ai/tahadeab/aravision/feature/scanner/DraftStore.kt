package ai.tahadeab.aravision.feature.scanner

import ai.tahadeab.aravision.core.database.*
import ai.tahadeab.aravision.core.opencv.*
import ai.tahadeab.aravision.core.opencv.Geometry.Pt
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

internal data class Edit(val corners:Array<Pt>,val preset:Preset,val turns:Int,
                         val editing:Boolean,val rtl:Boolean,val tune:Tune=Tune())

internal data class Draft(val id:String,val mode:Mode,val split:Boolean,val shots:List<Shot>,
                         val cursor:Int,val reviewing:Boolean)

internal class DraftStore(root:File, scans:File,
                          private val free:(File)->Long={it.usableSpace}) {
    // Android may alias /data/user/0 to /data/data. Normalize trusted roots only.
    private val root=root.canonicalFile
    private val scans=scans.canonicalFile
    private val record=File(this.root,"current.json")
    private fun child(dir:File,name:String):File {
        require(dir.absoluteFile==dir.canonicalFile)
        return File(dir,name).also { require(it.absoluteFile==it.canonicalFile && it.parentFile==dir) }
    }
    private fun uuid(s:String)=UUID.fromString(s).toString().also { require(it==s) }
    fun directory(id:String)=child(root,uuid(id))
    fun output(id:String)=child(scans,uuid(id))
    fun target(id:String):File {
        val dir=directory(id)
        check(dir.isDirectory || dir.mkdirs())
        if(free(dir)<1024L*1024) throw IOException("Insufficient capture storage")
        return child(dir,UUID.randomUUID().toString()+".jpg")
    }
    fun captureStage(id:String):File {
        val dest=target(id)
        return child(dest.parentFile!!,dest.name+".part")
    }
    fun completeCapture(id:String,stage:File):File {
        require(stage==child(directory(id),stage.name) && stage.name.endsWith(".jpg.part"))
        val file=input(id,stage.name.removeSuffix(".part"))
        check(!file.exists())
        Files.move(stage.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE)
        return file
    }
    // Only unfinished CameraX outputs are eligible. Never infer abandonment from draft age.
    fun cleanStages(now:Long=System.currentTimeMillis()){
        root.listFiles()?.forEach { dir ->
            if(!dir.isDirectory || dir.canonicalFile!=dir ||
                runCatching { uuid(dir.name) }.isFailure) return@forEach
            for(file in dir.listFiles().orEmpty()){
                if(file.isFile && file.canonicalFile==file && file.name.endsWith(".jpg.part") &&
                    runCatching { uuid(file.name.removeSuffix(".jpg.part")) }.isSuccess &&
                    file.lastModified() in 1L..(now-86_400_000L)) file.delete()
            }
        }
    }
    fun digest(file:File):String {
        val md=MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer=ByteArray(65536)
            while(true){
                val n=input.read(buffer)
                if(n<0) break
                md.update(buffer,0,n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
    private fun input(id:String,name:String):File {
        uuid(name.substringBeforeLast('.'))
        require(name.substringAfterLast('.').matches(Regex("[A-Za-z0-9]{1,12}")))
        return child(directory(id),name)
    }
    fun write(job:Draft) {
        val items=JSONArray()
        for(shot in job.shots){
            require(input(job.id,shot.file.name)==shot.file)
            val item=JSONObject().put("file",shot.file.name).put("hash",shot.hash)
                .put("split",shot.split).put("preset",shot.preset.name)
            shot.page?.let { page ->
                item.put("gutter",page.gutter).put("orientation",page.turns).put("right",page.right)
            }
            shot.edit?.let { e ->
                val points=JSONArray()
                for(p in e.corners) points.put(p.x).put(p.y)
                item.put("points",points).put("turns",e.turns).put("editing",e.editing)
                    .put("tone",JSONArray(listOf(e.tune.light,e.tune.contrast,e.tune.saturation,
                        e.tune.sharp,e.tune.noise,e.tune.shadows,e.tune.warmth)))
                    .put("filter",e.preset.name).put("rtl",e.rtl)
            }
            items.put(item)
        }
        val bytes=JSONObject().put("v",1).put("id",job.id).put("mode",job.mode.name)
            .put("split",job.split).put("cursor",job.cursor).put("review",job.reviewing)
            .put("shots",items).toString().toByteArray()
        if(free(root)<bytes.size+4096) throw IOException("Insufficient draft storage")
        val stage=child(root,"current.tmp")
        try {
            stage.outputStream().use { it.write(bytes); it.fd.sync() }
            Files.move(stage.toPath(),record.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
        } finally { stage.delete() }
    }
    fun read():Draft? {
        if(!record.exists())return null
        val obj=JSONObject(child(root,record.name).readText())
        require(obj.getInt("v")==1)
        val id=uuid(obj.getString("id"))
        val items=obj.getJSONArray("shots")
        val shots=List(items.length()){ i ->
            val item=items.getJSONObject(i)
            val file=input(id,item.getString("file"))
            val edit=item.optJSONArray("points")?.let { a ->
                require(a.length()==8)
                val q=Array(4){ Pt(a.getDouble(2*it),a.getDouble(2*it+1)) }
                require(Geometry.area(q)>.001)
                Edit(q,Preset.valueOf(item.getString("filter")),item.getInt("turns").also {require(it in 0..3)},
                    item.getBoolean("editing"),item.getBoolean("rtl"),item.optJSONArray("tone")?.let { a ->
                        Tune(a.getInt(0),a.getInt(1),a.getInt(2),a.getInt(3),a.getInt(4),a.getInt(5),a.getInt(6))
                    } ?: Tune())
            }
            Shot(file,item.getBoolean("split"),Preset.valueOf(item.getString("preset")),item.getString("hash"),edit,
                if(item.has("gutter")) BookPage(item.getDouble("gutter"),item.getInt("orientation"),
                    item.getBoolean("right")) else null)
        }
        val cursor=obj.getInt("cursor")
        require(cursor in shots.indices && (obj.getString("mode")=="BATCH" || shots.take(cursor).all { it.edit!=null }))
        return Draft(id,Mode.restore(obj.getString("mode")),obj.getBoolean("split"),shots,cursor,obj.getBoolean("review"))
    }
    fun validate(shot:Shot) {
        require(shot.file.canonicalFile==shot.file && shot.file.isFile && digest(shot.file)==shot.hash)
    }
    // Derive all output paths from the job ID and page index, never from persisted paths.
    fun pages(job:Draft):List<PageEntity> = buildList {
        for(shot in job.shots) repeat(if(shot.split)2 else 1){
            val id=UUID.nameUUIDFromBytes((job.id+"-"+size).toByteArray()).toString()
            val dir=output(job.id)
            add(PageEntity(id,job.id,size,child(dir,id+"_orig."+shot.file.extension).path,
                child(dir,id+if(job.mode==Mode.ID && size==0) "_a4.jpg" else "_proc.jpg").path))
        }
    }
    fun publish(file:File, write:(java.io.FileOutputStream)->Unit) {
        val stage=child(file.parentFile!!,file.name+".part")
        check(!file.exists() && stage.createNewFile())
        try {
            stage.outputStream().use { write(it); it.fd.sync() }
            Files.move(stage.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE)
        } finally { stage.delete() }
    }
    fun cleanPending(job:Draft) {
        pages(job).forEach { page ->
            File(page.originalPath+".part").delete()
            File(requireNotNull(page.processedPath)+".part").delete()
            File(page.originalPath).delete()
            File(requireNotNull(page.processedPath)).delete()
        }
        output(job.id).delete()
    }
    fun retire(id:String) {
        require(read()?.id==id || !record.exists())
        check(!record.exists() || record.delete())
        val dir=directory(id)
        dir.listFiles()?.filter { it.isFile && it.canonicalFile==it &&
            it.name.matches(Regex("[a-f0-9-]{36}[.][A-Za-z0-9]{1,12}")) }?.forEach { it.delete() }
        dir.delete()
    }
}

// Export only validated source images. Never serialize scanner state or device paths.
fun recoverableSources(root:File, scans:File):List<File> {
    val store=DraftStore(root,scans)
    val draft=store.read() ?: return emptyList()
    return draft.shots.distinctBy { it.file }.map { store.validate(it); it.file }
}
