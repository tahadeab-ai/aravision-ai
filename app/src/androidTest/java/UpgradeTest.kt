package ai.tahadeab.aravision

import androidx.test.platform.app.InstrumentationRegistry
import ai.tahadeab.aravision.core.database.*
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.UUID
import org.junit.Test

class UpgradeTest {
    @Test fun preserve() {
        val step=InstrumentationRegistry.getArguments().getString("phase") ?: return
        val c=InstrumentationRegistry.getInstrumentation().targetContext
        check(c.packageName.endsWith(".emulator"))
        val db=LibraryDb.open(c)
        val dao=db.library()
        val p=c.getSharedPreferences("workspace",0)
        val root=File(c.filesDir,"scans").apply { mkdirs() }
        val archive=File(c.filesDir,"bridge.avb")
        val draft=File(c.noBackupFilesDir,"drafts/probe").apply { parentFile!!.mkdirs() }
        val id=UUID.nameUUIDFromBytes("test".toByteArray()).toString()
        try {
            runBlocking {
                if(step=="seed"){
                    val file=File(root,"probe.jpg").apply { writeText("original") }
                    val page=PageEntity(UUID.randomUUID().toString(),id,0,file.path)
                    dao.save(DocumentEntity(id,"probe",10),listOf(page))
                    check(p.edit().putInt("theme",2).commit())
                    archive.outputStream().use { Archive.write(snapshot(dao,p),root,it) }
                }
                if(step=="restore"){
                    archive.inputStream().use { restoreBackup(dao,p,root,it) }
                    draft.writeText("draft")
                }
                check(File(dao.pages(id).single().originalPath).digest()=="original".toByteArray().sha())
                check(p.getInt("theme",0)==2)
                if(step=="upgrade"){
                    check(c.installedCode==6 && draft.readText()=="draft")
                    check(c.checkSelfPermission(android.Manifest.permission.CAMERA)==android.content.pm.PackageManager.PERMISSION_DENIED)
                }
            }
        } finally { db.close() }
    }
}
