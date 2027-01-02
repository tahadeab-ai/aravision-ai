package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.database.*
import ai.tahadeab.aravision.core.common.ReceiptLedger
import ai.tahadeab.aravision.core.common.StructuredExtractor
import ai.tahadeab.aravision.core.pdf.PdfTextExtractor
import ai.tahadeab.aravision.core.pdf.SearchablePdfExporter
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
        verifyReviewedExports(context.cacheDir)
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
            val citation = ai.tahadeab.aravision.core.inference.LibraryRagEngine.Citation(
                "a", "file {v1}", 3, "A } \n \\n \"quoted\" \u0628", 9)
            assertEquals(listOf(citation), decodeCitations(encodeCitations(listOf(citation))))
            assertTrue(decodeCitations("[{\"documentId\":\"a\",\"pageNumber\":0}]").isEmpty())

            val spread = File(root,"spread.jpg")
            val sample = android.graphics.Bitmap.createBitmap(602, 440, android.graphics.Bitmap.Config.ARGB_8888)
            try {
                sample.eraseColor(android.graphics.Color.WHITE)
                android.graphics.Canvas(sample).drawRect(0f,0f,301f,440f,android.graphics.Paint().apply {
                    color = android.graphics.Color.BLACK
                })
                spread.outputStream().use { check(sample.compress(android.graphics.Bitmap.CompressFormat.JPEG,96,it)) }
            } finally { sample.recycle() }
            val before = ImageRevision.hash(spread)
            val exam = File(context.cacheDir, "exam-" + UUID.randomUUID() + ".pdf")
            try {
                PdfTextExtractor.init(context)
                val input = SearchablePdfExporter.PageInput(spread, "Exam reference ABC731", 602, 440,
                    requireImage = true)
                SearchablePdfExporter.export(listOf(input), exam)
                assertTrue(PdfTextExtractor.extract(exam).contains("ABC731"))
                ReadingSession(exam).use { reader ->
                    val bitmap = reader.image(0, 602)
                    val y = bitmap.height / 2
                    assertTrue(android.graphics.Color.red(bitmap.getPixel(bitmap.width / 4, y)) < 64)
                    assertTrue(android.graphics.Color.red(bitmap.getPixel(bitmap.width * 3 / 4, y)) > 190)
                }
            } finally { exam.delete() }
            assertArrayEquals(before, ImageRevision.hash(spread))
            val privateId = UUID.randomUUID().toString()
            docs.save(DocumentEntity(privateId, "Synthetic ID", 1L), listOf(
                PageEntity(UUID.randomUUID().toString(), privateId, 0, spread.path, ocrText = "vaultfixture")))
            val privateIds = setOf(privateId)
            moveVaultDocuments(context, docs, privateIds, true)
            assertTrue(VaultCrypto.isEncrypted(spread))
            assertTrue(privateId in context.excludedFromChat())
            assertTrue(docs.libraryEvidence(context, "vaultfixture", privateId).first.isEmpty())
            val unlocked = VaultCrypto.decryptToEphemeral(spread, context.cacheDir)
            assertArrayEquals(before, ImageRevision.hash(unlocked))
            moveVaultDocuments(context, docs, privateIds, false)
            assertFalse(unlocked.exists())
            assertFalse(privateId in context.excludedFromChat())
            assertArrayEquals(before, ImageRevision.hash(spread))
            assertEquals(privateId, docs.libraryEvidence(context, "vaultfixture", privateId).first.single().documentId)
            for (book in listOf(false,true)) {
                val output = File(context.cacheDir,"test-"+UUID.randomUUID()+".pdf")
                try {
                    renderWorkflowPdf(context, listOf(page.copy(originalPath = spread.path)), output, book, .5f, true, 85)
                    android.os.ParcelFileDescriptor.open(output,android.os.ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                        android.graphics.pdf.PdfRenderer(fd).use { renderer ->
                            assertEquals(if (book) 2 else 1,renderer.pageCount)
                            if (book) for (i in 0..1) renderer.openPage(i).use { rendered ->
                                val result = android.graphics.Bitmap.createBitmap(rendered.width,rendered.height,
                                    android.graphics.Bitmap.Config.ARGB_8888)
                                try {
                                    rendered.render(result,null,null,android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                    assertEquals(i==0,android.graphics.Color.red(result.getPixel(result.width/2,result.height/2))>128)
                                } finally { result.recycle() }
                            }
                        }
                    }
                    assertArrayEquals(before, ImageRevision.hash(spread))
                } finally { output.delete() }
            }
        } finally { db.close() }
    }

    private fun verifyReviewedExports(cache: File) {
        val dir = File(cache, "review-" + UUID.randomUUID())
        check(dir.mkdir())
        try {
            val body = "عقد الخدمات\nService agreement\nTotal: 115.00 USD"
            for (kind in listOf(WorkflowKind.OCR_TO_TEXT, WorkflowKind.NOTES_TO_SUMMARY)) {
                val file = File(dir, kind.name + ".txt")
                val reviewed = workflowReviewText(kind, body) + "\nتصحيح"
                writeReviewedText(file, kind, "Review", reviewed)
                assertEquals(reviewed, file.readText())
            }
            val contract = File(dir, "contract.docx")
            writeReviewedText(contract, WorkflowKind.CONTRACT_TO_DOCX, "Contract", body)
            java.util.zip.ZipFile(contract).use { zip ->
                val xml = zip.getInputStream(checkNotNull(zip.getEntry("word/document.xml")))
                    .bufferedReader().use { it.readText() }
                assertTrue(xml.contains("عقد الخدمات") && xml.contains("Service agreement"))
                assertTrue(xml.contains("w:bidi"))
            }
            val invoice = StructuredExtractor.extract(body, "فاتورة")
            val csv = File(dir, "invoice.csv")
            csv.writeText(StructuredExtractor.toCsv(listOf(invoice)))
            assertTrue(csv.readText().contains("115.00"))
            val json = File(dir, "invoice.json")
            json.writeText(StructuredExtractor.toJson(invoice))
            assertEquals(115.0, JSONObject(json.readText()).getDouble("total"), 0.0)
            val ledger = File(dir, "ledger.csv")
            ReceiptLedger.writeCsv(ledger, listOf(ReceiptLedger.parse(body, "فاتورة")))
            assertTrue(ledger.readText().contains("115.00"))
            val diff = ai.tahadeab.aravision.core.common.DocumentDiff.compare(
                "عقد الخدمات\nPrice 50", "عقد الخدمات\nPrice 75")
            val report = File(dir, "comparison.txt")
            report.writeText(comparisonReport("الأصل", "المراجعة", "Changes", diff))
            val lines = report.readLines()
            assertTrue(lines.contains("  عقد الخدمات"))
            assertTrue(lines.contains("- Price 50") && lines.contains("+ Price 75"))
            val rejected = File(dir, "blank.txt")
            assertTrue(runCatching {
                writeReviewedText(rejected, WorkflowKind.OCR_TO_TEXT, "Empty", "  ")
            }.isFailure)
            assertFalse(rejected.exists())
        } finally {
            dir.listFiles()?.forEach { check(it.delete()) }
            check(dir.delete())
        }
    }
}
