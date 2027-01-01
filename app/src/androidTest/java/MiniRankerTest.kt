package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.inference.*
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import ai.tahadeab.aravision.core.database.*
import kotlinx.coroutines.runBlocking
import org.junit.Test

class MiniRankerTest {
    @Test fun verifiedOfflineRanking() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        check(ctx.packageName.endsWith(".emulator"))
        val root = MiniFiles.root(ctx.noBackupFilesDir)
        check(root.canonicalFile == root.absoluteFile) { "Unexpected model directory alias" }
        check(File(root, "model.onnx").length() == 118412398L) { "Model length mismatch" }
        check(File(root, "tokenizer.json").length() == 9081518L) { "Tokenizer length mismatch" }
        val query = "تاريخ استحقاق الفاتورة"
        val pages = listOf("a" to query, "b" to "The garden is full of trees", "c" to "Invoice due date")
        val started = android.os.SystemClock.elapsedRealtime()
        val ranks = MiniRanker.ranks(root, query, pages) {}
        check(ranks.sorted() == listOf(0, 1, 2) && ranks.first() == 0)
        val elapsed = android.os.SystemClock.elapsedRealtime() - started
        MiniIndex(File(root, "index.db")).use { db ->
            val vectors = pages.map { checkNotNull(db.get(it.first, it.second)) }
            fun similarity(i: Int) = vectors[0].indices.sumOf { vectors[0][it].toDouble() * vectors[i][it] }
            check(similarity(2) > similarity(1))
            android.util.Log.i("AraMini", "coldMs=$elapsed pssKiB=${android.os.Debug.getPss()} relevant=${similarity(2)} unrelated=${similarity(1)}")
        }
        check(MiniRanker.ranks(root, query, pages) {} == ranks)
        // The Arabic query shares no lexical token with either English page.
        runBlocking {
            val db = LibraryDb.open(ctx)
            try {
                val dao = db.library()
                val ids = listOf("invoice", "garden", "private", "archived", "trash")
                ids.forEachIndexed { i, id ->
                    val text = when (i) {
                        0 -> "Invoice due date"
                        1 -> "The garden is full of trees"
                        else -> query
                    }
                    dao.save(DocumentEntity(id, id, i.toLong(), archived = i == 3, trashed = i == 4),
                        listOf(PageEntity("page-$id", id, 0, "synthetic-$id", ocrText = text)))
                }
                val prefs = ctx.getSharedPreferences("workspace", 0)
                check(prefs.edit().putStringSet("private_ids", setOf("private")).commit())
                check(dao.libraryEvidence(ctx, query).first.isEmpty())
                check(dao.relatedDocument(ctx, query, ids) == "invoice")
                check(dao.relatedDocument(ctx, query + " 123", ids) == null)
                check(dao.relatedDocument(ctx, query, ids.drop(1)) == null)
                check(prefs.edit().putStringSet("private_ids", setOf("private", "invoice")).commit())
                check(dao.relatedDocument(ctx, query, ids) == null)
            } finally { db.close() }
        }
        MiniFiles.delete(root)
        check(!MiniFiles.verified(root) && !File(root, "index.db").exists())
    }
}
