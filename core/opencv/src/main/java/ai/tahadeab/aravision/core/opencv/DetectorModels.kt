package ai.tahadeab.aravision.core.opencv

import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.InputStream
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

// edge-modelops-registry model-v1.0.7. Never accept a checksum from the download.
object DetectorModels : DetectorRegistry {
    private const val ID = "yolo11n_doc_seg"
    private const val BASE = "https://huggingface.co/tahadhiab/aravision-yolo11n-doc-seg-ncnn/resolve/5b0036a03ec6d6e55cd757765b070c5657e08d21/"
    private val pins = DetectorPins(
        "9c68bf1f3fd07af1adaa5ff3d43562f1d1a1a123674c0a13dbf0feb0f603bd33",
        "3ee785329962db6a16d6c86f641650441c7c4a5de78de62dd950cb3dfda5e0a4",
        25136L, 5741616L
    )
    const val revision = "5b0036a0"
    val totalBytes: Long get() = requireNotNull(pins.paramBytes) + requireNotNull(pins.binBytes)
    @Synchronized fun storedBytes(root: File): Long {
        val dir = File(root.canonicalFile, "models/detector")
        check(dir.canonicalFile == dir.absoluteFile)
        return listOf("param", "bin").sumOf { File(dir, "$ID.$it").length() }
    }
    override fun approvedPins(model:String) = pins.takeIf { model == ID }
    private val generation = MutableStateFlow(0L)
    val version = generation.asStateFlow()
    data class Status(val present:Boolean, val active:Boolean)

    @Synchronized fun status(root:File):Status {
        val dir = File(root.canonicalFile,"models/detector")
        val present = listOf("param","bin").any { File(dir,"$ID.$it").exists() }
        if (!present) return Status(false,false)
        val detector = NcnnYoloSegDetector(root,this)
        return try { Status(true,detector.isReady()) } finally { detector.release() }
    }

    @Synchronized fun delete(root:File) {
        val dir = File(root.canonicalFile,"models/detector")
        check(dir.canonicalFile == dir.absoluteFile)
        try {
            for (ext in listOf("param","bin")) Files.deleteIfExists(File(dir,"$ID.$ext").toPath())
        } finally { generation.value++; state.value = DownloadState.Idle }
    }

    private val state = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val progress = state.asStateFlow()

    @Synchronized fun install(root:File, job:kotlinx.coroutines.Job) {
        val total = requireNotNull(pins.paramBytes) + requireNotNull(pins.binBytes)
        var count = 0L
        try {
            val dir = File(root.canonicalFile,"models/detector")
            check(dir.canonicalFile == dir.absoluteFile && (dir.mkdirs() || dir.isDirectory))
            state.value = DownloadState.Downloading(0,0,total)
            val files = listOf(Triple("$ID.param",pins.param,requireNotNull(pins.paramBytes)),
                Triple("$ID.bin",pins.bin,requireNotNull(pins.binBytes)))
            val staged = files.map { File(dir,".tmp-" + it.first) }
            try {
                files.forEachIndexed { i,(name,hash,size) ->
                    job.ensureActive()
                    val file = staged[i]
                    Files.deleteIfExists(file.toPath())
                    fetch(URL(BASE+name)) { input ->
                        stageVerified(input,file,hash,size,{ job.ensureActive() }) { bytes ->
                            count += bytes
                            state.value = DownloadState.Downloading((100*count/total).toInt(),count,total)
                            if (count == total) state.value = DownloadState.Verifying
                        }
                    }
                }
                job.ensureActive()
                staged.forEachIndexed { i,file -> publish(file,File(dir,files[i].first)) }
                generation.value++
                check(status(root).active)
                state.value = DownloadState.Active
            } finally { staged.forEach { Files.deleteIfExists(it.toPath()) } }
        } catch (e:Exception) {
            state.value = if (!job.isActive) DownloadState.Idle else
                DownloadState.Error(when(e) {
                    is HttpFailure -> "HTTP ${e.code}"
                    is java.io.IOException -> "network"
                    else -> "verification"
                })
            throw e
        }
    }
}

