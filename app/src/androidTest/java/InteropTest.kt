package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.database.LibraryDb
import ai.tahadeab.aravision.feature.scanner.*
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class InteropTest {
    @Test fun mixedImportAndReadOnlyGrants() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        check(ctx.packageName.endsWith(".emulator"))
        val db = LibraryDb.open(ctx)
        try {
            val dao = db.library()
            val dir = exportDir(ctx)
            fun uri(file: File) = FileProvider.getUriForFile(ctx,ctx.packageName+".files",file)
            val image = File(dir,"sample.png")
            val bitmap = Bitmap.createBitmap(48,48,Bitmap.Config.ARGB_8888)
            image.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
            bitmap.recycle()
            val pdf = File(dir,"sample.pdf")
            val doc = PdfDocument()
            try {
                repeat(2) {
                    val page = doc.startPage(PdfDocument.PageInfo.Builder(96,128,it+1).create())
                    page.canvas.drawColor(android.graphics.Color.WHITE)
                    doc.finishPage(page)
                }
                pdf.outputStream().use { doc.writeTo(it) }
            } finally { doc.close() }
            val malformed = File(dir,"bad.pdf").apply { writeText("%PDF-1.7 broken data") }
            assertTrue(runCatching { importBatch(ctx,dao,listOf(uri(image),uri(malformed))) }.isFailure)
            assertTrue(dao.recent().first().isEmpty())
            assertTrue(runCatching { importBatch(ctx,dao,listOf(uri(image)),PDF_TYPE) }.isFailure)
            assertTrue(runCatching { readMedia(ctx.contentResolver,uri(image),File(ctx.cacheDir,"small"),8) }.isFailure)
            val cancelled = launch(start=CoroutineStart.UNDISPATCHED) {
                coroutineContext.cancel()
                readMedia(ctx.contentResolver,uri(image),File(ctx.cacheDir,"cancelled"))
            }
            cancelled.join()
            assertTrue(cancelled.isCancelled)
            assertFalse(File(ctx.cacheDir,"cancelled").exists())
            assertTrue(dao.recent().first().isEmpty())
            importBatch(ctx,dao,listOf(uri(pdf),uri(image),uri(image)))
            val docs = dao.recent().first()
            assertEquals(2,docs.size)
            val pages = dao.allPages().first()
            assertEquals(3,pages.size)
            val original = File(pages.single { it.processedPath!=null }.originalPath)
            assertTrue(original.readBytes().contentEquals(pdf.readBytes()))
            assertTrue(runCatching { shareRequest(ctx,listOf(original),PDF_TYPE) }.isFailure)
            assertTrue(runCatching { saveDocument(ctx,uri(image),pdf) }.isFailure)
            assertTrue(runCatching { saveDocument(ctx,Uri.fromFile(image),pdf) }.isFailure)
            val other = pdf.copyTo(File(dir,"copy.pdf"))
            val send = shareRequest(ctx,listOf(pdf,other),PDF_TYPE)
            assertEquals(Intent.ACTION_SEND_MULTIPLE,send.action)
            assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION,send.flags)
            assertEquals(2,send.clipData!!.itemCount)
            assertEquals("content",send.clipData!!.getItemAt(0).uri.scheme)
            assertTrue(externalInput(ctx,send)!!.items.isEmpty())
            val denied = Intent(Intent.ACTION_VIEW,Uri.parse("content://ungranted.invalid/private"))
            assertTrue(externalInput(ctx,denied)!!.items.isEmpty())
            assertEquals(Intent.ACTION_SEND,shareRequest(ctx,listOf(pdf),PDF_TYPE).action)
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                val resolver = ctx.contentResolver
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME,"AraVision-test.pdf")
                    put(android.provider.MediaStore.MediaColumns.MIME_TYPE,PDF_TYPE)
                    put(android.provider.MediaStore.MediaColumns.IS_PENDING,1)
                }
                val destination = requireNotNull(resolver.insert(
                    android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,values))
                try {
                    saveDocument(ctx,destination,pdf)
                    val saved = requireNotNull(resolver.openInputStream(destination)).use { it.readBytes() }
                    assertArrayEquals(pdf.readBytes(),saved)
                } finally { resolver.delete(destination,null,null) }
            }
            Unit
        } finally { db.close() }
    }
}
