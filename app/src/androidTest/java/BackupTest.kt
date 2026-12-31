package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.database.*
import androidx.test.platform.app.InstrumentationRegistry
import java.io.*
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test

class BackupTest {
    @Test fun restoreAndRecover() = runBlocking {
        val c=InstrumentationRegistry.getInstrumentation().targetContext
        check(c.packageName.endsWith(".emulator"))
        val db=LibraryDb.open(c)
        try {
            val dao=db.library()
            val org=db.organization()
            val prefs=c.getSharedPreferences("workspace",0)
            val root=File(c.filesDir,"scans").apply { mkdirs() }
            val file=File(root,"source.jpg").apply { writeBytes(ByteArray(300000){42}) }
            val id=UUID.randomUUID().toString()
            dao.save(DocumentEntity(id,"Book",3),listOf(PageEntity(UUID.randomUUID().toString(),id,0,file.path)))
            org.move(listOf(id),org.create(org.create("","Books"),"Private"))
            org.replaceTags(listOf(id),"tag")
            dao.setFavorite(id,true)
            dao.moveDocuments(listOf(id),1)
            dao.moveDocuments(listOf(id),2)
            check(prefs.edit().putInt("theme",2).putStringSet("stars",setOf("legacy")).commit())
            val pass="fixture-123456".toCharArray()
            val out=ByteArrayOutputStream()
            exportBackup(dao,org,prefs,root,File(c.noBackupFilesDir,"drafts"),"Draft",out,pass){}
            val data=out.toByteArray()
            dao.setFavorite(id,false)
            dao.moveDocuments(listOf(id),0)
            dao.moveDocuments(listOf(id),0)
            check(prefs.edit().putInt("theme",1).commit())
            val settingsBeforeRestore = prefs.all.toMap()
            suspend fun load(consent:Preview?,tick:(Long)->Unit={})=
                importBackup(dao,org,prefs,root,data.inputStream(),pass,consent,false,tick)
            val preview=load(null)
            check(preview.conflicts==1 && preview.folders==2 && dao.count().first()==1)
            // Interrupted transfer and a different valid archive after preview must
            // both leave the original library, preferences and staging area intact.
            val replacement=ByteArrayOutputStream()
            exportBackup(dao,org,prefs,root,File(c.noBackupFilesDir,"drafts"),"Draft",replacement,pass){}
            for(bytes in listOf(data.copyOf(data.size/2),replacement.toByteArray())){
                val error=runCatching {
                    importBackup(dao,org,prefs,root,bytes.inputStream(),pass,preview,true){}
                }.exceptionOrNull()
                check(error is Exception)
                check(dao.count().first()==1 && root.listFiles()!!.size==1 && file.isFile)
                check(prefs.all==settingsBeforeRestore)
            }
            check(runCatching { load(preview){ if(it<0) throw InterruptedIOException() } }.exceptionOrNull() is InterruptedIOException)
            check(dao.count().first()==1 && root.listFiles()!!.size==1)
            // A remote provider can revoke access after the archive header was read.
            val revoked=object:FilterInputStream(data.inputStream()) {
                private var remaining=4096
                override fun read(bytes:ByteArray,offset:Int,length:Int):Int {
                    if(remaining==0) throw SecurityException("fixture provider revoked")
                    val n=super.read(bytes,offset,minOf(length,remaining))
                    if(n>0) remaining-=n
                    return n
                }
            }
            check(runCatching {
                importBackup(dao,org,prefs,root,revoked,pass,preview,true){}
            }.exceptionOrNull() is SecurityException)
            // Inject a full destination without consuming actual emulator storage.
            val partial=ByteArrayOutputStream()
            val limited=object:OutputStream() {
                override fun write(value:Int) {
                    if(partial.size()>=4096) throw IOException("fixture destination full")
                    partial.write(value)
                }
            }
            check(runCatching {
                exportBackup(dao,org,prefs,root,File(c.noBackupFilesDir,"drafts"),"Draft",limited,pass){}
            }.exceptionOrNull() is IOException)
            check(partial.size()==4096)
            check(runCatching {
                importBackup(dao,org,prefs,root,partial.toByteArray().inputStream(),pass,null,true){}
            }.exceptionOrNull() is IOException)
            check(root.listFiles()!!.single()==file && file.readBytes().contentEquals(ByteArray(300000){42}))
            check(dao.count().first()==1 && prefs.all==settingsBeforeRestore)
            val orphan=File(root,"batch-"+UUID.randomUUID()).apply { mkdir() }
            File(orphan,"partial").writeText("unfinished")
            load(preview)
            recoverCopies(root,dao)
            // Running startup recovery again must preserve the committed batch.
            recoverCopies(root,dao)
            check(!orphan.exists() && dao.count().first()==2)
            val copy=dao.recent().first().single { it.id!=id }
            check(copy.favorite && copy.archived && copy.trashed)
            val original = dao.recent().first().single { it.id == id }
            check(!original.favorite && !original.archived && !original.trashed)
            check(dao.activeDocuments(listOf(id,copy.id)) == listOf(original))
            dao.moveDocuments(listOf(copy.id),0)
            val restored = dao.recent().first().single { it.id == copy.id }
            check(restored.favorite && restored.archived && !restored.trashed)
            val path=File(dao.pages(copy.id).single().originalPath)
            check(path!=file && path.readBytes().contentEquals(file.readBytes()))
            check(org.labels().first().size==2 && org.placements().first().size==2 && org.folders().first().size==4)
            val folders = org.folders().first().associateBy { it.id }
            val placements = org.placements().first().associateBy { it.documentId }
            val child = folders.getValue(placements.getValue(copy.id).folderId)
            check(child.name == "Private" && child.id != placements.getValue(id).folderId)
            check(folders.getValue(child.parent).name.startsWith("Books ("))
            check(org.labels().first().single { it.documentId == copy.id }.tag == "tag")
            check(prefs.all == settingsBeforeRestore)
        } finally { db.close() }
    }
}
