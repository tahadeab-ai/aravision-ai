package ai.tahadeab.aravision

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.activity.ComponentActivity
import org.robolectric.Shadows.shadowOf
import androidx.compose.ui.platform.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.Density
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ai.tahadeab.aravision.core.database.*
import kotlinx.coroutines.flow.flowOf
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=android.app.Application::class)
class WorkspaceTest {
    @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()
    private val saved=java.util.concurrent.CopyOnWriteArrayList<PageEntity>()
    private val documents=kotlinx.coroutines.flow.MutableStateFlow(emptyList<DocumentEntity>())
    private val dao=object:LibraryDao {
        override suspend fun setFavorite(id: String, enabled: Boolean) {
            documents.value = documents.value.map { if (it.id == id) it.copy(favorite = enabled) else it }
        }
        override suspend fun moveBatch(ids: List<String>, destination: Int) {
            documents.value = documents.value.map {
                if (it.id !in ids) it else it.copy(trashed = destination == 2,
                    archived = if (destination == 2 || it.trashed) it.archived else destination == 1)
            }
        }
        override suspend fun previewsFor(ids: List<String>) = emptyList<DocumentPreview>()
        override fun previews() = flowOf(emptyList<DocumentPreview>())
        override suspend fun coverPath(id: String): String? = null
        override suspend fun pagePaths(ids: List<String>) = emptyList<LibraryPagePath>()
        override suspend fun referencedPaths() = emptyList<String>()
        override suspend fun ocrLines(id: String) = emptyList<String>()
        override fun allPages(): kotlinx.coroutines.flow.Flow<List<PageEntity>> = error("Rendering must never load all OCR pages")
        override fun recent()=documents
        override fun count()=flowOf(0)
        override suspend fun cover(id:String):PageEntity?=null
        override suspend fun pages(id:String)=emptyList<PageEntity>()
        override suspend fun rename(id:String,title:String)=Unit
        override suspend fun updateExpiry(id:String,expiryEpochMs:Long?)=Unit
        override fun textMatches(query:androidx.room.RoomRawQuery)=kotlinx.coroutines.flow.flowOf(emptyList<String>())
        override suspend fun searchPageIds(query:androidx.room.RoomRawQuery)=emptyList<String>()
        override suspend fun activeDocuments(ids:List<String>)=emptyList<ai.tahadeab.aravision.core.database.DocumentEntity>()
        override suspend fun pagesByIds(ids:List<String>)=emptyList<PageEntity>()
        override suspend fun semanticPages(ids: List<String>) = emptyList<ai.tahadeab.aravision.core.database.SemanticPage>()
        override suspend fun ocrPages(limit:Int)=emptyList<PageEntity>()
        override suspend fun storeText(pageId:String,docId:String,original:String,processed:String?,previous:String?,text:String,engine:String) = 1
        override suspend fun insertDocument(document:DocumentEntity)=Unit
        override suspend fun addFolders(rows:List<Folder>)=Unit
        override suspend fun addPlacements(rows:List<Placement>)=Unit
        override suspend fun addLabels(rows:List<Label>)=Unit
        override suspend fun insertPage(page:PageEntity){ saved.add(page) }
    }
    @Test @Config(qualifiers="en-rUS-w800dp-h1000dp")
    fun preferencesAndRestoreKeepTheCurrentDestination() {
        val prefs=ui.activity.getSharedPreferences("workspace",0)
        prefs.edit().putString("unrelated","keep").commit()
        ui.setContent { Workspace(dao) }
        ui.onNodeWithTag("nav-Settings").performClick()
        ui.onNodeWithText("Dark").performClick().assertIsSelected()
        ui.onNodeWithText("Scanner preferences").performScrollTo().performClick()
        ui.onNodeWithText("Automatic").assertIsSelected()
        ui.onNodeWithText("Batch").performScrollTo().performClick()
        ui.onNodeWithText("85%").performScrollTo().performClick()
        ui.onNodeWithText("Auto shutter").performScrollTo().performClick()
        ui.runOnIdle {
            Assert.assertEquals(2,prefs.getInt("theme",-1))
            Assert.assertEquals(3,prefs.getInt("mode",-1))
            Assert.assertEquals(85,prefs.getInt("quality",-1))
            Assert.assertTrue(prefs.getBoolean("auto",false))
            Snapshot(emptyList(),emptyList(),1,1,false,false,emptySet(),1,75).applyTo(prefs)
        }
        ui.onNodeWithTag("nav-Settings").assertIsSelected()
        ui.onNodeWithText("كتاب").assertIsSelected()
        ui.onNodeWithText("العودة إلى الإعدادات").performScrollTo().performClick()
        ui.onNodeWithText("العربية").assertIsSelected()
        Assert.assertEquals("keep",prefs.getString("unrelated",null))
        ui.onNodeWithTag("nav-Tools").performClick()
        ui.onNodeWithText("افتح مستندًا محفوظًا في المكتبة واختر PDF لتصدير صفحاته.").assertHasNoClickAction()
    }

