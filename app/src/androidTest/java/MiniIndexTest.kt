package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.inference.MiniIndex
import android.database.sqlite.SQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class MiniIndexTest {
    @Test fun revisionsScopeAndCorruption() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("mini-index-", ".db", context.cacheDir)
        val vector = FloatArray(384).apply { this[5] = 1f }
        val text = "فاتورة تجريبية 123"
        try {
            MiniIndex(file).use { index ->
                assertNull(index.get("page-a", text))
                index.put("page-a", text, vector)
                index.put("page-b", text, vector)
                assertNull(index.get("page-a", "$text edited"))
                assertNull(index.get("page-c", text))
                assertTrue(runCatching { index.put("page-a", text, FloatArray(1)) }.isFailure)
                assertTrue(runCatching { index.put("page-a", text, FloatArray(384) { Float.NaN }) }.isFailure)
            }
            MiniIndex(file).use { index ->
                assertArrayEquals(vector, index.get("page-a", text), 0f)
                index.put("page-a", "Updated", vector)
                assertNull(index.get("page-a", text))
                index.retain(setOf("page-a"))
                assertNull(index.get("page-b", text))
                assertArrayEquals(vector, index.get("page-a", "Updated"), 0f)
            }
            SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
                db.execSQL("UPDATE vectors SET embedding=zeroblob(1536)")
            }
            MiniIndex(file).use { index ->
                assertNull(index.get("page-a", "Updated"))
                index.put("page-a", text, vector)
            }
            SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
                db.execSQL("UPDATE vectors SET revision='obsolete'")
            }
            MiniIndex(file).use { index ->
                assertNull(index.get("page-a", text))
                index.put("page-a", text, vector)
                index.retain(emptySet())
                assertNull(index.get("page-a", text))
            }
        } finally {
            SQLiteDatabase.deleteDatabase(file)
        }
    }
}
