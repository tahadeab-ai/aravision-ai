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
import androidx.test.platform.app.InstrumentationRegistry

class OrganizationTest {
    @Test fun migrateSearchAndRecover() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        check(context.packageName.endsWith(".emulator"))
        val root = File(context.filesDir,"scans").apply { mkdirs() }
        val original = File(root,"old.jpg").apply { writeText("original") }
        val schema = instrumentation.context.assets.open("ai.tahadeab.aravision.core.database.LibraryDb/1.json")
        val entities = JSONObject(requireNotNull(schema).bufferedReader().use { it.readText() })
            .getJSONObject("database").getJSONArray("entities")
        val path = context.getDatabasePath("library.db")
        check(!path.exists())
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
        val legacy = context.getSharedPreferences("workspace", 0)
        check(legacy.edit().putStringSet("stars", setOf("a", "missing"))
            .putStringSet("archived", setOf("a")).putStringSet("trash", setOf("a")).commit())
        val db = LibraryDb.open(context)
        try {
            val docs = db.library()
            val org = db.organization()
            val migrated = docs.recent().first().single()
            assertTrue(migrated.favorite && migrated.trashed && migrated.archived)
            docs.moveDocuments(listOf("a"), 0)
            assertTrue(docs.recent().first().single().archived)
            docs.moveDocuments(listOf("a"), 0)
            docs.setFavorite("a", false)
            val doc = docs.recent().first().single()
            assertFalse(doc.favorite || doc.trashed || doc.archived)
            assertEquals(setOf("a", "missing"), legacy.getStringSet("stars", null))
            assertEquals(DocumentPreview("a", 1, original.path), docs.previews().first().single())
            assertEquals(original.path, docs.coverPath("a"))
            assertEquals(original.path, docs.pagePaths(listOf("a")).single().originalPath)
            val pages = docs.pages("a")
            assertEquals(original.path,pages.single().originalPath)
            val page = pages.single()
            val digest = ImageRevision.hash(original)
            val prefs = context.getSharedPreferences("workspace", 0)
            val hiddenBefore = context.excludedFromChat()
            try {
                check(prefs.edit().putStringSet("private_ids", hiddenBefore + "a").commit())
                assertTrue(runCatching { docs.persistOcr(context,page,digest,"private",false) }.isFailure)
            } finally { check(prefs.edit().putStringSet("private_ids",hiddenBefore).commit()) }
            assertTrue(runCatching { docs.persistOcr(context,page,ByteArray(32),"stale",false) }.isFailure)
            assertEquals(0,docs.storeText("p","a",original.path,"new.jpg",null,"stale","test"))
            docs.persistOcr(context,page,digest,"invoice فاتورة",true)
            assertEquals("aradegdoc-vlm",docs.pages("a").single().processedByModel)
            assertTrue(runCatching { docs.persistOcr(context,page,digest,"late",false) }.isFailure)
            assertEquals(listOf("a"),docs.findText("فاتور").first())
            assertEquals(listOf("a"),docs.findText("INVOICE").first())
            docs.persistOcr(context,docs.pages("a").single(),digest,"receipt",false)
            assertEquals(listOf("receipt"), docs.ocrLines("a"))
            assertTrue(docs.findText("invoice").first().isEmpty())
            assertEquals(listOf("a"),docs.findText("receipt").first())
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
            val outside = File(context.filesDir,"outside.jpg").apply { writeText("private") }
            val escaped = File(root,"../outside.jpg").path
            assertTrue(runCatching { checkedSource(root,escaped) }.isFailure)
            val invalid = pages.single().copy(processedPath=escaped)
            assertTrue(runCatching {
                copyDocuments(context,docs,listOf(doc),mapOf("a" to listOf(invalid)))
            }.isFailure)
            assertEquals("private",outside.readText())
            assertEquals(listOf(doc),docs.recent().first())
            assertEquals(listOf(original),root.listFiles()!!.toList())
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
