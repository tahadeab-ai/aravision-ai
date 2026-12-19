package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.database.*
import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=android.app.Application::class)
class OrganizationTest {
    @Test fun migrateSearchAndRecover() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val root = File(context.filesDir,"scans").apply { mkdirs() }
        val original = File(root,"old.jpg").apply { writeText("original") }
        val schema = OrganizationTest::class.java.getResourceAsStream("/ai.tahadeab.aravision.core.database.LibraryDb/1.json")
        val entities = JSONObject(requireNotNull(schema).bufferedReader().use { it.readText() })
            .getJSONObject("database").getJSONArray("entities")
        val path = context.getDatabasePath("library.db")
        path.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(path,null).use { old ->
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                fun create(item: JSONObject) = old.execSQL(item.getString("createSql")
                    .replace("$" + "{TABLE_NAME}",entity.getString("tableName")))
                create(entity)
                entity.optJSONArray("indices")?.let { indices ->
                    for (j in 0 until indices.length()) create(indices.getJSONObject(j))
                }
            }
            old.execSQL("INSERT INTO documents VALUES('a','مسح',1)")
            old.execSQL("INSERT INTO pages(id,documentId,position,originalPath) VALUES('p','a',0,?)", arrayOf(original.path))
            old.version = 1
        }
        val db = LibraryDb.open(context)
        try {
            val docs = db.library()
            val org = db.organization()
            val doc = docs.recent().first().single()
            val pages = docs.pages("a")
            assertEquals(original.path,pages.single().originalPath)
            val parent = org.create("","Bills")
            val child = org.create(parent,"2026")
            assertTrue(runCatching { org.create(""," bills ") }.isFailure)
            assertTrue(runCatching { org.create(parent,"../bad") }.isFailure)
            org.renameFolder(child,"Taxes")
            org.move(listOf("a"),child)
            assertTrue(runCatching { org.move(listOf("a","missing"),parent) }.isFailure)
            assertEquals(child,org.placements().first().single().folderId)
            org.replaceTags(listOf("a"),"Tax, tax، عمل")
            assertEquals(2,org.labels().first().size)
            assertEquals(listOf("a"),org.prefixes("مس*","مس*").first())
            assertEquals(listOf("a"),org.prefixes("Ta*","ta*").first())
            assertTrue(org.prefixes(globPrefix("*"),globPrefix("?")).first().isEmpty())
            assertTrue(runCatching { checkedSource(root,File(root,"../library.db").path) }.isFailure)
            copyDocuments(context,docs,listOf(doc),mapOf("a" to pages))
            val copy = docs.recent().first().first { it.id!="a" }
            assertEquals("مسح (2)",copy.title)
            val saved = File(docs.pages(copy.id).single().originalPath)
            val orphan = File(root,"batch-"+UUID.randomUUID()).apply { mkdir() }
            File(orphan,"partial").writeText("incomplete")
            recoverCopies(root,docs)
            recoverCopies(root,docs)
            assertFalse(orphan.exists())
            assertEquals("original",saved.readText())
            assertEquals("original",original.readText())
        } finally { db.close() }
    }
}