    @Test @Config(qualifiers="en-rUS-w360dp-h800dp")
    fun productionToolsAndLicenses() {
        ui.setContent { Workspace(dao) }
        ui.onNodeWithTag("nav-Tools").performClick()
        ui.onNodeWithText("Enhance photos").assertHasClickAction()
        ui.onNodeWithText("Open a saved document in Library and choose PDF to export its pages.").assertHasNoClickAction()
        ui.onNodeWithText("Open library").performScrollTo().performClick()
        ui.onNodeWithTag("nav-Library").assertIsSelected()
        ui.onNodeWithTag("nav-Settings").performClick()
        ui.onNodeWithText("About AraVision AI").performScrollTo().performClick()
        ui.onNodeWithText("Open-source licenses").performScrollTo().performClick()
        ui.onNodeWithText("Apache License 2.0").assertExists()
        ui.onNodeWithText("Inter · IBM Plex Sans Arabic").assertExists()
        ui.onNodeWithText("Close").performClick()
        ui.onNodeWithTag("nav-Settings").assertIsSelected()
    }

    @Test fun metadataFiltersAndSorts() {
        val docs=listOf(DocumentEntity("a","Z 2026",2),DocumentEntity("b","Alpha",1),
            DocumentEntity("c","Report 42",3))
        val info=mapOf("a" to LibraryInfo(setOf("JPEG","PNG"),15L),
            "b" to LibraryInfo(setOf("PNG"),32L))
        fun ids(order:LibraryOrder,term:String="",type:String?=null)=
            libraryResults(docs,info,term,type,order).map { it.id }
        Assert.assertEquals(listOf("c","a","b"),ids(LibraryOrder.DATE))
        Assert.assertEquals(listOf("b","c","a"),ids(LibraryOrder.NAME))
        Assert.assertEquals(listOf("b","a","c"),ids(LibraryOrder.SIZE))
        Assert.assertEquals(listOf("a"),ids(LibraryOrder.DATE," jpeg ","PNG"))
        Assert.assertTrue(ids(LibraryOrder.DATE,"alpha","JPEG").isEmpty())
    }
    @Test @Config(sdk=[31],qualifiers="en-rUS-w360dp-h800dp")
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun pickerCancelMixedInputAndReopen()=exerciseReview(false)

    @Test @Config(sdk=[31],qualifiers="en-rUS-w840dp-h420dp-land")
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun landscapeReview()=exerciseReview(true)

