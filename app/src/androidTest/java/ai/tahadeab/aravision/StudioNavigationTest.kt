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

class StudioNavigationTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun studioNavigation() {
        fun click(id:Int) {
            val label=ui.activity.getString(id)
            android.util.Log.i("AraUiTest","open $label")
            val node=ui.onNodeWithText(label)
            if(!node.isDisplayed()) node.performScrollTo()
            node.assertHasClickAction().performClick()
        }
        fun picker(id:Int,photos:Boolean=false) {
            Intents.init()
            try {
                Intents.intending(IntentMatchers.anyIntent()).respondWith(ActivityResult(Activity.RESULT_CANCELED,null))
                click(id)
                ui.waitUntil(10000) { Intents.getIntents().isNotEmpty() }
                val action=Intents.getIntents().first().action
                if(photos) check(action==Intent.ACTION_OPEN_DOCUMENT || action?.contains("PICK_IMAGES")==true)
                else Assert.assertEquals(Intent.ACTION_OPEN_DOCUMENT,action)
                ui.waitForIdle()
            } finally { Intents.release() }
        }
        fun dialog(id:Int,expected:Int,close:Int=R.string.close) {
            click(id)
            val expectedLabel = ui.activity.getString(expected)
            val closeLabel = ui.activity.getString(close)
            android.util.Log.i("AraUiTest", "await $expectedLabel")
            ui.waitUntil(10000) { ui.onAllNodesWithText(expectedLabel).fetchSemanticsNodes().isNotEmpty() }
            ui.onAllNodesWithText(expectedLabel).onLast().assertExists()
            if (expected == R.string.wf_run || expected == R.string.diff_compare) {
                ui.onAllNodesWithText(expectedLabel).onLast().assertIsNotEnabled()
            }
            android.util.Log.i("AraUiTest", "dismiss $closeLabel")
            ui.onAllNodesWithText(closeLabel).onLast().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            ui.waitUntil(10000) { ui.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
        }
        ui.waitUntil(15000) { ui.onAllNodesWithText("Scan document").fetchSemanticsNodes().isNotEmpty() }
        picker(R.string.studio_restore,true)
        ui.waitUntil(10000) { ui.onAllNodesWithTag("nav-Home").fetchSemanticsNodes().isNotEmpty() }
        dialog(R.string.studio_translation,R.string.summarize)
        dialog(R.string.merge_docs,R.string.add_pdf,R.string.pdf_cancel)
        picker(R.string.import_files)
        click(R.string.home_more)
        ui.onNodeWithTag("nav-Tools").assertIsSelected()
        ui.onNodeWithTag("tools-search").performTextInput("Book")
        ui.onNode(hasText("Book") and hasClickAction() and !hasSetTextAction()).assertIsDisplayed()
        ui.onNodeWithText("Merge PDFs").assertDoesNotExist()
        ui.onNodeWithTag("favorite-book").performClick().assertIsOn()
        ui.onNodeWithTag("tools-search").performTextClearance()
        click(R.string.starred)
        ui.onNodeWithText("Book").assertExists()
        ui.onNodeWithTag("favorite-book").performClick()
        click(R.string.v2_tool_all)
        for(id in listOf(R.string.book,R.string.studio_id,R.string.receipt,R.string.studio_board,
            R.string.home_scan,R.string.batch)) {
            click(id)
            ui.waitUntil(15000) { ui.onAllNodesWithText("Allow camera").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("Close").assertExists().performClick()
            ui.onNodeWithTag("nav-Tools").assertIsSelected()
        }
        for(id in listOf(R.string.studio_restore,R.string.v2_enhance)) {
            picker(id,true)
            ui.waitUntil(10000) { ui.onAllNodesWithTag("nav-Tools").fetchSemanticsNodes().isNotEmpty() }
        }
        for(id in listOf(R.string.cv_pdf,R.string.cv_page,R.string.cv_image,R.string.cv_opt))
            dialog(id,R.string.cv_pick)
        for(id in listOf(R.string.merge_docs,R.string.organize_docs))
            dialog(id,R.string.add_pdf,R.string.pdf_cancel)
        dialog(R.string.studio_translation,R.string.summarize)
        for (id in listOf(R.string.wf_book_pdf, R.string.wf_images_pdf,
            R.string.wf_receipt_ledger, R.string.wf_notes_summary, R.string.wf_edit_text,
            R.string.wf_invoice_csv, R.string.wf_exam_pdf, R.string.wf_contract_docx, R.string.wf_id_vault))
            dialog(id, R.string.wf_run)
        dialog(R.string.wf_compare_report, R.string.diff_compare)
        for(id in listOf(R.string.read_pdf,R.string.studio_sign,R.string.import_files)) picker(id)
        for(id in listOf(R.string.studio_ocr,R.string.open_library)) {
            click(id)
            ui.onNodeWithTag("nav-Library").assertIsSelected()
            ui.onNodeWithTag("nav-Tools").performClick()
        }
    }

}
