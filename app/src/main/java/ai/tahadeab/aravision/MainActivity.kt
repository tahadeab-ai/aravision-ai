package ai.tahadeab.aravision

import android.app.Application
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ai.tahadeab.aravision.core.database.LibraryDb
import ai.tahadeab.aravision.feature.scanner.ScannerEntry
import ai.tahadeab.aravision.feature.library.LibraryEntry
import ai.tahadeab.aravision.feature.sandbox.SandboxEntry
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.*

@HiltAndroidApp
class VisionApp : Application()

@Module
@InstallIn(SingletonComponent::class)
object StorageModule {
    @Provides @Singleton
    fun database(@ApplicationContext context: Context): LibraryDb = LibraryDb.open(context)
}

@AndroidEntryPoint
class MainActivity : androidx.fragment.app.FragmentActivity() {
    @Inject lateinit var db: LibraryDb
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ai.tahadeab.aravision.core.pdf.PdfTextExtractor.init(applicationContext)
        enableEdgeToEdge()
        val input = if (savedInstanceState == null) externalInput(this,intent) else null
        setContent { Workspace(db.library(), db.organization(), input, db.chat()) }
    }
}