    private fun exerciseReview(landscape:Boolean){
        ui.activity.getSharedPreferences("workspace", 0).edit().putInt("scanner_engine", 1).commit()
        val app=shadowOf(ui.activity.application)
        app.denyPermissions(android.Manifest.permission.CAMERA)
        val resolver=shadowOf(ui.activity.contentResolver)
        val bytes=java.io.ByteArrayOutputStream().apply {
            val bmp=android.graphics.Bitmap.createBitmap(1600,800,android.graphics.Bitmap.Config.ARGB_8888)
            check(bmp.compress(android.graphics.Bitmap.CompressFormat.PNG,100,this))
            bmp.recycle()
        }.toByteArray()
        val good=android.net.Uri.parse("content://fixture/one.jpg")
        val bad=android.net.Uri.parse("content://fixture/two")
        val expired=android.net.Uri.parse("content://fixture/expired")
        val pressure=android.net.Uri.parse("content://fixture/pressure")
        resolver.registerInputStream(expired,object:java.io.InputStream(){
            override fun read():Int=throw SecurityException("expired")
        })
        resolver.registerInputStream(pressure,object:java.io.InputStream(){
            override fun read():Int=throw OutOfMemoryError("simulated allocation failure")
        })
        resolver.registerInputStream(good,bytes.inputStream())
        resolver.registerInputStream(bad,byteArrayOf(0,1,2).inputStream())
        ui.setContent { Workspace(dao) }
        fun deliver(result:Int,data:android.content.Intent?) {
            if(landscape) ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Import photos"))
            ui.onNodeWithText("Import photos").performClick()
            ui.waitForIdle()
            ui.runOnIdle {
                val launch=shadowOf(ui.activity).nextStartedActivityForResult
                check(ui.activity.activityResultRegistry.dispatchResult(launch.requestCode,result,data))
            }
        }
        deliver(android.app.Activity.RESULT_CANCELED,null)
        ui.onNodeWithText("AraVision AI").assertExists()
        deliver(android.app.Activity.RESULT_OK,android.content.Intent().apply {
            clipData=android.content.ClipData.newRawUri("photos",bad).apply {
                addItem(android.content.ClipData.Item(expired))
                addItem(android.content.ClipData.Item(pressure))
                addItem(android.content.ClipData.Item(good))
            }
        })
        ui.waitUntil(30000) { ui.onAllNodesWithText("Preview").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Files skipped: 3").assertExists()
        ui.onNodeWithText("Could not finish.",substring=true).assertDoesNotExist()
        if(landscape){
            ui.onNodeWithText("Discard all").assertIsDisplayed().performClick()
            ui.onNodeWithText("Cancel").performClick()
            ui.onNodeWithText("Full frame").performScrollTo().performClick()
            ui.onNodeWithText("Undo crop").assertIsEnabled().performClick()
        }
        ui.onNodeWithText("Preview").performScrollTo().assertIsDisplayed().performClick()
        ui.waitUntil(30000) { ui.onAllNodes(hasText("Save document") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Save document").assertIsDisplayed().performClick()
        // Synchronize the paused Robolectric main looper with the background encode.
        ui.waitUntil(30000) {
            val errors=ui.onAllNodesWithText("Could not finish.",substring=true).fetchSemanticsNodes()
            check(errors.isEmpty()) { "Saving the accepted page failed" }
            saved.isNotEmpty()
        }
        ui.waitForIdle()
        ui.activityRule.scenario.recreate()
        val page=saved.single()
        val source=java.io.File(page.originalPath)
        Assert.assertEquals("png",source.extension)
        Assert.assertArrayEquals(bytes,source.readBytes())
        val processed=java.io.File(requireNotNull(page.processedPath))
        val preview=ai.tahadeab.aravision.feature.scanner.decode(processed,120)
        Assert.assertTrue(preview.width in 1..120)
        preview.recycle()
    }
    @Test @Config(qualifiers="en-rUS-w360dp-h900dp-port")
    fun searchLargeLibraryAndRestoreTrash(){
        documents.value=List(1000){ DocumentEntity("fixture$it","Sample $it",it.toLong()) }
        ui.setContent { Workspace(dao) }
        ui.onNodeWithTag("nav-Library").performClick()
        ui.onNodeWithTag("library-search").performTextInput("999")
        ui.onNodeWithText("Sample 999").assertExists()
        ui.onNodeWithText("Sample 998").assertDoesNotExist()
        ui.onNodeWithContentDescription("More options").performClick()
        ui.onNodeWithText("Select").performClick()
        ui.onNodeWithText("Sample 999").performClick()
        ui.onAllNodesWithText("Trash").onLast().performScrollTo().performClick()
        ui.onNode(hasText("Close") and hasAnyAncestor(isDialog())).performClick()
        ui.onNodeWithText("Sample 999").assertExists()
        ui.onAllNodesWithText("Trash").onLast().performScrollTo().performClick()
        ui.onNodeWithTag("confirm-trash").performClick()
        ui.onNodeWithText("Sample 999").assertDoesNotExist()
        ui.onNodeWithContentDescription("More options").performClick()
        ui.onNodeWithText("Trash").performClick()
        ui.onNodeWithText("Sample 999").assertExists()
    }
    @Test @Config(qualifiers="en-rUS-w320dp-h800dp-port")
    fun compactLanguageSwitchRestoresSettings() {
        val restore=StateRestorationTester(ui)
        restore.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,1.5f)){ Workspace(dao) }
        }
        fun settingsLeft()=ui.onNodeWithTag("nav-Settings").assertIsDisplayed().fetchSemanticsNode().boundsInRoot.left
        val englishLeft=settingsLeft()
        ui.onNodeWithTag("nav-Settings").performClick()
        ui.onNodeWithText("العربية").performScrollTo().performClick()
        ui.onNodeWithText("اللغة").assertExists()
        Assert.assertTrue(settingsLeft()<englishLeft)
        restore.emulateSavedInstanceStateRestore()
        ui.onNodeWithText("اللغة").assertExists()
        Assert.assertTrue(settingsLeft()<englishLeft)
        ui.onNodeWithTag("language-system").assertTextEquals("النظام").performScrollTo().performClick()
        ui.onNodeWithText("Language").assertExists()
        Assert.assertEquals(englishLeft,settingsLeft(),1f)
    }

