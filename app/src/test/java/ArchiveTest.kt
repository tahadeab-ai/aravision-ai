package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.database.*
import java.io.*
import java.util.UUID
import org.junit.*
import org.junit.rules.TemporaryFolder

class ArchiveTest {
    @get:Rule val tmp=TemporaryFolder()
    @Test fun roundTripAndRejectCorruption(){
        val root=tmp.newFolder()
        val doc=DocumentEntity(UUID.randomUUID().toString(),"كتاب",42)
        val pages=List(2){ i ->
            fun file(name:String)=File(root,"$name$i").apply { writeText("$name$i") }.path
            PageEntity(UUID.randomUUID().toString(),doc.id,i,file("input"),file("result"))
        }
        val s=Snapshot(listOf(doc),pages,2,1,true,true,setOf(doc.id))
        val bytes=ByteArrayOutputStream().also { Archive.write(s,root,it) }.toByteArray()
        val copy=Archive.read(bytes.inputStream(),tmp.newFolder())
        Assert.assertEquals(s,copy.copy(pages=pages))
        copy.pages.forEachIndexed { i,p ->
            Assert.assertEquals(i,p.position)
            Assert.assertEquals("input$i",File(p.originalPath).readText())
            Assert.assertEquals("result$i",File(p.processedPath!!).readText())
        }
        for(bad in listOf(bytes.dropLast(1).toByteArray(),bytes+0.toByte(),bytes.clone().apply { this[lastIndex]=(last()+1).toByte() })){
            Assert.assertThrows(Exception::class.java){ Archive.read(bad.inputStream(),tmp.newFolder()) }
        }
    }
}
