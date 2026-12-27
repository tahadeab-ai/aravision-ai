package ai.tahadeab.aravision

import android.content.SharedPreferences
import ai.tahadeab.aravision.core.database.*
import java.io.*
import java.security.*
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock

internal data class Snapshot(val docs: List<DocumentEntity>, val pages: List<PageEntity>,
    val theme: Int, val language: Int, val auto: Boolean, val hide: Boolean, val stars: Set<String>,
    val mode:Int=0,val quality:Int=95,val grid:Boolean=false,
    val trash:Set<String> = emptySet(), val archived:Set<String> = emptySet(),
    val folders:List<Folder> = emptyList(), val placements:List<Placement> = emptyList(),
    val labels:List<Label> = emptyList()) {
    fun applyTo(p: SharedPreferences) = p.edit().putInt("theme",theme).putInt("language",language)
        .putBoolean("auto",auto).putBoolean("hide",hide)
        .putInt("mode",mode).putInt("quality",quality).putBoolean("grid",grid)
        .commit()
}

internal suspend fun snapshot(dao: LibraryDao,p: SharedPreferences): Snapshot {
    val docs = dao.recent().first()
    return Snapshot(docs, dao.allPages().first(), p.getInt("theme",0),
        p.getInt("language",0),p.getBoolean("auto",false),p.getBoolean("hide",false),
        docs.filter { it.favorite }.map { it.id }.toSet(),p.getInt("mode",0),p.getInt("quality",95),
        p.getBoolean("grid",false),docs.filter { it.trashed }.map { it.id }.toSet(),
        docs.filter { it.archived }.map { it.id }.toSet())
}

internal object Archive {
    private const val VERSION = "AraVision/2"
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
    fun write(s:Snapshot,root:File,output:OutputStream, sources:Set<File> = emptySet()) {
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
                require(f in sources || f.toPath().startsWith(root.canonicalFile.toPath()))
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
            require(s.folders.size<=5000 && s.placements.size<=5000 && s.labels.size<=160000)
            writeInt(s.folders.size)
            for(f in s.folders){
                writeUTF(id(f.id)); writeUTF(f.parent); writeUTF(libraryName(f.name))
            }
            writeInt(s.placements.size)
            for(row in s.placements){ writeUTF(id(row.documentId)); writeUTF(id(row.folderId)) }
            writeInt(s.labels.size)
            for(row in s.labels){ writeUTF(id(row.documentId)); writeUTF(libraryName(row.tag)) }
            require(size()<=MAX && size()-payload<=8388608)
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
            if(readUTF()!=VERSION) throw UnsupportedBackup()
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
                val doc=DocumentEntity(nextId(),readUTF(),readLong(),
                    favorite=readBoolean(), trashed=readBoolean(), archived=readBoolean())
                docs.add(doc)
                if(doc.favorite) stars.add(doc.id)
                if(doc.trashed) trash.add(doc.id)
                if(doc.archived) archived.add(doc.id)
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
            val remaining=limited.left
            fun budget(){ require(metadata+remaining-limited.left<=8388608) }
            val folders=List(readInt().also { require(it in 0..5000) }){
                budget()
                val uid=nextId()
                val parent=readUTF()
                val name=libraryName(readUTF())
                Folder(uid,parent,name,name.lowercase())
            }
            val parents=folders.associate { it.id to it.parent }
            val valid=mutableSetOf("")
            for(f in folders){
                var node=f.id
                val chain=mutableSetOf<String>()
                while(node !in valid){
                    require(chain.add(node))
                    node=parents.getValue(node)
                }
                valid.addAll(chain)
            }
            require(folders.distinctBy { it.parent to it.normalized }.size==folders.size)
            val ids=docs.map { it.id }.toSet()
            fun document()=readUTF().also { require(it in ids) }
            val placements=List(readInt().also { require(it in 0..docs.size) }){
                budget()
                Placement(document(),readUTF().also { require(it in parents) })
            }
            require(placements.distinctBy { it.documentId }.size==placements.size)
            val labels=List(readInt().also { require(it in 0..32*docs.size) }){
                budget()
                Label(document(),libraryName(readUTF()).lowercase())
            }
            budget()
            require(labels.toSet().size==labels.size && labels.groupingBy { it.documentId }.eachCount().values.all { it<=32 })
            val expected=ByteArray(32)
            DataInputStream(input).readFully(expected)
            require(input.read()==-1 && MessageDigest.isEqual(hash.digest(),expected))
            return Snapshot(docs,pages,theme,language,auto,hide,stars,mode,quality,grid,trash,archived,folders,placements,labels)
        }
    }
}

