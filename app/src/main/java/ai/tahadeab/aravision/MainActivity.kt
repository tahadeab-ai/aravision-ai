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

data class State(val tab: Int = 0, val count: Int? = null, val failed: Boolean = false)
data class SelectTab(val index: Int)

@HiltViewModel
class ShellViewModel @Inject constructor(
    private val saved: SavedStateHandle, val db: LibraryDb
) : ViewModel() {
    private val counts = db.library().count().map { State(count = it) }
        .catch { emit(State(failed = true)) }
    val state = combine(saved.getStateFlow("tab", 0), counts) { tab, value ->
        value.copy(tab = tab)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), State())

    fun accept(action: SelectTab) {
        if (action.index in 0..3) saved["tab"] = action.index
    }
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val model by viewModels<ShellViewModel>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            val colors = if (isSystemInDarkTheme()) darkColorScheme(primary = Color(0xFF79DECA))
                else lightColorScheme(primary = Color(0xFF00695C))
            MaterialTheme(colorScheme = colors) { Shell(state, model::accept, model.db) }
        }
    }
}

@Composable
private fun Shell(state: State, select: (SelectTab) -> Unit, db: LibraryDb) {
    val labels = listOf(R.string.home, R.string.scan, R.string.library, R.string.settings)
    val icons = listOf(Icons.Default.Home, Icons.Default.Add, Icons.AutoMirrored.Filled.List, Icons.Default.Settings)
    val count = state.count
    val summary = when {
        state.failed -> stringResource(R.string.error_db)
        count == null -> stringResource(R.string.loading)
        count == 0 -> stringResource(R.string.empty)
        else -> stringResource(R.string.count, count)
    }
    Scaffold(bottomBar = {
        NavigationBar {
            labels.forEachIndexed { i, label ->
                NavigationBarItem(selected = state.tab == i, onClick = { select(SelectTab(i)) },
                    icon = { Icon(icons[i], contentDescription = null) },
                    label = { Text(stringResource(label)) })
            }
        }
    }) { padding ->
        if (state.tab == 1) {
            Box(Modifier.fillMaxSize().padding(padding)) { ScannerEntry(db.library()) { select(SelectTab(2)) } }
            return@Scaffold
        }
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
            .padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Text("AraVision AI", color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleMedium)
            Text(stringResource(labels[state.tab]), style = MaterialTheme.typography.headlineLarge)
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    when (state.tab) {
                        0 -> {
                            Text(summary)
                            Button(onClick = { select(SelectTab(1)) }) { Text(stringResource(R.string.scan)) }
                        }
                        2 -> {
                            val recent by remember(db) { db.library().recent() }.collectAsStateWithLifecycle(emptyList())
                            LibraryEntry(summary, recent.map { it.title })
                        }
                        3 -> SandboxEntry(stringResource(R.string.sandbox_info))
                    }
                }
            }
        }
    }
}
