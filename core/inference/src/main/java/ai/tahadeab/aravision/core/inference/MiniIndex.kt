package ai.tahadeab.aravision.core.inference

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Base64

/** Private, disposable reranking cache. The caller supplies current visible BM25 candidates. */
class MiniIndex(file: File) : Closeable {
    private companion object {
        const val DIM = 384
        const val LIMIT = 512
        const val REV = "e8f8c211226b894fcb81acc59f3b34ba3efd5f42:qint8:unigram128:v1:mean-l2:ocr-utf8-v1"

        fun digest(value: String): String = Base64.getEncoder().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        )

        fun valid(vector: FloatArray): Boolean =
            vector.size == DIM && vector.sumOf { it.toDouble() * it } in 0.99..1.01
    }

    private val db = SQLiteDatabase.openOrCreateDatabase(file, null)

    init {
        try {
            db.rawQuery("PRAGMA secure_delete=ON", null).use { check(it.moveToFirst() && it.getInt(0) == 1) }
            db.execSQL("""CREATE TABLE IF NOT EXISTS vectors (
                page TEXT NOT NULL UNIQUE, revision TEXT NOT NULL,
                source TEXT NOT NULL, embedding BLOB NOT NULL)""")
            db.delete("vectors", "revision<>?", arrayOf(REV))
        } catch (failure: Throwable) {
            db.close()
            throw failure
        }
    }

    fun get(pageId: String, text: String): FloatArray? {
        if (pageId.isBlank() || text.isBlank()) return null
        return db.rawQuery(
            "SELECT embedding FROM vectors WHERE page=? AND revision=? AND source=? AND length(embedding)=CAST(? AS INTEGER)",
            arrayOf(digest(pageId), REV, digest(text), (DIM * 4).toString())
        ).use { rows ->
            if (!rows.moveToFirst()) return null
            val data = ByteBuffer.wrap(rows.getBlob(0)).order(ByteOrder.LITTLE_ENDIAN)
            FloatArray(DIM) { data.float }.takeIf { valid(it) }
        }
    }

    fun put(pageId: String, text: String, vector: FloatArray) {
        require(pageId.isNotBlank() && text.isNotBlank() && valid(vector))
        val data = ByteBuffer.allocate(DIM * 4).order(ByteOrder.LITTLE_ENDIAN)
        data.asFloatBuffer().put(vector)
        val values = ContentValues().apply {
            put("page", digest(pageId))
            put("revision", REV)
            put("source", digest(text))
            put("embedding", data.array())
        }
        transaction {
            db.replaceOrThrow("vectors", null, values)
            db.execSQL("DELETE FROM vectors WHERE rowid IN (SELECT rowid FROM vectors ORDER BY rowid DESC LIMIT -1 OFFSET $LIMIT)")
        }
    }

    fun retain(allowed: Set<String>) {
        if (allowed.isEmpty()) {
            db.delete("vectors", null, null)
            return
        }
        val keys = allowed.mapTo(HashSet()) { digest(it) }
        transaction {
            val removed = mutableListOf<String>()
            db.rawQuery("SELECT page FROM vectors", null).use { rows ->
                while (rows.moveToNext()) {
                    val key = rows.getString(0)
                    if (key !in keys) removed.add(key)
                }
            }
            removed.forEach { db.delete("vectors", "page=?", arrayOf(it)) }
        }
    }

    private fun transaction(action: () -> Unit) {
        db.beginTransaction()
        try {
            action()
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override fun close() = db.close()
}