sealed interface DownloadState {
    object Idle:DownloadState
    data class Downloading(val percent:Int,val downloadedBytes:Long,val totalBytes:Long):DownloadState
    object Verifying:DownloadState
    object Active:DownloadState
    data class Error(val reason:String):DownloadState
}

internal fun publish(stage:File,target:File) {
    Files.move(stage.toPath(),target.toPath(),ATOMIC_MOVE,java.nio.file.StandardCopyOption.REPLACE_EXISTING)
}

private class HttpFailure(val code:Int):java.io.IOException()

internal fun follow(start:URL, request:(URL)->Pair<Int,String?>) {
    var current = start
    repeat(7) {
        require(current.protocol == "https")
        val (code,location) = request(current)
        when(code) {
            200 -> return
            301,302,303,307,308 -> current = URL(current,location ?: throw HttpFailure(code))
            else -> throw HttpFailure(code)
        }
    }
    throw java.io.IOException("Redirect limit")
}

internal fun fetch(start:URL, offset:Long=0, consume:(InputStream)->Unit) = follow(start) { url ->
    val connection = url.openConnection() as HttpsURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("User-Agent","AraVision-AI/0.4.0")
        connection.connectTimeout = 15000
        connection.readTimeout = 15000
        connection.useCaches = false
        if(offset>0) connection.setRequestProperty("Range","bytes=$offset-")
        connection.setRequestProperty("Accept-Encoding","identity")
        val code = connection.responseCode
        if (code == 206 && offset>0) {
            check(connection.getHeaderField("Content-Range")?.startsWith("bytes $offset-")==true)
            connection.inputStream.use(consume)
        } else if(code==200) {
            if(offset>0) throw RangeIgnored()
            connection.inputStream.use(consume)
        } else if(code==206) throw java.io.IOException()
        (if(code==206) 200 else code) to connection.getHeaderField("Location")
    } finally { connection.disconnect() }
}

internal fun stageVerified(input:InputStream, file:File, hash:String, size:Long,
    checkpoint:()->Unit = {}, progress:(Int)->Unit = {}) {
    file.outputStream().use { output ->
        val buffer = ByteArray(65536)
        var remaining = size
        while (true) {
            checkpoint()
            val n = input.read(buffer)
            if (n < 0) break
            remaining -= n
            check(remaining >= 0)
            output.write(buffer,0,n)
            progress(n)
        }
        output.fd.sync()
    }
    check(hash.length == 64 && verifiedModel(file,hash,size))
}

object TextModels {
    private val files=listOf(
        Triple("ara.traineddata",1432056L,"e3206d3dc87fd50c24a0fb9f01838615911d25168f4e64415244b67d2bb3e729"),
        Triple("eng.traineddata",4113088L,"7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2"))
    const val revision = "87416418"
    val totalBytes = files.sumOf { it.second }
    data class Status(val storedBytes: Long, val verified: Boolean)
    private fun directory(root: File) = File(root.canonicalFile, "tessdata").also {
        check(it.canonicalFile == it.absoluteFile)
    }

    @Synchronized fun status(root: File): Status {
        val dir = directory(root)
        return Status(files.sumOf { File(dir, it.first).length() },
            files.all { (name, size, hash) -> verifiedModel(File(dir, name), hash, size) })
    }

    @Synchronized fun delete(root: File) {
        val dir = directory(root)
        files.forEach { Files.deleteIfExists(File(dir, it.first).toPath()) }
    }

    @Synchronized fun prepare(root:File,job:kotlinx.coroutines.Job) {
        val dir=File(root.canonicalFile,"tessdata")
        check(dir.canonicalFile==dir.absoluteFile && (dir.mkdirs() || dir.isDirectory))
        for((name,size,hash) in files) {
            job.ensureActive()
            val target=File(dir,name)
            if(verifiedModel(target,hash,size)) continue
            val stage=File.createTempFile(".tmp-","ocr",dir)
            try {
                fetch(URL("https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/87416418657359cb625c412a48b6e1d6d41c29bd/"+name)) {
                    stageVerified(it,stage,hash,size,{job.ensureActive()})
                }
                publish(stage,target)
            } finally { stage.delete() }
        }
    }
}
