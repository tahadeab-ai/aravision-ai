package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.database.*
import android.content.Context
import java.io.File
import java.nio.file.Files
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal val copyLock = Mutex()
private val batchName = Regex("batch-[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")

internal fun checkedSource(root: File, path: String): File = File(path).canonicalFile.also {
    require(it.isFile && it.toPath().startsWith(root.canonicalFile.toPath()))
}

// The private batch directory is the journal. Room commits every page in one
// transaction. Never reclaim a referenced batch, even after a lost commit reply.
internal suspend fun recoverCopies(root: File, dao: LibraryDao) = copyLock.withLock {
    require(!Files.isSymbolicLink(root.toPath()))
    val candidates = root.listFiles().orEmpty().filter {
        it.name.matches(batchName) && !Files.isSymbolicLink(it.toPath()) && it.isDirectory
    }
    if (candidates.isEmpty()) return@withLock
    val live = dao.allPages().first().flatMap { listOfNotNull(it.originalPath,it.processedPath) }
        .map { File(it).canonicalFile.parentFile }.toSet()
    candidates.filter { it.canonicalFile !in live }.forEach { dir ->
        val files = dir.listFiles() ?: return@forEach
        if (files.all { it.isFile && !Files.isSymbolicLink(it.toPath()) }) {
            files.forEach { it.delete() }
            dir.delete()
        }
    }
}

internal suspend fun copyDocuments(context: Context, dao: LibraryDao, docs: List<DocumentEntity>,
                                   groups: Map<String,List<PageEntity>>) = copyLock.withLock {
    val root = File(context.filesDir,"scans").apply { mkdirs() }
    require(!Files.isSymbolicLink(root.toPath()) && docs.isNotEmpty())
    val dir = File(root,"batch-" + UUID.randomUUID())
    check(dir.mkdir())
    var submitting = false
    try {
        val names = dao.recent().first().map { it.title.lowercase() }.toMutableSet()
        val pages = mutableListOf<PageEntity>()
        val copies = docs.map { doc ->
            val uid = UUID.randomUUID().toString()
            val source = groups.getValue(doc.id)
            require(source.isNotEmpty())
            source.forEachIndexed { position, p ->
                require(p.documentId == doc.id && p.position == position)
                val id = UUID.randomUUID().toString()
                fun copy(path: String, suffix: String): String {
                    val file = checkedSource(root,path)
                    val target = File(dir,id + suffix)
                    check(target.createNewFile())
                    file.inputStream().use { input ->
                        target.outputStream().use { output ->
                            val bytes = input.copyTo(output)
                            check(bytes > 0 && bytes == file.length())
                            output.fd.sync()
                        }
                    }
                    return target.path
                }
                pages.add(p.copy(id=id,documentId=uid,originalPath=copy(p.originalPath,"_orig"),
                    processedPath=p.processedPath?.let { copy(it,".jpg") },embeddingStatus="PENDING"))
            }
            var number = 2
            var name: String
            do { name = doc.title.take(145) + " (" + number++ + ")" } while (!names.add(name.lowercase()))
            doc.copy(id=uid,title=name,updatedAt=System.currentTimeMillis())
        }
        submitting = true
        dao.restore(copies,pages)
    } finally {
        if (!submitting) dir.deleteRecursively()
    }
}
