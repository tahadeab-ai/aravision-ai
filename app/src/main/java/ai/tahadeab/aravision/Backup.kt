package ai.tahadeab.aravision

import android.content.SharedPreferences
import ai.tahadeab.aravision.core.database.*
import java.io.*
import java.security.*
import java.util.UUID
import kotlinx.coroutines.flow.first

internal class BackupConflict : IOException()
internal data class Snapshot(val docs: List<DocumentEntity>, val pages: List<PageEntity>,
    val theme: Int, val language: Int, val auto: Boolean, val hide: Boolean, val stars: Set<String>,
    val mode:Int=0,val quality:Int=95,val grid:Boolean=false,
    val trash:Set<String> = emptySet(), val archived:Set<String> = emptySet()) {
    fun applyTo(p: SharedPreferences) = p.edit().putInt("theme",theme).putInt("language",language)
        .putBoolean("auto",auto).putBoolean("hide",hide).putStringSet("stars",stars)
        .putInt("mode",mode).putInt("quality",quality).putBoolean("grid",grid)
        .putStringSet("trash",trash).putStringSet("archived",archived).commit()
}

internal suspend fun snapshot(dao: LibraryDao,p: SharedPreferences): Snapshot {
    val docs = dao.recent().first()
    return Snapshot(docs, dao.allPages().first(), p.getInt("theme",0),
        p.getInt("language",0),p.getBoolean("auto",false),p.getBoolean("hide",false),
        p.getStringSet("stars",emptySet()).orEmpty().toSet(),p.getInt("mode",0),p.getInt("quality",95),
        p.getBoolean("grid",false),p.getStringSet("trash",emptySet()).orEmpty().toSet(),
        p.getStringSet("archived",emptySet()).orEmpty().toSet())
}

internal object Archive {
    private const val VERSION = "AraVision/1"
    private const val MAX = 536870912L
    private fun id(s:String) = s.also { require(UUID.fromString(it).toString()==it) }
    private fun transfer(input:InputStream,out:OutputStream,size:Long) {
        require(size in 1L..67108864L)
        val buffer=ByteArray(32768)
        var left=size
        while(left>0){
            val n=input.read(buffer,0,minOf(left,buffer.size.toLong()).toInt())
            if(n<=0) throw EOFException()
            out.write(buffer,0,n)
            left-=n
        }
    }
    fun write(s:Snapshot,root:File,output:OutputStream) {
        val hash=MessageDigest.getInstance("SHA-256")
        val data=DataOutputStream(DigestOutputStream(output,hash))
        val groups=s.pages.groupBy { it.documentId }
        require(s.docs.size<=5000 && s.pages.size<=10000)
        val seen=mutableSetOf<String>()
        var payload=0L
        with(data){
            writeUTF(VERSION)
            writeInt(s.theme); writeInt(s.language); writeBoolean(s.auto); writeBoolean(s.hide)
            writeInt(s.mode); writeInt(s.quality); writeBoolean(s.grid)
            writeInt(s.docs.size)
            fun blob(path:String){
                val f=File(path).canonicalFile
                require(f.toPath().startsWith(root.canonicalFile.toPath()))
                val length=f.length()
                require(size()+length<=MAX)
                payload+=length
                writeLong(length)
                f.inputStream().use { transfer(it,data,length) }
            }
            for(d in s.docs){
                require(seen.add(d.id))
                writeUTF(id(d.id)); writeUTF(d.title); writeLong(d.updatedAt); writeBoolean(d.id in s.stars); writeBoolean(d.id in s.trash); writeBoolean(d.id in s.archived)
                val pages=groups.getValue(d.id)
                writeInt(pages.size)
                pages.forEachIndexed { i,p ->
                    require(p.position==i && seen.add(p.id))
                    writeUTF(id(p.id))
                    for(value in listOf(p.ocrText,p.ocrConfidence?.toString(),p.aiStructuredJson,
                        p.visualCaption,p.embeddingStatus,p.processedByModel)){
                        writeBoolean(value!=null)
                        if(value!=null) writeUTF(value)
                    }
                    blob(p.originalPath)
                    writeBoolean(p.processedPath!=null)
                    p.processedPath?.let { blob(it) }
                    require(size()<=MAX && size()-payload<=8388608)
                }
            }
            flush()
        }
        output.write(hash.digest())
    }