    private fun checkShelf(label:String) {
        ui.setContent {
            val density=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density,2f)){ Workspace(dao) }
        }
        ui.onNodeWithTag("nav-Library").performClick().assertIsSelected()
        ui.onNodeWithTag("library-title").assertTextEquals(label)
        fun bounds() {
            val boxes=listOf("title","count","search","filters").map {
                ui.onNodeWithTag("library-"+it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            }
            boxes.zipWithNext().forEach { (a,b) -> Assert.assertTrue("$a overlaps $b",a.bottom < b.top) }
        }
        bounds()
        documents.value=listOf(DocumentEntity("fixture","Sample",1L))
        ui.waitForIdle()
        ui.onNodeWithText("Sample").assertExists()
        bounds()
        ui.onNodeWithTag("library-search").performTextInput("Sam")
        ui.onNodeWithTag("library-search").performImeAction()
        ui.onNodeWithTag("library-search").assertIsNotFocused()
    }
    @Test @Config(qualifiers="en-rUS-w360dp-h900dp-port") fun shelfEnglish()=checkShelf("Library")
    @Test @Config(qualifiers="ar-rSA-ldrtl-w360dp-h900dp-port-night") fun shelfArabic()=checkShelf("المكتبة")
    @Test @Config(qualifiers="en-rUS-w412dp-h960dp-port")
    fun homeRecentsAndBack() {
        ui.setContent { Workspace(dao) }
        ui.onNodeWithTag("nav-Home").assertIsSelected()
        ui.onNodeWithText("Your library is empty.").performScrollTo().assertIsDisplayed()
        documents.value=listOf(DocumentEntity("fixture","Report ٢٠٢٦",123L))
        ui.onNodeWithText("Report ٢٠٢٦").performScrollTo().assertHasClickAction()
        ui.onNodeWithText("View all").performClick()
        ui.onNodeWithTag("nav-Library").assertIsSelected().performClick()
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithTag("nav-Home").assertIsSelected()
        ui.onNodeWithText("More tools").performClick()
        ui.onNodeWithTag("nav-Tools").assertIsSelected()
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithTag("nav-Home").assertIsSelected()
    }
    private fun checkHome(scale:Float){
        ui.setContent {
            val density=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density,scale)){
                Workspace(dao)
            }
        }
        ui.onNodeWithText("AraVision AI").assertIsDisplayed()
        ui.onAllNodes(hasClickAction()).assertCountEqualsOrMore(4)
    }
    private fun SemanticsNodeInteractionCollection.assertCountEqualsOrMore(n:Int) {
        Assert.assertTrue(fetchSemanticsNodes().size>=n)
    }
    @Test @Config(qualifiers="en-rUS-w360dp-h800dp-port-notnight") fun small()=checkHome(1f)
    @Test @Config(qualifiers="ar-rSA-ldrtl-w600dp-h960dp-port-night") fun arabic()=checkHome(2f)
    @Test @Config(qualifiers="en-rUS-w840dp-h420dp-land-night") fun landscape()=checkHome(2f)
    private fun navigate(arabic:Boolean, granted:Boolean) {
        ui.activity.getSharedPreferences("workspace", 0).edit().putInt("scanner_engine", 1).commit()
        val app=shadowOf(ui.activity.application)
        val permission=android.Manifest.permission.CAMERA
        if(granted) app.grantPermissions(permission) else app.denyPermissions(permission)
        val restore=StateRestorationTester(ui)
        restore.setContent { Workspace(dao) }
        val scan=if(arabic) "مسح" else "Scan"
        val close=if(arabic) "إغلاق" else "Close"
        val actions=if(arabic) listOf("كتاب","مسح متعدد","بطاقة الهوية","ترميم ذكي","استيراد صور") else listOf("Book","Batch","ID 2-in-1","AI Restore","Import photos")
        for((i,label) in (listOf(scan,scan)+actions).withIndex()){
            if (i in 2..4) ui.onNodeWithTag("nav-Tools").performClick()
            val button=when(i){
                0->ui.onNodeWithText(if(arabic)"مسح مستند" else "Scan document")
                1->ui.onNodeWithContentDescription(scan)
                else->ui.onNodeWithText(label)
            }
            if (i in 2..4) button.performScrollTo()
            button.performClick()
            ui.onNodeWithText(close).assertExists()
            if(label in actions.takeLast(2)) {
                ui.onNodeWithText(if(arabic)"السماح بالكاميرا" else "Allow camera").assertDoesNotExist()
                ui.onNodeWithText("EN").assertDoesNotExist()
                ui.onNodeWithText("عربي").assertDoesNotExist()
            } else if(!granted) ui.onNodeWithText(if(arabic)"السماح بالكاميرا" else "Allow camera").assertExists()
            if(i==0){
                restore.emulateSavedInstanceStateRestore()
                ui.onNodeWithText(close).assertExists()
            }
            if(i%2==0) ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
            else ui.onNodeWithText(close).performClick()
            if (i in 2..4) ui.onNodeWithTag("nav-Home").performClick()
            ui.onNodeWithText("AraVision AI").assertExists()
        }
    }
    @Test @Config(sdk=[31],qualifiers="en-rUS-w360dp-h800dp")
    fun repeatedEntryAndPermissionReturn() {
        ui.activity.getSharedPreferences("workspace", 0).edit().putInt("scanner_engine", 1).commit()
        val app=shadowOf(ui.activity.application)
        val permission=android.Manifest.permission.CAMERA
        app.denyPermissions(permission)
        ui.setContent { Workspace(dao) }
        repeat(20) { index ->
            ui.onNodeWithContentDescription("Scan").performClick()
            ui.onNodeWithText("Close").assertExists()
            if(index==0) {
                ui.onNodeWithText("Allow camera").assertExists()
                val scenario=ui.activityRule.scenario
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
                app.grantPermissions(permission)
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
                ui.onNodeWithText("Allow camera").assertDoesNotExist()
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
                app.denyPermissions(permission)
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
                ui.onNodeWithText("Allow camera").assertExists()
                app.grantPermissions(permission)
            }
            ui.onNodeWithText("Close").performClick()
            ui.onNodeWithText("AraVision AI").assertExists()
        }
    }
    @Test @Config(sdk=[31],qualifiers="en-rUS-w360dp-h800dp") fun scanDenied()=navigate(false,false)
    @Test @Config(sdk=[31],qualifiers="ar-rSA-ldrtl-w360dp-h800dp") fun scanArabicDenied()=navigate(true,false)
    @Test @Config(sdk=[31],qualifiers="en-rUS-w360dp-h800dp") fun scanGranted()=navigate(false,true)
    @Test @Config(sdk=[31],qualifiers="ar-rSA-ldrtl-w360dp-h800dp") fun scanArabicGranted()=navigate(true,true)

    @Test fun toolPickersExcludeTrashedArchivedAndPrivateDocuments() = kotlinx.coroutines.runBlocking {
        documents.value = listOf(
            DocumentEntity("active","Active",1),
            DocumentEntity("vault","Private",2),
            DocumentEntity("trash","Trash",3,trashed=true),
            DocumentEntity("archive","Archive",4,archived=true)
        )
        ui.activity.getSharedPreferences("workspace",0).edit().putStringSet("private_ids",setOf("vault")).commit()
        Assert.assertEquals(listOf("active"),dao.toolDocuments(ui.activity).map { it.id })
    }

    @Test @Config(qualifiers="en-rUS-w360dp-h800dp")
    fun toolPickerCanReachDocumentsBeyondFirstTwenty() {
        val docs = List(100) { DocumentEntity("item$it", "Invoice $it", it.toLong()) }
        var picked = ""
        ui.setContent { AraTheme(false) { DocumentChoice(docs,null) { picked = it.id } } }
        ui.onNodeWithText("Select a saved document").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("Invoice 99")
        ui.onNode(hasText("Invoice 99") and hasClickAction() and !hasSetTextAction()).performClick()
        ui.runOnIdle { Assert.assertEquals("item99",picked) }
    }
}
