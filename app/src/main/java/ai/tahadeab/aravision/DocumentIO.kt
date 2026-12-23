package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.database.*
import ai.tahadeab.aravision.core.pdf.*
import ai.tahadeab.aravision.feature.scanner.*
import android.content.*
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock

private const val OUTPUT_LIMIT = 256L * 1024 * 1024

internal fun isPdfOriginal(file: File): Boolean = file.inputStream().use {
    val header = ByteArray(5)
    it.read(header) == 5 && header.contentEquals("%PDF-".toByteArray())
}

// The first page keeps the source PDF and its rendered preview. Other pages
// hold only previews. Both paths survive the existing backup and copy formats.
internal suspend fun importBatch(ctx: Context, dao: LibraryDao, uris: List<Uri>, declared: String? = null) =
    copyLock.withLock {
        require(uris.size in 1..20)
        val root = File(ctx.filesDir,"scans").apply { mkdirs() }
        require(!java.nio.file.Files.isSymbolicLink(root.toPath()))
        val dir = File(root,"batch-" + UUID.randomUUID())
        check(dir.mkdir())
        var committing = false
        try {
            val pages = mutableListOf<PageEntity>()
            val names = dao.recent().first().map { it.title.lowercase() }.toMutableSet()
            var remaining = 64L * 1024 * 1024
            var previews = 0L
            val docs = uris.distinct().map { uri ->
                val id = UUID.randomUUID().toString()
                val original = File(dir,id)
                val type = readMedia(ctx.contentResolver,uri,original,remaining)
                if (declared != null) checkMediaType(declared,type)
                remaining -= original.length()
                val pdf = type == PDF_TYPE
                val count = if (pdf) ReadingSession(original).use { it.count } else 1
                require(count in 1..100 && pages.size + count <= 100)
                repeat(count) { index ->
                    val job = currentCoroutineContext()
                    job.ensureActive()
                    val page = UUID.randomUUID().toString()
                    val raster = if (pdf) File(dir,"$page.jpg").also {
                        convertImage(original,it,index+1,false,Quality.STANDARD,2048) { job.ensureActive() }
                        previews += it.length()
                        require(previews <= 128L * 1024 * 1024)
                    } else null
                    pages += PageEntity(page,id,index,if (index == 0) original.path else requireNotNull(raster).path,
                        if (index == 0) raster?.path else null)
                }
                val base = ctx.getString(if (pdf) R.string.imported_pdf else R.string.imported_image)
                var number = 1
                var title: String
                val dated = "${base}_${java.time.LocalDate.now()}"
                do { title = if(number++ == 1) dated else "${dated}_${number-1}" } while (!names.add(title.lowercase()))
                DocumentEntity(id,title,System.currentTimeMillis())
            }
            currentCoroutineContext().ensureActive()
            committing = true
            withContext(NonCancellable) { dao.restore(docs,pages) }
        } finally {
            if (!committing) dir.deleteRecursively()
        }
    }

// SAF providers own the destination. Signal failure on reliable descriptors,
// never delete an arbitrary returned URI and never retry by truncating a source.
internal suspend fun saveDocument(ctx: Context, destination: Uri, file: File) {
    require(destination.scheme == "content" && !destination.authority.isNullOrBlank())
    require(destination.authority?.substringAfterLast('@') != ctx.packageName + ".files")
    val size = file.length()
    require(size in 1..OUTPUT_LIMIT)
    val job = currentCoroutineContext()
    job.ensureActive()
    file.inputStream().use { input ->
        val fd = requireNotNull(ctx.contentResolver.openFileDescriptor(destination,"wt"))
        try {
            val output = ParcelFileDescriptor.AutoCloseOutputStream(fd)
            check(transferBytes(input,output,size) { job.ensureActive() } == size)
            output.flush()
            output.close()
        } catch (e: Throwable) {
            runCatching { fd.closeWithError("Incomplete export") }
            throw e
        } finally { fd.close() }
    }
}

internal fun exportDir(ctx: Context): File = File(ctx.cacheDir,"exports").apply {
    check(isDirectory || mkdirs())
    require(canonicalFile == File(ctx.cacheDir.canonicalFile,"exports"))
    listFiles()?.filter { it.isFile && it.lastModified() < System.currentTimeMillis()-86400000L }
        ?.forEach { it.delete() }
}

internal fun shareRequest(ctx: Context, files: List<File>, mime: String): Intent {
    require(files.size in 1..20 && mime in setOf(PDF_TYPE,"image/jpeg","text/plain","text/markdown"))
    val root = File(ctx.cacheDir.canonicalFile,"exports")
    val streams = ArrayList(files.map { file ->
        require(file.canonicalFile.parentFile == root && file.isFile && file.length() in 1..OUTPUT_LIMIT)
        if(mime.startsWith("text/")) {
            require(file.extension==if(mime=="text/plain") "txt" else "md")
            require(file.length()<=8000000)
            file.readBytes().decodeToString(throwOnInvalidSequence=true)
        } else {
            require(file.extension == if (mime == PDF_TYPE) "pdf" else "jpg")
            val header = ByteArray(12)
            java.io.DataInputStream(file.inputStream()).use { it.readFully(header) }
            require(mediaSignature(header) == mime)
        }
        FileProvider.getUriForFile(ctx,ctx.packageName+".files",file)
    })
    return Intent(if (streams.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
        type = mime
        if (streams.size == 1) putExtra(Intent.EXTRA_STREAM,streams.first())
        else putParcelableArrayListExtra(Intent.EXTRA_STREAM,streams)
        clipData = ClipData("AraVision",arrayOf(mime),ClipData.Item(streams.first())).apply {
            streams.drop(1).forEach { addItem(ClipData.Item(it)) }
        }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

internal fun Context.sendExports(files: List<File>, mime: String) {
    startActivity(Intent.createChooser(shareRequest(this,files,mime),null))
}

internal suspend fun shareDocuments(ctx: Context, docs: List<DocumentEntity>, groups: Map<String,List<PageEntity>>) {
    val files = mutableListOf<File>()
    try {
        withContext(Dispatchers.IO) {
            require(docs.size in 1..20)
            val dir = exportDir(ctx)
            val root = File(ctx.filesDir,"scans")
            var total = 0L
            val job = currentCoroutineContext()
            docs.forEach { doc ->
                val pages = groups.getValue(doc.id)
                require(pages.size in 1..100)
                val images = pages.outputSheets().map { checkedSource(root,it.processedPath ?: it.originalPath) }
                val target = File(dir,"document-" + UUID.randomUUID() + ".pdf")
                files.add(target)
                createPdf(target,images,PdfOptions(),::decode,{ job.ensureActive() },{})
                total += target.length()
                require(total <= OUTPUT_LIMIT)
            }
        }
        ctx.sendExports(files,PDF_TYPE)
    } catch (failure: Throwable) {
        files.forEach { it.delete() }
        throw failure
    }
}

internal fun List<PageEntity>.outputSheets() =
    if(size==2 && first().processedPath?.endsWith("_a4.jpg")==true) take(1) else this
