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
            check(prefs.edit().putInt("theme",2).commit())
            val pass="fixture-123456".toCharArray()
            val out=ByteArrayOutputStream()
            exportBackup(dao,org,prefs,root,File(c.noBackupFilesDir,"drafts"),"Draft",out,pass){}
            val data=out.toByteArray()
            check(prefs.edit().putInt("theme",1).commit())
            suspend fun load(consent:Preview?,tick:(Long)->Unit={})=
                importBackup(dao,org,prefs,root,data.inputStream(),pass,consent,false,tick)
            val preview=load(null)
            check(preview.conflicts==1 && preview.folders==2 && dao.count().first()==1)
            check(runCatching { load(preview){ if(it<0) throw InterruptedIOException() } }.exceptionOrNull() is InterruptedIOException)
            check(dao.count().first()==1 && root.listFiles()!!.size==1)
            val orphan=File(root,"batch-"+UUID.randomUUID()).apply { mkdir() }
            File(orphan,"partial").writeText("unfinished")
            load(preview)
            recoverCopies(root,dao)
            check(!orphan.exists() && dao.count().first()==2)
            val copy=dao.recent().first().single { it.id!=id }
            check(copy.favorite && copy.archived && !copy.trashed)
            val path=File(dao.pages(copy.id).single().originalPath)
            check(path!=file && path.readBytes().contentEquals(file.readBytes()))
            check(org.labels().first().size==2 && org.placements().first().size==2 && org.folders().first().size==4)
            check(prefs.getInt("theme",0)==1 && prefs.getStringSet("stars",null)!!.size==2)
        } finally { db.close() }
    }
}
