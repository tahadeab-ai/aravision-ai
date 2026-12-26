package ai.tahadeab.aravision

import java.io.*
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.*
import javax.crypto.spec.*

internal class UnsupportedBackup : IOException()

internal data class BackupPreview(
    val documentCount: Int,
    val pageCount: Int,
    val folderCount: Int,
    val createdAtMs: Long,
)

internal object EncryptedBackup {
    private const val BLOCK = 262144
    private val magic = "AVB2".toByteArray()

    /**
     * Authenticates and inspects an AVB2 backup archive without mutating the active database.
     */
    fun inspect(file: File, passphrase: String): BackupPreview {
        val stage = File.createTempFile("avb-inspect-", ".dir").apply {
            delete()
            mkdirs()
        }
        return try {
            val password = passphrase.toCharArray()
            try {
                file.inputStream().buffered().use { input ->
                    val plain = open(input, password) {}
                    val snapshot = Archive.read(plain, stage)
                    val latestDocTs = snapshot.docs.maxOfOrNull { it.updatedAt } ?: file.lastModified()
                    BackupPreview(
                        documentCount = snapshot.docs.size,
                        pageCount = snapshot.pages.size,
                        folderCount = snapshot.folders.size,
                        createdAtMs = latestDocTs,
                    )
                }
            } finally {
                password.fill('\u0000')
            }
        } finally {
            stage.deleteRecursively()
        }
    }

    private fun key(password: CharArray, header: ByteArray): SecretKey {
        require(password.size in 12..256)
        val spec = PBEKeySpec(password, header.copyOfRange(4,20), 600000, 256)
        return try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            try { SecretKeySpec(bytes,"AES") } finally { bytes.fill(0) }
        } finally { spec.clearPassword() }
    }

    private fun cipher(mode:Int, key:SecretKey, header:ByteArray, index:Int, length:Int):Cipher {
        val nonce = ByteBuffer.allocate(12).put(header,20,8).putInt(index).array()
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode,key,GCMParameterSpec(128,nonce))
            updateAAD(header)
            updateAAD(ByteBuffer.allocate(8).putInt(index).putInt(length).array())
        }
    }

    fun write(output:OutputStream,password:CharArray,progress:(Long)->Unit,body:(OutputStream)->Unit) {
        val header = ByteArray(28).also { SecureRandom().nextBytes(it); magic.copyInto(it) }
        val key = key(password,header)
        val out = DataOutputStream(output)
        out.write(header)
        var index=0
        var total=0L
        val stream=object:OutputStream(){
            override fun write(b:Int) = write(byteArrayOf(b.toByte()),0,1)
            override fun write(b:ByteArray,off:Int,len:Int) {
                require(len in 0..BLOCK && index<4096)
                progress(total)
                out.writeInt(len)
                out.write(cipher(Cipher.ENCRYPT_MODE,key,header,index++,len).doFinal(b,off,len))
                total+=len
            }
        }
        val buffer=stream.buffered(BLOCK)
        body(buffer)
        buffer.flush()
        stream.write(ByteArray(0),0,0)
        out.flush()
    }

    fun open(input:InputStream,password:CharArray,progress:(Long)->Unit):InputStream {
        val source=DataInputStream(input)
        val header=ByteArray(28).also { source.readFully(it) }
        if(!header.copyOfRange(0,4).contentEquals(magic)) throw UnsupportedBackup()
        val key=key(password,header)
        return object:InputStream(){
            var index=0
            var total=0L
            var current=ByteArrayInputStream(ByteArray(0))
            var ended=false
            private fun ready():Boolean {
                if(current.available()>0) return true
                if(ended) return false
                progress(total)
                val size=source.readInt()
                require(size in 0..BLOCK && index<4096)
                val bytes=ByteArray(size+16).also { source.readFully(it) }
                val plain=cipher(Cipher.DECRYPT_MODE,key,header,index++,size).doFinal(bytes)
                total+=size
                if(size==0){
                    require(source.read()==-1)
                    ended=true
                    return false
                }
                current=ByteArrayInputStream(plain)
                return true
            }
            override fun read()=if(ready()) current.read() else -1
            override fun read(b:ByteArray,off:Int,len:Int)=
                if(len==0) 0 else if(ready()) current.read(b,off,len) else -1
        }
    }
}
