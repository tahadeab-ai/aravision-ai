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
        val s=Snapshot(listOf(doc.copy(favorite=true, archived=true, trashed=true)),pages,
            2,1,true,true,setOf(doc.id),trash=setOf(doc.id),archived=setOf(doc.id))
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

    @Test fun authenticatedRecords() {
        val pass="test-only-كلمة".toCharArray()
        val plain=ByteArray(600000) { (it%251).toByte() }
        fun encode()=ByteArrayOutputStream().also { out ->
            EncryptedBackup.write(out,pass,{}) { it.write(plain,0,200000); it.write(plain,200000,200000); it.write(plain,400000,200000) }
        }.toByteArray()
        fun decode(bytes:ByteArray,password:CharArray=pass)=
            EncryptedBackup.open(bytes.inputStream(),password,{}).readBytes()
        val bytes=encode()
        Assert.assertArrayEquals(plain,decode(bytes))
        Assert.assertFalse(bytes.contentEquals(encode()))
        Assert.assertThrows(javax.crypto.BadPaddingException::class.java){ decode(bytes,"wrong-password".toCharArray()) }
        Assert.assertThrows(UnsupportedBackup::class.java){ decode(bytes.clone().apply { this[3]=49 }) }
        for(i in listOf(5,22,100,bytes.lastIndex)){
            Assert.assertThrows(javax.crypto.BadPaddingException::class.java){
                decode(bytes.clone().apply { this[i]=(this[i].toInt() xor 1).toByte() })
            }
        }
        for(bad in listOf(bytes.copyOf(bytes.size-20),bytes+1.toByte(),bytes.copyOf(13),
            bytes.clone().apply { this[28]=127 })){
            Assert.assertThrows(Exception::class.java){ decode(bad) }
        }
    }
}