    fun read(input:InputStream,stage:File):Snapshot {
        val hash=MessageDigest.getInstance("SHA-256")
        val limited=object:FilterInputStream(input){
            var left=MAX
            override fun read():Int { require(--left>=0); return super.read() }
            override fun read(b:ByteArray,off:Int,len:Int):Int {
                val n=super.read(b,off,len)
                if(n>0) { left-=n; require(left>=0) }
                return n
            }
        }
        val data=DataInputStream(DigestInputStream(limited,hash))
        val docs=mutableListOf<DocumentEntity>()
        val pages=mutableListOf<PageEntity>()
        val stars=mutableSetOf<String>()
        val seen=mutableSetOf<String>()
        with(data){
            require(readUTF()==VERSION)
            val theme=readInt(); val language=readInt()
            require(theme in 0..2 && language in 0..2)
            val auto=readBoolean(); val hide=readBoolean()
            val mode=readInt(); val quality=readInt(); val grid=readBoolean()
            require(mode in 0..3 && quality in listOf(75,85,95))
            val trash=mutableSetOf<String>()
            val archived=mutableSetOf<String>()
            fun nextId()=id(readUTF()).also { require(seen.add(it)) }
            fun optional()=if(readBoolean()) readUTF() else null
            var metadata=0L
            repeat(readInt().also { require(it in 0..5000) }){
                val start=limited.left
                val doc=DocumentEntity(nextId(),readUTF(),readLong())
                docs.add(doc)
                if(readBoolean()) stars.add(doc.id)
                if(readBoolean()) trash.add(doc.id)
                if(readBoolean()) archived.add(doc.id)
                metadata+=start-limited.left
                repeat(readInt().also { require(it in 1..(10000-pages.size)) }) { pos ->
                    val before=limited.left
                    val pid=nextId()
                    val ocr=optional(); val confidence=optional()?.toFloat()
                    val json=optional(); val caption=optional(); val status=requireNotNull(optional())
                    val model=optional()
                    metadata+=before-limited.left
                    require(metadata<=8388608)
                    fun blob(suffix:String):String {
                        val f=File(stage,pid+suffix)
                        require(f.createNewFile())
                        f.outputStream().use { transfer(data,it,readLong()) }
                        return f.path
                    }
                    pages.add(PageEntity(pid,doc.id,pos,blob("_orig"),if(readBoolean()) blob(".jpg") else null,
                        ocr,confidence,json,caption,status,model))
                }
            }
            val expected=ByteArray(32)
            DataInputStream(input).readFully(expected)
            require(input.read()==-1 && MessageDigest.isEqual(hash.digest(),expected))
            return Snapshot(docs,pages,theme,language,auto,hide,stars,mode,quality,grid,trash,archived)
        }
    }
}

internal suspend fun restoreBackup(dao:LibraryDao,p:SharedPreferences,root:File,input:InputStream):Snapshot {
    root.mkdirs()
    val stage=java.nio.file.Files.createTempDirectory(root.toPath(),"restore").toFile()
    var done=false
    try {
        val s=Archive.read(input,stage)
        val old=snapshot(dao,p)
        val ids=old.docs.map { it.id }.toSet()
        val pageIds=old.pages.map { it.id }.toSet()
        if(s.docs.any { it.id in ids } || s.pages.any { it.id in pageIds }) throw BackupConflict()
        try {
            check(s.copy(stars=old.stars+s.stars,trash=old.trash+s.trash,archived=old.archived+s.archived).applyTo(p))
            dao.restore(s.docs,s.pages)
            done=true
            return s
        } finally {
            if(!done) check(old.applyTo(p))
        }
    } finally {
        if(!done) stage.deleteRecursively()
    }
}
