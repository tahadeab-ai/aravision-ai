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
    private val dao=object:LibraryDao {
        override fun recent()=flowOf(emptyList<DocumentEntity>())
        override fun count()=flowOf(0)
        override suspend fun cover(id:String):PageEntity?=null
        override suspend fun pages(id:String)=emptyList<PageEntity>()
        override suspend fun rename(id:String,title:String)=Unit
        override suspend fun insertDocument(document:DocumentEntity)=Unit
        override suspend fun insertPage(page:PageEntity)=Unit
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
        val app=shadowOf(ui.activity.application)
        val permission=android.Manifest.permission.CAMERA
        if(granted) app.grantPermissions(permission) else app.denyPermissions(permission)
        val restore=StateRestorationTester(ui)
        restore.setContent { Workspace(dao) }
        val scan=if(arabic) "مسح" else "Scan"
        val close=if(arabic) "إغلاق" else "Close"
        val actions=if(arabic) listOf("كتاب","دفعة","استيراد صور") else listOf("Book","Batch","Import photos")
        for((i,label) in (listOf(scan,scan)+actions).withIndex()){
            val button=ui.onAllNodesWithText(label)[if(i==1) 1 else 0]
            button.performClick()
            ui.onNodeWithText(close).assertExists()
            if(!granted) ui.onNodeWithText(if(arabic)"السماح بالكاميرا" else "Allow camera").assertExists()
            if(i==0){
                restore.emulateSavedInstanceStateRestore()
                ui.onNodeWithText(close).assertExists()
            }
            if(i%2==0) ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
            else ui.onNodeWithText(close).performClick()
            ui.onNodeWithText("AraVision AI").assertExists()
        }
    }
    @Test @Config(sdk=[31],qualifiers="en-rUS-w360dp-h800dp")
    fun repeatedEntryAndPermissionReturn() {
        val app=shadowOf(ui.activity.application)
        val permission=android.Manifest.permission.CAMERA
        app.denyPermissions(permission)
        ui.setContent { Workspace(dao) }
        repeat(20) { index ->
            ui.onAllNodesWithText("Scan")[0].performClick()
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
}
