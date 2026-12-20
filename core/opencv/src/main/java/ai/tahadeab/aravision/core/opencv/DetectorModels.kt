package ai.tahadeab.aravision.core.opencv

import java.io.File
import java.io.InputStream
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

// edge-modelops-registry model-v1.0.6. Never accept a checksum from the download.
object DetectorModels : DetectorRegistry {
    private const val ID = "yolo11n_doc_seg"
    private const val BASE = "https://huggingface.co/tahadhiab/aravision-yolo11n-doc-seg-ncnn/resolve/0ee5d44a4452de4244589879fcf2801fdaee8e12/"
    private val pins = DetectorPins(
        "9c68bf1f3fd07af1adaa5ff3d43562f1d1a1a123674c0a13dbf0feb0f603bd33",
        "220e7772f3dbafde73df05e8e9168b5abfa7e71af40bcfb33f70516ca868a109",
        25136L, 5741616L
    )
    override fun approvedPins(model:String) = pins.takeIf { model == ID }
    private val generation = MutableStateFlow(0L)
    val version = generation.asStateFlow()
    data class Status(val present:Boolean, val active:Boolean)

    @Synchronized fun status(root:File):Status {
        val dir = File(root,"models/detector")
        val present = listOf("param","bin").any { File(dir,"$ID.$it").exists() }
        if (!present) return Status(false,false)
        val detector = NcnnYoloSegDetector(root,this)
        return try { Status(true,detector.isReady()) } finally { detector.release() }
    }

    @Synchronized fun delete(root:File) {
        val dir = File(root,"models/detector")
        check(dir.canonicalFile == dir.absoluteFile)
        try {
            for (ext in listOf("param","bin")) Files.deleteIfExists(File(dir,"$ID.$ext").toPath())
        } finally { generation.value++ }
    }

    @Synchronized fun install(root:File) {
        val parent = File(root,"models")
        check(parent.mkdirs() || parent.isDirectory)
        check(parent.canonicalFile == parent.absoluteFile)
        val target = File(parent,"detector")
        check(!target.exists() || target.list()?.isEmpty() == true)
        val stage = Files.createTempDirectory(parent.toPath(),"detector-").toFile()
        try {
            download(File(stage,"$ID.param"),pins.param,requireNotNull(pins.paramBytes))
            download(File(stage,"$ID.bin"),pins.bin,requireNotNull(pins.binBytes))
            Files.move(stage.toPath(),target.toPath(),ATOMIC_MOVE)
            generation.value++
        } finally {
            stage.deleteRecursively()
        }
    }

    private fun download(file:File, hash:String, size:Long) {
        val connection = URL(BASE + file.name).openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 15000
            connection.readTimeout = 30000
            connection.useCaches = false
            check(connection.responseCode == 200 && connection.url.protocol == "https")
            connection.inputStream.use { stageVerified(it,file,hash,size) }
        } finally { connection.disconnect() }
    }
}

internal fun stageVerified(input:InputStream, file:File, hash:String, size:Long) {
    file.outputStream().use { output ->
        val buffer = ByteArray(65536)
        var remaining = size
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            remaining -= n
            check(remaining >= 0)
            output.write(buffer,0,n)
        }
        output.fd.sync()
    }
    check(verifiedModel(file,hash,size))
}
