package ai.tahadeab.aravision

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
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
    @get:Rule val ui=createComposeRule()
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
}
