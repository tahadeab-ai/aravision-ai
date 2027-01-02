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
        // Reuse the frozen research challenge without changing the thresholds.
        val corpus = listOf(
            "فاتورة الإنترنت لشهر مايو",
            "فاتورة الإنترنت لشهر يوليو",
            "موعد عيادة القلب يوم السبت",
            "موعد عيادة القلب يوم الأحد",
            "Parcel delivery reference ZX120",
            "Parcel delivery reference ZX102",
            "Home insurance policy for flood damage",
            "Home insurance policy for fire damage"
        ).mapIndexed { i, text -> "challenge-$i" to text }
        val positives = listOf(
            "اشتراك الشبكة في مايو",
            "May broadband bill",
            "اشتراك الشبكة في يوليو",
            "July broadband bill",
            "زيارة طبيب القلب السبت",
            "Saturday cardiology visit",
            "زيارة طبيب القلب الأحد",
            "Sunday cardiology visit",
            "شحنة ZX120",
            "tracking code ZX120",
            "شحنة ZX102",
            "tracking code ZX102",
            "تأمين المنزل ضد الفيضانات",
            "home flood coverage",
            "تأمين المنزل ضد الحريق",
            "home fire coverage"
        )
        val absent = listOf(
            "فاتورة الإنترنت لشهر يونيو",
            "موعد عيادة القلب يوم الجمعة",
            "شحنة ZX121",
            "تأمين ضد الزلازل",
            "August broadband bill",
            "Monday cardiology visit",
            "tracking code ZX103",
            "home theft coverage"
        )
        var correct = 0
        var wrong = 0
        var falseHits = 0
        var skipped = 0
        for ((i, prompt) in (positives + absent).withIndex()) {
            if (!conceptQuery(prompt)) { skipped++; continue }
            val similarities = MiniRanker.similarities(root, prompt, corpus) {}
            val hit = relatedWinner(corpus.mapIndexed { j, pair -> pair.first to similarities[j] })
            if (hit != null) {
                if (i >= positives.size) falseHits++
                else if (hit == "challenge-${i / 2}") correct++ else wrong++
            }
        }
        android.util.Log.i("AraMini", "positives=${positives.size} correct=$correct wrong=$wrong absent=${absent.size} falseHits=$falseHits skipped=$skipped")
        MiniFiles.delete(root)
        check(!MiniFiles.verified(root) && !File(root, "index.db").exists())
    }
}
