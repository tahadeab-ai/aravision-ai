package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.inference.*
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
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
        MiniFiles.delete(root)
        check(!MiniFiles.verified(root) && !File(root, "index.db").exists())
    }
}
