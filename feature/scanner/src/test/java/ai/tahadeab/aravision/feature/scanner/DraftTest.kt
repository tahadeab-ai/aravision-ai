package ai.tahadeab.aravision.feature.scanner

import android.app.Application
import android.graphics.Bitmap
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import ai.tahadeab.aravision.core.database.*
import ai.tahadeab.aravision.core.opencv.*
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[31])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DraftTest {
    private val app:Application get()=RuntimeEnvironment.getApplication()
    private val root get()=File(app.noBackupFilesDir,"drafts")
    private val scans get()=File(app.filesDir,"scans")
    private val store get()=DraftStore(root,scans)
    private fun image(file:File,index:Int) {
        val bmp=Bitmap.createBitmap(80,60,Bitmap.Config.ARGB_8888)
        bmp.eraseColor(if(index==0) android.graphics.Color.WHITE else android.graphics.Color.BLUE)
        file.outputStream().use { check(bmp.compress(Bitmap.CompressFormat.JPEG,92,it)) }
        bmp.recycle()
    }
    private class Dao:LibraryDao {
        var failure:Exception?=null
        var rows=emptyList<PageEntity>()
        override suspend fun setFavorite(id: String, enabled: Boolean) = Unit
        override suspend fun moveBatch(ids: List<String>, destination: Int) = Unit
        override suspend fun previewsFor(ids: List<String>) = emptyList<DocumentPreview>()
        override fun previews() = flowOf(emptyList<DocumentPreview>())
        override suspend fun coverPath(id: String): String? = null
        override suspend fun pagePaths(ids: List<String>) = emptyList<LibraryPagePath>()
        override suspend fun referencedPaths() = emptyList<String>()
        override suspend fun ocrLines(id: String) = emptyList<String>()
        override fun allPages()=flowOf(rows)
        override fun recent()=flowOf(emptyList<DocumentEntity>())
        override fun count()=flowOf(0)
        override suspend fun cover(id:String):PageEntity?=null
        override suspend fun pages(id:String)=rows.filter { it.documentId==id }
        override suspend fun rename(id:String,title:String)=Unit
        override suspend fun updateExpiry(id:String,expiryEpochMs:Long?)=Unit
        override fun textMatches(query:androidx.room.RoomRawQuery)=kotlinx.coroutines.flow.flowOf(emptyList<String>())
        override suspend fun searchPageIds(query:androidx.room.RoomRawQuery)=emptyList<String>()
        override suspend fun activeDocuments(ids:List<String>)=emptyList<ai.tahadeab.aravision.core.database.DocumentEntity>()
        override suspend fun pagesByIds(ids:List<String>)=rows.filter { it.id in ids }
        override suspend fun semanticPages(ids: List<String>) = emptyList<ai.tahadeab.aravision.core.database.SemanticPage>()
        override suspend fun ocrPages(limit:Int)=rows.filter { !it.ocrText.isNullOrBlank() }.take(limit)
        override suspend fun storeText(pageId:String,docId:String,original:String,processed:String?,previous:String?,text:String,engine:String) = 1
        override suspend fun insertDocument(document:DocumentEntity)=Unit
        override suspend fun addFolders(rows:List<Folder>)=Unit
        override suspend fun addPlacements(rows:List<Placement>)=Unit
        override suspend fun addLabels(rows:List<Label>)=Unit
        override suspend fun insertPage(page:PageEntity)=Unit
        override suspend fun save(document:DocumentEntity,pages:List<PageEntity>){
            failure?.let { throw it }
            rows=pages
        }
    }
    private fun settle(s:Session) {
        val deadline=System.nanoTime()+20_000_000_000L
        while(s.busy && System.nanoTime()<deadline){
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertFalse(s.busy)
    }
    private fun fixture():Draft {
        val id=UUID.randomUUID().toString()
        val shots=List(2){ i ->
            val file=store.target(id)
            image(file,i)
            Shot(file,false,Preset.ORIGINAL,store.digest(file),
                Edit(Vision.full,Preset.ORIGINAL,0,false,i==0))
        }
        return Draft(id,Mode.BATCH,false,shots,1,true)
    }
    @Test fun explicitDuplicateSurvivesRecoveryAndIndependentDeletion() {
        val job = fixture()
        store.write(job)
        val session = Session(app,SavedStateHandle())
        session.restore(Dao())
        settle(session)
        session.duplicatePage()
        settle(session)
        val restored = requireNotNull(store.read())
        assertEquals(3,restored.shots.size)
        val source = restored.shots[1]
        val duplicate = restored.shots[2]
        assertNotEquals(source.file,duplicate.file)
        assertEquals(source.hash,duplicate.hash)
        store.validate(duplicate)
        session.deletePage()
        settle(session)
        assertFalse(source.file.exists())
        store.validate(duplicate)
        assertEquals(2,requireNotNull(store.read()).shots.size)
    }

    @Test fun batchOrderFiltersRecoveryAndDeletion(){
        val job=fixture()
        store.write(job.copy(shots=job.shots.map { it.copy(edit=null) }))
        val dao=Dao()
        val s=Session(app,SavedStateHandle())
        s.restore(dao)
        settle(s)
        assertTrue(s.restored)
        s.adjust(requireNotNull(s.review).copy(preset=Preset.GRAYSCALE))
        s.applyFilter(setOf(0))
        settle(s)
        s.movePage(-1)
        settle(s)
        val restored=Session(app,SavedStateHandle())
        restored.restore(dao)
        settle(restored)
        assertEquals(1L,restored.position)
        assertEquals(job.shots.reversed().map { it.file },restored.pending.map { it.file })
        assertTrue(restored.pending.all { it.edit?.preset==Preset.GRAYSCALE })
        restored.deletePage()
        settle(restored)
        assertEquals(job.shots.first().file,requireNotNull(store.read()).shots.single().file)
        assertFalse(job.shots.last().file.exists())
        store.validate(job.shots.first())
    }
    @Test fun duplicateAndReplacementKeepOtherPages(){
        val job=fixture()
        store.write(job.copy(cursor=0))
        val s=Session(app,SavedStateHandle())
        s.restore(Dao())
        settle(s)
        s.replacing=true
        s.adjust(null)
        val duplicate=s.captureStage()
        job.shots.last().file.copyTo(duplicate)
        s.capture(duplicate,1)
        settle(s)
        assertTrue(s.failed)
        assertFalse(duplicate.exists())
        job.shots.forEach(store::validate)
        val file=s.target()
        image(file,1)
        file.appendBytes(byteArrayOf(1))
        s.capture(file,2)
        settle(s)
        assertFalse(s.failed)
        assertEquals(listOf(file,job.shots.last().file),requireNotNull(store.read()).shots.map { it.file })
        assertFalse(job.shots.first().file.exists())
    }
    @Test fun cleanupOnlyExpiresUnfinishedCameraFiles(){
        val job=fixture()
        store.write(job)
        val staged=store.captureStage(job.id)
        image(staged,0)
        val recent=store.captureStage(job.id)
        image(recent,1)
        val now=System.currentTimeMillis()
        check(staged.setLastModified(now-90_000_000L))
        store.cleanStages(now)
        assertFalse(staged.exists())
        assertTrue(recent.exists())
        val completed=store.completeCapture(job.id,recent)
        assertTrue(completed.isFile)
        assertFalse(recent.exists())
        requireNotNull(store.read()).shots.forEach(store::validate)
    }
    @Test fun largeBatchJournalAndOrderedPublication(){
        val job=fixture()
        val shots=List(100){ i ->
            val file=store.target(job.id)
            job.shots.first().file.copyTo(file)
            file.appendBytes(byteArrayOf(i.toByte()))
            Shot(file,false,Preset.ORIGINAL,store.digest(file))
        }
        store.write(job.copy(shots=shots,cursor=49))
        val dao=Dao()
        val s=Session(app,SavedStateHandle())
        s.restore(dao)
        settle(s)
        assertEquals(100,s.count)
        assertEquals(50L,s.position)
        s.save(dao,false,"batch"){}
        settle(s)
        assertFalse(s.failed)
        assertEquals(shots.indices.toList(),dao.rows.map { it.position })
        assertEquals(shots.map { it.hash },dao.rows.map { store.digest(File(it.originalPath)) })
        assertNull(store.read())
    }
    @Test fun specializedDefaultsAndGuides() {
        assertEquals(Preset.AUTO,Mode.DOCUMENT.preset)
        assertEquals(Preset.MAGIC_COLOR,Mode.WHITEBOARD.preset)
        assertEquals(Preset.BW_HIGH_CONTRAST,Mode.RECEIPT.preset)
        assertEquals(Preset.ORIGINAL,Mode.PHOTO.preset)
        assertEquals(1.586f,Mode.ID.guide!!,.001f)
        assertEquals(1.8f,Mode.BUSINESS.guide!!,.001f)
        assertEquals(Mode.RECEIPT,Mode.restore("RECEIPT_ID"))
        assertFalse(Mode.RECEIPT.reviewingAfter(3,false))
        assertTrue(Mode.PHOTO.fullFrame && Mode.RECEIPT.fullFrame)
        assertFalse(Mode.WHITEBOARD.fullFrame)
    }

    @Test fun cardSidesRestoreAndKeepIndependentEdits() {
        val s=Session(app,SavedStateHandle())
        s.mode=Mode.ID
        val front=s.target()
        image(front,0)
        s.capture(front,1L)
        settle(s)
        assertNull(s.review)
        val restored=Session(app,SavedStateHandle())
        restored.restore(Dao())
        settle(restored)
        assertEquals(Mode.ID,restored.mode)
        val back=restored.target()
        image(back,1)
        restored.capture(back,2L)
        settle(restored)
        assertEquals(front,restored.review!!.shot.file)
        restored.adjust(restored.review!!.copy(turns=1,tune=Tune(contrast=10)))
        restored.save(Dao(),true,"Card"){}
        settle(restored)
        assertEquals(back,restored.review!!.shot.file)
        assertEquals(Tune(),restored.review!!.tune)
        assertEquals(0,restored.review!!.turns)
        val saved=store.read()!!
        assertEquals(listOf(front,back),saved.shots.map { it.file })
        assertEquals(1,saved.shots.first().edit!!.turns)
        assertEquals(2,store.pages(saved).size)
        restored.discard()
        settle(restored)
        assertNull(store.read())
    }

    @Test fun splitOrderAndRotation() {
        for(turns in 0..3) for(rtl in listOf(false,true)) {
            val pages=bookOrder(.37,turns,rtl)
            assertEquals(listOf(rtl,!rtl),pages.map { it.right })
            for(page in pages) {
                val q=page.bounds()
                assertTrue(Geometry.validCrop(q))
                val xs=q.map { Geometry.rotate(it,90*turns).x }
                assertEquals(if(page.right) .37 else 0.0,xs.minOrNull()!!,1e-8)
                assertEquals(if(page.right) 1.0 else .37,xs.maxOrNull()!!,1e-8)
            }
        }
        for(x in listOf(-1.0,0.0,.09,.91,1.0,Double.NaN,Double.POSITIVE_INFINITY))
            assertThrows(IllegalArgumentException::class.java){ bookOrder(x,0,false) }
        assertThrows(IllegalArgumentException::class.java){ bookOrder(.5,4,true) }
    }

    @Test fun spreadJournalAndSinglePageRetake() {
        val job=fixture()
        val original=job.shots.first().copy(split=true,edit=null)
        store.write(Draft(job.id,Mode.DOCUMENT_BOOK,true,listOf(original),0,true))
        val s=Session(app,SavedStateHandle())
        s.restore(Dao())
        settle(s)
        s.divide(.42,1,true)
        settle(s)
        s.adjust(s.review!!.copy(tune=Tune(light=12),turns=2))
        val pair=kotlinx.coroutines.runBlocking { draftQueue.transaction { store.read()!!.shots } }
        assertEquals(listOf(true,false),pair.map { it.page!!.right })
        assertEquals(12,pair.first().edit!!.tune.light)
        assertEquals(Tune(),pair.last().edit!!.tune)
        assertEquals(1,pair.last().edit!!.turns)
        s.replacing=true
        s.adjust(null)
        val replacement=s.target()
        image(replacement,1)
        s.capture(replacement,1L)
        settle(s)
        val saved=store.read()!!
        assertEquals(listOf(replacement,original.file),saved.shots.map { it.file })
        assertEquals(2,store.pages(saved).size)
        store.validate(original)
    }

    @Test fun croppedLumaAndSavedRotation(){
        val buffer=java.nio.ByteBuffer.wrap(ByteArray(96){it.toByte()})
        buffer.position(3)
        val (y,w,h)=sampleLuma(buffer,2,1,3,2,16,2)
        assertEquals(3,w)
        assertEquals(2,h)
        assertArrayEquals(byteArrayOf(23,25,27,39,41,43),y)
        assertEquals(3,buffer.position())
        val wide=sampleLuma(java.nio.ByteBuffer.allocate(960*480),0,0,960,480,960,1)
        assertEquals(480,wide.second)
        assertEquals(240,wide.third)
        val jpeg=store.target(UUID.randomUUID().toString())
        image(jpeg,0)
        android.media.ExifInterface(jpeg.path).apply {
            setAttribute(android.media.ExifInterface.TAG_ORIENTATION,"6")
            saveAttributes()
        }
        val upright=decode(jpeg,120)
        assertEquals(60,upright.width)
        assertEquals(80,upright.height)
        val pt=Geometry.map(Geometry.Pt(.25,.75),90,upright.width.toDouble(),upright.height.toDouble())
        assertEquals(15.0,pt.x,0.001)
        assertEquals(20.0,pt.y,0.001)
        upright.recycle()
    }
    @Test fun journalFailuresPreserveLastCompleteEdit() {
        val job=fixture()
        val q=Vision.full
        q[0]=Geometry.Pt(.12,.08)
        job.shots.last().edit=Edit(q,Preset.GRAYSCALE,2,true,false)
        store.write(job)
        val changed=job.copy(reviewing=false)
        assertThrows(IOException::class.java){ DraftStore(root,scans){0L}.write(changed) }
        val tmp=File(root,"current.tmp")
        check(tmp.mkdir())
        assertThrows(IOException::class.java){store.write(changed)}
        val recovered=requireNotNull(store.read())
        assertEquals(1,recovered.cursor)
        assertTrue(recovered.reviewing)
        assertEquals(job.shots.map { it.hash },recovered.shots.map { it.hash })
        val e=requireNotNull(recovered.shots.last().edit)
        assertEquals(.12,e.corners[0].x,1e-6)
        assertEquals(Preset.GRAYSCALE,e.preset)
        assertEquals(2,e.turns)
        assertTrue(e.editing)
        val record=File(root,"current.json")
        record.writeText(record.readText().replace(job.shots.first().file.name,"../outside.jpg"))
        assertThrows(IllegalArgumentException::class.java){store.read()}
    }
    @Test fun rollbackCancellationRestartAndCommittedReplay() {
        val dao=Dao()
        val job=fixture()
        store.write(job)
        fun restart():Session {
            val s=Session(app,SavedStateHandle())
            s.restore(dao)
            settle(s)
            assertTrue(s.restored)
            return s
        }
        for(error in listOf(IOException("commit"),CancellationException("interrupted"))){
            val s=restart()
            assertEquals(2L,s.position)
            assertFalse(requireNotNull(s.review).editing)
            dao.failure=error
            s.save(dao,false,"test"){fail()}
            settle(s)
            assertTrue(dao.rows.isEmpty())
            assertTrue(store.pages(job).none { File(it.originalPath).exists() })
            job.shots.forEach { store.validate(it) }
        }
        val s=restart()
        dao.failure=null
        val oldRecord=File(root,"current.json").readBytes()
        var completions=0
        s.save(dao,false,"test"){completions++}
        s.save(dao,false,"test"){completions++}
        settle(s)
        assertEquals(1,completions)
        assertEquals(listOf(0,1),dao.rows.map { it.position })
        assertNull(store.read())
        File(root,"current.json").writeBytes(oldRecord)
        assertEquals(0,restart().count)
        assertNull(store.read())
        dao.rows.forEachIndexed { i,p ->
            assertEquals(job.shots[i].hash,store.digest(File(p.originalPath)))
            assertTrue(File(requireNotNull(p.processedPath)).length()>0)
        }
    }
}
