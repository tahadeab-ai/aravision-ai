package ai.tahadeab.aravision

import androidx.activity.compose.setContent
import android.view.accessibility.AccessibilityNodeInfo
import android.app.Activity
import android.app.Instrumentation.ActivityResult
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.test.espresso.Espresso
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.matcher.IntentMatchers
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.*

class RuntimeNavigationTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private val context get()=instrumentation.targetContext
    private fun tap(text:String)=ui.onNodeWithText(text).assertIsDisplayed().assertHasClickAction().performClick()
    private fun destination(name:String) {
        ui.onNodeWithTag("nav-$name").assertIsDisplayed().performClick()
        ui.onNodeWithTag("nav-$name").assertIsSelected()
    }
    private fun back() { Espresso.pressBack(); ui.waitForIdle() }
    private fun waitText(text:String) {
        ui.waitUntil(20000){ui.onAllNodesWithText(text,substring=true).fetchSemanticsNodes().isNotEmpty()}
    }
    private fun waitForRotatedPage(landscape: Boolean) {
        // Activity recreation may detach the old root before the new one is composed.
        ui.waitUntil(20000) {
            var ready = false
            ui.activityRule.scenario.onActivity { activity ->
                val view = activity.window.decorView
                ready = view.isAttachedToWindow && view.isLaidOut && view.hasWindowFocus() &&
                    view.width > 0 && view.height > 0 && (view.width > view.height) == landscape &&
                    activity.lifecycle.currentState == Lifecycle.State.RESUMED
            }
            ready && ui.onAllNodesWithText("Page 1", substring = true)
                .fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
    }
    private fun separate(vararg nodes:SemanticsNodeInteraction) {
        val bounds=nodes.map { it.assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
        for(i in bounds.indices) for(j in 0 until i)
            check(!bounds[i].overlaps(bounds[j])) { "Overlapping controls $i and $j" }
    }
    private fun paired(name: String, dialog: Boolean = false) {
        val prefs = context.getSharedPreferences("workspace", 0)
        val language = prefs.getInt("language", 0)
        val theme = prefs.getInt("theme", 0)
        fun applySettings(lang: Int, mode: Int) {
            ui.runOnIdle { prefs.edit().putInt("language", lang).putInt("theme", mode).apply() }
            ui.waitForIdle()
        }
        try {
            applySettings(2, 1)
            screen(name, dialog)
            applySettings(2, 2)
            screen("$name-en-dark", dialog)
            applySettings(1, 1)
            screen("$name-ar-light", dialog)
            applySettings(1, 2)
            val expected = when (name) {
                "merge-pdf" -> "دمج ملفات PDF"
                "pdf-settings" -> "إنشاء PDF"
                "pdf-ready", "pdf-viewer", "pdf-thumbnails" -> "مشاركة"
                else -> null
            }
            if (expected != null) {
                ui.onAllNodesWithText(expected).onLast().assertIsDisplayed()
            }
            screen("$name-ar-dark", dialog)
        } finally { applySettings(language, theme) }
    }
    private fun trace(step:String) { android.util.Log.i("AraUiTest",step) }
    private fun screen(name:String, dialog:Boolean=false) {
        trace(name)
        if(name!="08-granted" && name!="scanner-landscape" && name!="live-failure") ui.waitForIdle()
        // Semantics can update before SurfaceFlinger presents the new locale or palette.
        if (!name.startsWith("live-") && name != "08-granted" && name != "scanner-landscape") {
            val presented = java.util.concurrent.CountDownLatch(1)
            val activity = ui.activity
            instrumentation.runOnMainSync {
                val root = activity.window.decorView
                root.postOnAnimation { root.postOnAnimation { root.postOnAnimation { presented.countDown() } } }
                root.postInvalidateOnAnimation()
            }
            check(presented.await(3, java.util.concurrent.TimeUnit.SECONDS)) { "No frame after $name" }
        }
        // PixelCopy of the Compose root omits camera SurfaceView and can
        // invalidate a live backdrop layer. Capture the complete display.
        val bitmap=requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        if (name == "07-landscape") check(bitmap.width > bitmap.height)
        val dir=File(context.getExternalFilesDir(null),"screens").apply { mkdirs() }
        File(dir,"$name.png").outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
        val colors=mutableSetOf<Int>()
        for(y in 0 until bitmap.height step 8) for(x in 0 until bitmap.width step 8) colors.add(bitmap.getPixel(x,y))
        check(colors.size>8) { "Blank rendering: $name" }
        bitmap.recycle()
    }
    private fun library(name:String){
        separate(*listOf("title","count","search","filters").map { ui.onNodeWithTag("library-$it") }.toTypedArray())
        screen(name)
    }
    @Test fun editorAndOutput(){
        val source=File(context.cacheDir,"editor-sample.pdf")
        val rotated=File(context.cacheDir,"editor-turns.pdf")
        val output=File(context.cacheDir,"editor-copy.pdf")
        rotated.delete()
        output.delete()
        try {
            val doc=android.graphics.pdf.PdfDocument()
            try {
                val page=doc.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(300,420,1).create())
                val brush=android.graphics.Paint().apply { textSize=22f }
                page.canvas.drawText("AraVision",26f,54f,brush)
                brush.textSize=14f
                page.canvas.drawText("Document review",26f,88f,brush)
                brush.color=Color.LTGRAY
                for(y in 120..340 step 20) page.canvas.drawLine(26f,y.toFloat(),270f,y.toFloat(),brush)
                doc.finishPage(page)
                source.outputStream().use { doc.writeTo(it) }
            } finally { doc.close() }
            checkMarkup(context,source,rotated,output)
            ReadingSession(source).use { session ->
                ui.activityRule.scenario.onActivity { it.setContent { AraTheme(false){PdfEditor(session,source,0){}} } }
                ui.waitUntil(15000){ui.onAllNodesWithTag("editor-page").fetchSemanticsNodes().isNotEmpty()}
                ui.onNodeWithTag("editor-page").performTouchInput {
                    swipe(percentOffset(.32f,.38f),percentOffset(.65f,.46f))
                }
                ui.onNodeWithText("Save copy").assertIsEnabled()
                screen("pdf-editor",true)
                tap("Undo")
                ui.onNodeWithText("Save copy").assertIsNotEnabled()
                tap("Redo")
                ui.onNodeWithText("Save copy").assertIsEnabled()
                for (suffix in listOf("en-dark", "ar-light", "ar-dark")) {
                    val arabic = suffix.startsWith("ar")
                    val dark = suffix.endsWith("dark")
                    ui.activityRule.scenario.onActivity { activity ->
                        val config = android.content.res.Configuration(activity.resources.configuration).apply {
                            setLocale(java.util.Locale(if (arabic) "ar" else "en"))
                        }
                        val localized = android.view.ContextThemeWrapper(activity, 0).apply { applyOverrideConfiguration(config) }
                        activity.setContent {
                            androidx.compose.runtime.CompositionLocalProvider(
                                androidx.compose.ui.platform.LocalContext provides localized,
                                androidx.compose.ui.platform.LocalConfiguration provides config,
                                androidx.compose.ui.platform.LocalLayoutDirection provides if (arabic) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr
                            ) { AraTheme(dark) { PdfEditor(session,source,0){} } }
                        }
                    }
                    ui.waitUntil(15000){ui.onAllNodesWithTag("editor-page").fetchSemanticsNodes().isNotEmpty()}
                    screen("pdf-editor-$suffix",true)
                }
            }
        } finally { source.delete();rotated.delete();output.delete() }
    }
    @Test fun navigateAndCapture(){
        val runner=Thread.currentThread()
        val watchdog=Thread {
            try {
                Thread.sleep(85000)
                val main=android.os.Looper.getMainLooper().thread
                for(thread in listOf(main,runner)) {
                    thread.stackTrace.take(25).forEach { android.util.Log.i("AraUiTest","frame $it") }
                }
            } catch(_:InterruptedException) { }
        }.apply { isDaemon=true; start() }
        try { exerciseNavigation() } finally { watchdog.interrupt() }
    }
    private fun exerciseNavigation(){
        // Exercise CameraX explicitly. Play Services availability must not select a different test path.
        ui.runOnIdle { context.getSharedPreferences("workspace", 0).edit().putInt("scanner_engine", 1).apply() }
        ui.waitForIdle()
        checkPdf(context.cacheDir)
        waitText("AraVision AI")
        val buttons=listOf("Import photos","Import files","Scan document").map {ui.onNodeWithText(it).assertHasClickAction()}
        separate(*buttons.toTypedArray())
        ui.onNodeWithTag("nav-Home").assertIsSelected()
        screen("01-home")
        paired("home-empty")
        ui.onNodeWithContentDescription("Ask Documents").assertIsDisplayed().performClick()
        ui.waitUntil(10000) { ui.onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty() }
        paired("chat-empty",true)
        back()
        ui.onNodeWithText("Translate").assertIsDisplayed().performClick()
        ui.waitUntil(10000) { ui.onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty() }
        paired("translation",true)
        back()
        trace("merge-click")
        val merge=ui.onNodeWithText("Merge PDFs").assertIsDisplayed().assertHasClickAction()
        trace("merge-visible")
        merge.performClick()
        trace("merge-dialog")
        waitText("Add PDF")
        trace("merge-fixture")
        val vector=File(context.cacheDir,"exports/pages.pdf")
        vector.parentFile!!.mkdirs()
        val doc=android.graphics.pdf.PdfDocument()
        try {
            val page=doc.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(180,240,1).create())
            page.canvas.drawText("AraVision",18f,72f,android.graphics.Paint().apply {textSize=22f})
            doc.finishPage(page)
            vector.outputStream().use { doc.writeTo(it) }
        } finally { doc.close() }
        val pdfUri=FileProvider.getUriForFile(context,context.packageName+".files",vector)
        Intents.init()
        try {
            Intents.intending(IntentMatchers.hasAction(Intent.ACTION_OPEN_DOCUMENT))
                .respondWith(ActivityResult(Activity.RESULT_OK,Intent().setDataAndType(pdfUri,"application/pdf")))
            trace("merge-picker")
            ui.onNodeWithText("Add PDF").assertIsDisplayed().assertIsEnabled()
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            ui.waitUntil(5000) {
                Intents.getIntents().any { it.action == Intent.ACTION_OPEN_DOCUMENT }
            }
            trace("merge-await-thumb")
            ui.waitUntil(30000){ ui.onAllNodesWithTag("pdf-thumb-0",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty() }
            paired("merge-pdf",true)
        } finally { Intents.release(); vector.delete() }
        back()
        destination("Library")
        library("02-library")
        paired("library-empty")
        trace("library-back")
        back()
        ui.onNodeWithTag("nav-Home").assertIsSelected()
        destination("Settings")
        trace("settings-open")
        separate(ui.onNodeWithText("Appearance"),ui.onNodeWithText("Language"))
        tap("Dark")
        trace("theme-dark")
        screen("03-settings")
        tap("العربية")
        screen("settings-ar-dark")
        destination("Tools")
        ui.onNodeWithText("استوديو الذكاء الاصطناعي").assertIsDisplayed()
        screen("tools-ar-dark")
        destination("Library")
        library("04-rtl")
        destination("Settings")
        tap("English")
        tap("Light")
        screen("settings-en-light")
        paired("settings")
        ui.onNodeWithText("AI and models").performScrollTo().performClick()
        ui.onNodeWithText("Offline readiness").performScrollTo().assertIsDisplayed()
        paired("model-manager")
        ui.onNodeWithTag("spatial-download").performScrollTo().assertIsDisplayed()
        paired("spatial-model")
        ui.onNodeWithText("Back to settings").performScrollTo().performClick()
        ui.onNodeWithText("App updates").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("About AraVision AI").performScrollTo().performClick()
        ui.onNodeWithText("Open-source licenses").performScrollTo().assertIsDisplayed()
        screen("settings-about-light")
        destination("Tools")
        screen("tools-en-light")
        paired("tools")
        ui.onNodeWithText("Book").performScrollTo().performClick()
        ui.onNodeWithText("Allow camera").assertIsDisplayed()
        back()
        ui.onNodeWithTag("nav-Tools").assertIsSelected()
        for(label in listOf("Book","Batch")){
            ui.onNodeWithText(label).performScrollTo().performClick()
            ui.onNodeWithText("Allow camera").assertIsDisplayed()
            back()
        }
        destination("Home")
        tap("Scan document")
        separate(ui.onNodeWithText("Close"),ui.onNodeWithText("Allow camera"),ui.onNodeWithText("Gallery"))
        ui.onNodeWithTag("scanner-shutter").assertIsNotEnabled()
        ui.onAllNodes(hasContentDescription("Torch")).assertCountEquals(0)
        ui.onAllNodes(hasContentDescription("Flash")).assertCountEquals(0)
        screen("05-denied")
        tap("Close")
        val file=File(context.cacheDir,"exports/fixture.png")
        file.parentFile!!.mkdirs()
        val source=Bitmap.createBitmap(640,480,Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.rgb(28,94,104))
        android.graphics.Canvas(source).drawCircle(320f,240f,95f,android.graphics.Paint().apply {color=Color.WHITE})
        file.outputStream().use { check(source.compress(Bitmap.CompressFormat.PNG,100,it)) }
        source.recycle()
        val uri=FileProvider.getUriForFile(context,context.packageName+".files",file)
        Intents.init()
        try {
            Intents.intending(IntentMatchers.anyIntent()).respondWith(ActivityResult(Activity.RESULT_OK,Intent().apply { setDataAndType(uri,"image/png");clipData=android.content.ClipData.newRawUri("fixture",uri);addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }))
            destination("Tools")
            ui.onNodeWithText("Batch").performScrollTo().performClick()
            ui.onNodeWithText("Batch").assertIsSelected()
            tap("Gallery")
            waitText("Pages · 1")
            ui.onNodeWithText("Continue").assertIsEnabled()
            paired("scanner-batch")
            tap("Remove last")
            ui.waitUntil(5000){ui.onAllNodesWithText("Continue").fetchSemanticsNodes().isEmpty()}
            ui.onNodeWithTag("scanner-shutter").assertIsNotEnabled()
            tap("Close")
            ui.onNodeWithText("Book").performScrollTo().performClick()
            ui.onNodeWithText("Split spread").performScrollTo().performClick()
            tap("Gallery")
            waitText("Right page first")
            ui.onNodeWithContentDescription("Adjust book gutter").performSemanticsAction(
                androidx.compose.ui.semantics.SemanticsActions.SetProgress){ it(.42f) }
            tap("Right page first")
            paired("book-gutter")
            tap("Split spread")
            waitText("Right page")
            screen("book-right")
            try {
                val preview = hasText("Preview") and isEnabled()
                ui.waitUntil(10000) { ui.onAllNodes(preview).fetchSemanticsNodes().isNotEmpty() }
                ui.onNode(preview).assertIsDisplayed().performSemanticsAction(
                    androidx.compose.ui.semantics.SemanticsActions.OnClick)
                waitText("Next page")
                ui.waitUntil(30000) {
                    ui.onAllNodes(hasText("Next page") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
                }
                tap("Next page")
            } catch (failure: Throwable) {
                runCatching { screen("failure-book-preview", true) }
                throw failure
            }
            waitText("Left page")
            screen("book-left")
            ui.onNodeWithText("Discard all").performScrollTo().performClick()
            ui.onNode(hasText("Discard all") and hasAnyAncestor(isDialog())).performClick()
            waitText("Close")
            tap("Close")
            destination("Home")
            tap("Import photos")
            ui.waitForIdle()
            check(Intents.getIntents().isNotEmpty()) { "Picker was not launched" }
            try { waitText("Drag the corners") }
            catch(error:Throwable){
                screen("failure-import")
                throw AssertionError("Import review missing",error)
            }
            screen("06-import")
            ui.onNodeWithText("Rotate left").performScrollTo().performClick()
            ui.waitForIdle()
            screen("crop-left")
            ui.onNodeWithText("Rotate right").performScrollTo().performClick()
            ui.onNodeWithText("Auto edges").performScrollTo().performClick()
            ui.onNodeWithText("Cancel crop").performScrollTo().performClick()
            ui.onNodeWithText("Full frame").performScrollTo().performClick()
            ui.onNodeWithText("Preview").performScrollTo()
            val inset=14f*context.resources.displayMetrics.density
            ui.onNodeWithTag("crop-canvas").performTouchInput {
                val start=androidx.compose.ui.geometry.Offset(inset,center.y-(width-2*inset)*.375f)
                swipe(start,start+androidx.compose.ui.geometry.Offset(width*.16f,width*.1f),400)
            }
            ui.waitForIdle()
            paired("crop-adjusted")
        } finally { Intents.release() }
        tap("Preview")
        ui.waitUntil(15000){ui.onAllNodes(hasText("Save document") and isEnabled()).fetchSemanticsNodes().isNotEmpty()}
        screen("enhance-original")
        ui.onNodeWithText("Document").performScrollTo().performClick()
        tap("Adjustments")
        ui.onNodeWithContentDescription("Brightness").performSemanticsAction(
            androidx.compose.ui.semantics.SemanticsActions.SetProgress){ it(18f) }
        ui.onNodeWithText("Undo").performScrollTo().performClick()
        ui.onNodeWithText("Redo").performScrollTo().performClick()
        ui.waitUntil(15000){ui.onAllNodes(hasText("Save document") and isEnabled()).fetchSemanticsNodes().isNotEmpty()}
        paired("enhance-adjusted")
        tap("Save document")
        ui.waitUntil(20000){ui.onAllNodesWithTag("library-title").fetchSemanticsNodes().isNotEmpty()}
        ui.activityRule.scenario.recreate()
        waitText("Search titles, tags or text")
        ui.waitUntil(15000){ui.onAllNodes(hasText("Scan_",substring=true)).fetchSemanticsNodes().isNotEmpty()}
        ui.waitUntil(15000){ui.onAllNodes(hasText("JPEG",substring=true) or hasText("PNG",substring=true)).fetchSemanticsNodes().isNotEmpty()}
        paired("library-list")
        ui.onNodeWithContentDescription("Add").performClick()
        ui.onNodeWithText("New folder").performClick()
        ui.onNodeWithTag("folder-input").performTextInput("Receipts")
        ui.onNodeWithText("Save").performClick()
        waitText("Receipts")
        ui.onAllNodes(hasText("Scan_",substring=true))[0].performScrollTo().performTouchInput { longClick() }
        ui.onNodeWithText("Move to").performScrollTo().performClick()
        ui.onNodeWithText("Receipts").performClick()
        ui.waitUntil(15000) {
            ui.onAllNodes(hasText("Receipts",substring=true)).fetchSemanticsNodes().size >= 2
        }
        ui.onNodeWithText("Receipts").performScrollTo().performClick()
        waitText("Rename folder")
        ui.onAllNodes(hasText("Scan_",substring=true))[0].performScrollTo()
        screen("library-folder")
        ui.onNodeWithContentDescription("Grid").performScrollTo().performClick()
        ui.onAllNodes(hasText("Scan_",substring=true))[0].performScrollTo()
        paired("library-grid")
        ui.onAllNodes(hasText("Scan_",substring=true))[0].performClick()
        waitText("Page 1")
        screen("07-reopen")
        paired("document")
        ui.onNodeWithText("PDF").performScrollTo().performClick()
        waitText("Create PDF")
        paired("pdf-settings",dialog=true)
        tap("Create PDF")
        ui.waitUntil(15000) {
            ui.onAllNodes(hasText("Save") and hasAnyAncestor(isDialog())).fetchSemanticsNodes().isNotEmpty()
        }
        paired("pdf-ready",dialog=true)
        tap("Open PDF")
        ui.waitUntil(15000) { ui.onAllNodesWithTag("pdf-page-0").fetchSemanticsNodes().isNotEmpty() }
        paired("pdf-viewer",dialog=true)
        tap("Pages")
        ui.waitUntil(10000) { ui.onAllNodesWithTag("pdf-thumb-0",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty() }
        paired("pdf-thumbnails",dialog=true)
        ui.onNode(hasText("Close") and hasAnyAncestor(isDialog())).performClick()
        waitText("Open PDF")
        ui.onNode(hasText("Close") and hasAnyAncestor(isDialog())).performClick()
        try {
            instrumentation.uiAutomation.setRotation(android.app.UiAutomation.ROTATION_FREEZE_90)
            ui.waitUntil(15000){context.resources.configuration.orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE}
            waitForRotatedPage(true)
            screen("07-landscape")
        } finally {
            instrumentation.uiAutomation.setRotation(android.app.UiAutomation.ROTATION_UNFREEZE)
        }
        ui.waitUntil(15000){context.resources.configuration.orientation==android.content.res.Configuration.ORIENTATION_PORTRAIT}
        waitForRotatedPage(false)
        back()
        destination("Home")
        // The only stored document was created via the disposable picker fixture above.
        val recent = hasTestTag("recent-document")
        fun captureHome(name:String, rtl:Boolean) {
            val left=ui.onNodeWithTag("nav-Home").fetchSemanticsNode().boundsInRoot.left
            val right=ui.onNodeWithTag("nav-Settings").fetchSemanticsNode().boundsInRoot.left
            check((left>right)==rtl)
            ui.onNode(hasScrollToIndexAction()).performScrollToNode(recent)
            ui.onNode(recent).assertIsDisplayed()
            ui.waitUntil(10000){ui.onAllNodes(hasProgressBarRangeInfo(androidx.compose.ui.semantics.ProgressBarRangeInfo.Indeterminate)).fetchSemanticsNodes().isEmpty()}
            screen(name)
        }
        captureHome("home-en-light",false)
        ui.onNode(recent).performClick()
        waitText("Page 1")
        back()
        ui.onNodeWithTag("nav-Home").assertIsSelected()
        destination("Settings")
        tap("Dark")
        tap("العربية")
        destination("Home")
        captureHome("home-ar-dark",true)
        ui.onNodeWithContentDescription("مسح").performClick()
        ui.onNodeWithTag("scanner-shutter").assertIsNotEnabled()
        screen("scanner-ar-dark")
        back()
        destination("Settings")
        tap("English")
        tap("Light")
        destination("Home")
        // The recent-document checks deliberately scrolled the persisted Home grid.
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        ui.onNodeWithText("AraVision AI").assertIsDisplayed()
        ui.onNodeWithContentDescription("Scan").performClick()
        ui.onNodeWithText("Allow camera").assertExists()
        val scenario=ui.activityRule.scenario
        scenario.moveToState(Lifecycle.State.CREATED)
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName,android.Manifest.permission.CAMERA)
        scenario.moveToState(Lifecycle.State.RESUMED)
        // Live CameraX never becomes an idle Espresso resource on some
        // SurfaceView devices. Inspect the actual accessibility tree while
        // pumping Compose frames, without waiting for the analyzer to stop.
        val automation=instrumentation.uiAutomation
        fun find(node:AccessibilityNodeInfo?,label:String):AccessibilityNodeInfo? {
            if(node==null || !node.refresh())return null
            if(node.isVisibleToUser && (node.contentDescription?.toString()==label ||
                (label!="Scan" && node.text?.toString()==label)))return node
            for(i in 0 until node.childCount) find(node.getChild(i),label)?.let { return it }
            return null
        }
        fun visible(label:String)=find(automation.rootInActiveWindow,label)
        fun liveWait(label:String,condition:()->Boolean){
            val deadline=android.os.SystemClock.elapsedRealtime()+20000
            do {
                ui.mainClock.advanceTimeBy(48)
                Thread.sleep(65)
                if(condition())return
            } while(android.os.SystemClock.elapsedRealtime()<deadline)
            screen("live-failure")
            val controls=listOf("Scan","Gallery","Close","Starting camera","Retry","Allow camera","Flash").joinToString { name ->
                val node=visible(name)
                val state=if(android.os.Build.VERSION.SDK_INT>=30)node?.stateDescription else null
                "$name=${node?.isEnabled}/$state/${node?.isChecked}"
            }
            error("Live camera did not reach $label ($controls)")
        }
        fun control(label:String):AccessibilityNodeInfo {
            var node=requireNotNull(visible(label)) { "Missing $label" }
            while(!node.isClickable)node=node.parent ?: break
            return node
        }
        fun click(label:String){
            check(control(label).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        }
        fun toggled(label:String,on:Boolean):Boolean {
            val node=control(label)
            // Compose publishes the localized stateDescription on this toggle.
            // Some API 31 services do not also expose the checkable bit.
            val description=if(android.os.Build.VERSION.SDK_INT>=30) node.stateDescription?.toString() else null
            return if(description!=null) description==(if(on) "On" else "Off")
                else node.isCheckable && node.isChecked==on
        }
        fun ready()=visible("Scan")?.isEnabled==true && visible("Gallery")!=null &&
            visible("Close")!=null && visible("Allow camera")==null
        trace("live-start")
        liveWait("streaming shutter"){ready()}
        if (androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("endurance") == "true") {
            val started = android.os.SystemClock.elapsedRealtime()
            var nextSample = started
            android.util.Log.i("AraEndurance", "begin")
            while (android.os.SystemClock.elapsedRealtime() - started < 1_800_000L) {
                Thread.sleep(1000)
                ui.mainClock.advanceTimeBy(48)
                val now = android.os.SystemClock.elapsedRealtime()
                if (now >= nextSample) {
                    check(ready()) { "Scanner controls unavailable after ${now - started} ms" }
                    android.util.Log.i("AraEndurance", "elapsedMs=${now-started} pssKiB=${android.os.Debug.getPss()}")
                    nextSample += 30_000L
                }
            }
            check(ready())
            android.util.Log.i("AraEndurance", "end")
        }
        check(control("Gallery").isClickable)
        if(visible("Flash")!=null){
            click("Flash")
            liveWait("flash on"){toggled("Flash",true)}
            click("Torch")
            liveWait("torch on, flash off"){toggled("Torch",true) && toggled("Flash",false)}
            click("Torch")
            liveWait("torch off"){toggled("Torch",false)}
        }
        screen("08-granted")
        try {
            automation.setRotation(android.app.UiAutomation.ROTATION_FREEZE_90)
            liveWait("landscape preview"){
                context.resources.configuration.orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE && ready()
            }
            val bounds=listOf("Scan","Gallery","Close").map { name ->
                android.graphics.Rect().also { control(name).getBoundsInScreen(it); check(!it.isEmpty) }
            }
            for(i in bounds.indices)for(j in 0 until i)check(!android.graphics.Rect.intersects(bounds[i],bounds[j]))
            screen("scanner-landscape")
        } finally {
            automation.setRotation(android.app.UiAutomation.ROTATION_UNFREEZE)
        }
        liveWait("portrait preview"){
            context.resources.configuration.orientation==android.content.res.Configuration.ORIENTATION_PORTRAIT && ready()
        }
        check(automation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK))
        liveWait("home after camera"){visible("AraVision AI")!=null}
        ui.onNodeWithText("AraVision AI").assertIsDisplayed()
        for (rtl in listOf(false, true)) {
            scenario.onActivity { it.setContent { AraShowcase(rtl, rtl, false) } }
            val home = if (rtl) "الرئيسية" else "Home"
            ui.onNode(hasText(home) and isSelected()).assertIsDisplayed()
            screen(if (rtl) "design-ar-dark" else "design-en-light")
            ui.onNodeWithContentDescription(if (rtl) "مسح" else "Scan").performClick()
            tap(if (rtl) "إغلاق" else "Close")
            ui.waitForIdle()
        }
    }
}