internal data class Preview(
    val hash: List<Byte>,
    val documents: Int,
    val pages: Int,
    val folders: Int,
    val conflicts: Int,
    val createdAtMs: Long = 0L,
) {
    fun toBackupPreview(): BackupPreview = BackupPreview(documents, pages, folders, createdAtMs)
}

internal suspend fun exportBackup(dao:LibraryDao,org:OrganizationDao,p:SharedPreferences,root:File,
    drafts:File,title:String,out:OutputStream,password:CharArray,progress:(Long)->Unit) {
    val sources=ai.tahadeab.aravision.feature.scanner.recoverableSources(drafts,root)
    var s=snapshot(dao,p).copy(folders=org.folders().first(),placements=org.placements().first(),
        labels=org.labels().first())
    val hidden=p.getStringSet("private_ids",emptySet()).orEmpty()
    s=s.copy(docs=s.docs.filterNot { it.id in hidden },pages=s.pages.filterNot { it.documentId in hidden },
        placements=s.placements.filterNot { it.documentId in hidden },labels=s.labels.filterNot { it.documentId in hidden },
        stars=s.stars-hidden,archived=s.archived-hidden,trash=s.trash-hidden)
    if(sources.isNotEmpty()){
        val doc=DocumentEntity(UUID.randomUUID().toString(),title,System.currentTimeMillis())
        s=s.copy(docs=s.docs+doc,pages=s.pages+sources.mapIndexed { index,file ->
            PageEntity(UUID.randomUUID().toString(),doc.id,index,file.path)
        })
    }
    EncryptedBackup.write(out,password,progress){ Archive.write(s,root,it,sources.toSet()) }
}

// Preview and confirmation both authenticate the complete stream. Bind consent to
// the exact selected bytes, even if a document provider changes between opens.
internal suspend fun importBackup(dao:LibraryDao,org:OrganizationDao,p:SharedPreferences,root:File,
    input:InputStream,password:CharArray,approved:Preview?,settings:Boolean,progress:(Long)->Unit):Preview =
    copyLock.withLock {
        root.mkdirs()
        val stage=File(root,"batch-"+UUID.randomUUID())
        check(stage.mkdir())
        var submitted=false
        try {
            val digest=MessageDigest.getInstance("SHA-256")
            val stream=EncryptedBackup.open(DigestInputStream(input,digest),password,progress)
            val s=Archive.read(stream,stage)
            // Preview needs only document identities, never the existing library's OCR payload.
            val existing=dao.recent().first()
            val ids=existing.map { it.id }.toSet()
            val titles=existing.map { it.title }.toSet()
            val preview=Preview(digest.digest().toList(),s.docs.size,s.pages.size,s.folders.size,
                s.docs.count { it.id in ids || it.title in titles },
                s.docs.maxOfOrNull { it.updatedAt } ?: 0L)
            if(approved==null) return@withLock preview
            require(approved==preview)
            fun fresh()=UUID.randomUUID().toString()
            val documents=s.docs.associate { it.id to if(it.id in ids) fresh() else it.id }
            fun doc(id:String)=documents.getValue(id)
            val folders=s.folders.associate { it.id to fresh() } + ("" to "")
            val names=org.folders().first().filter { it.parent.isEmpty() }.map { it.normalized }.toMutableSet()
            val rows=s.folders.map { f ->
                var name=f.name
                if(f.parent.isEmpty() && !names.add(f.normalized)){
                    name=f.name.take(116).trimEnd()+" ("+fresh()+")"
                    names.add(name)
                }
                Folder(folders.getValue(f.id),folders.getValue(f.parent),name,name.lowercase())
            }
            // The decoded flags travel with each row, including when its ID changes.
            val docs=s.docs.map { it.copy(id=doc(it.id)) }
            val pages=s.pages.map { it.copy(id=fresh(),documentId=doc(it.documentId)) }
            val placements=s.placements.map { Placement(doc(it.documentId),folders.getValue(it.folderId)) }
            val labels=s.labels.map { Label(doc(it.documentId),it.tag) }
            progress(-1)
            // After submission only recovery may delete files, even on a lost commit reply.
            submitted=true
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                dao.importLibrary(docs,pages,rows,placements,labels)
                // Lifecycle flags are already committed with their documents. Leave
                // legacy preference sets untouched and restore settings only by choice.
                if(settings && !s.applyTo(p)) throw SettingsFailure()
            }
            preview
        } finally {
            if(!submitted || stage.list()?.isEmpty()==true) stage.deleteRecursively()
        }
    }

internal class SettingsFailure : IOException()
