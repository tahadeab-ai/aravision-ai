package ai.tahadeab.aravision

import ai.tahadeab.aravision.workspaceString as stringResource
import android.content.SharedPreferences
import ai.tahadeab.aravision.core.inference.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import ai.tahadeab.aravision.core.opencv.DetectorModels
import ai.tahadeab.aravision.core.opencv.DownloadState
import ai.tahadeab.aravision.core.opencv.VlmFiles
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat

private val qualities = listOf(75, 85, 95)

// Keep the original backup keys. Restore and scanner changes use the same observation path.
internal class WorkspaceSettings(private val prefs: SharedPreferences) {
    private var revision by mutableIntStateOf(0)
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
    fun observe() {
        prefs.registerOnSharedPreferenceChangeListener(listener)
        revision++
    }
    fun dispose() = prefs.unregisterOnSharedPreferenceChangeListener(listener)

    private fun number(key: String, fallback: Int = 0): Int {
        revision
        return prefs.getInt(key, fallback)
    }
    private fun flag(key: String): Boolean {
        revision
        return prefs.getBoolean(key, false)
    }
    var language: Int
        get() = number("language")
        set(value) { prefs.edit().putInt("language", value).apply() }
    var theme: Int
        get() = number("theme")
        set(value) { prefs.edit().putInt("theme", value).apply() }
    var mode: Int
        get() = number("mode")
        set(value) { prefs.edit().putInt("mode", value).apply() }
    var quality: Int
        get() = number("quality", 95)
        set(value) { prefs.edit().putInt("quality", value).apply() }
    var auto: Boolean
        get() = flag("auto")
        set(value) { prefs.edit().putBoolean("auto", value).apply() }
    var scannerEngine: Int
        get() = number("scanner_engine", 0)
        set(value) { prefs.edit().putInt("scanner_engine", value).apply() }
    var hide: Boolean
        get() = flag("hide")
        set(value) { prefs.edit().putBoolean("hide", value).apply() }
}

@Composable
private fun Section(title: Int, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    AraGlassSurface(Modifier.fillMaxWidth(), raised = false) {
        Column(Modifier.fillMaxWidth().padding(Ara.margin), verticalArrangement = Arrangement.spacedBy(Ara.gap)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Ara.sm)) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
                AraSectionHeader(stringResource(title))
            }
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Options(title: Int, labels: List<String>, index: Int, choose: (Int) -> Unit) {
    Text(stringResource(title), style = MaterialTheme.typography.labelLarge)
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Ara.sm)) {
        labels.forEachIndexed { position, label ->
            val chip = Modifier.heightIn(min = Ara.target)
            FilterChip(position == index, { choose(position) }, { Text(label) },
                modifier = if (title == R.string.language && position == 0) chip.testTag("language-system") else chip)
        }
    }
}

@Composable
private fun Toggle(name: Int, desc: Int, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = Ara.target).toggleable(enabled, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = Ara.sm)) {
            Text(stringResource(name), style = MaterialTheme.typography.labelLarge)
            Detail(stringResource(desc))
        }
        Switch(enabled, null)
    }
}

@Composable
private fun Detail(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Page(title: Int, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 840.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(Ara.margin),
            verticalArrangement = Arrangement.spacedBy(Ara.margin)) {
            Text(stringResource(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            content()
        }
    }
}

@Composable
private fun DetectorCard() {
    val root = LocalContext.current.filesDir
    val scope = rememberCoroutineScope()
    var transfer by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val progress by DetectorModels.progress.collectAsState()
    val version by DetectorModels.version.collectAsState()
    var status by remember { mutableStateOf<DetectorModels.Status?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(version, busy) {
        if (!busy) try {
            status = withContext(Dispatchers.IO) { DetectorModels.status(root) }
        } catch(e:kotlinx.coroutines.CancellationException) { throw e }
        catch(_:Exception) { failed=true;status=DetectorModels.Status(false,false) }
    }
    Section(R.string.detector_title, scanIcon) {
        Detail("\u2066YOLO11n-seg · 5.5 MB\u2069")
        when(val phase = progress) {
            is DownloadState.Downloading -> {
                LinearProgressIndicator(progress={ phase.percent/100f },modifier=Modifier.fillMaxWidth())
                Detail(String.format(java.util.Locale.US,"\u2066%.1f / %.1f MB · %d%%\u2069",
                    phase.downloadedBytes/1048576.0,phase.totalBytes/1048576.0,phase.percent))
                TextButton(onClick={ transfer?.cancel() }) { Text(stringResource(R.string.cancel_download)) }
            }
            DownloadState.Verifying -> Detail(stringResource(R.string.model_verifying))
            is DownloadState.Error -> Detail(when(phase.reason) {
                "network" -> stringResource(R.string.model_network)
                "verification" -> stringResource(R.string.detector_error)
                else -> stringResource(R.string.model_network)+" "+phase.reason
            })
            else -> Unit
        }
        val current = status
        if (current != null) {
            Detail(stringResource(if (current.active) R.string.detector_active else R.string.detector_cv))
            if (progress !is DownloadState.Error && (failed || (current.present && !current.active))) Detail(stringResource(R.string.detector_error))
            OutlinedButton(enabled = !busy, onClick = {
                busy = true
                failed = false
                transfer = scope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            if (current.present) DetectorModels.delete(root) else DetectorModels.install(root,requireNotNull(coroutineContext[kotlinx.coroutines.Job]))
                        }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        failed = true
                    } finally {
                        status = null
                        busy = false
                    }
                }
            }) {
                Text(stringResource(if (current.present) R.string.detector_delete else R.string.detector_download))
            }
        }
        if ((busy || current == null) && progress !is DownloadState.Downloading) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

@Composable
internal fun SettingsScreen(state: WorkspaceSettings, backup: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    Page(R.string.settings) {
        Section(R.string.app_preferences, Icons.Default.Settings) {
            Options(R.string.appearance, listOf(R.string.system, R.string.light, R.string.dark).map { stringResource(it) },
                state.theme) { state.theme = it }
            HorizontalDivider()
            Options(R.string.language, listOf(R.string.system, R.string.language_ar, R.string.language_en).map { stringResource(it) },
                state.language) { state.language = it }
        }
        Section(R.string.scanner_preferences, scanIcon) {
            Toggle(R.string.automatic, R.string.auto_desc, state.auto) { state.auto = it }
            HorizontalDivider()
            Options(
                R.string.scanner_engine_title,
                listOf(R.string.scanner_engine_mlkit, R.string.scanner_engine_standalone).map { stringResource(it) },
                state.scannerEngine.coerceIn(0, 1)
            ) { state.scannerEngine = it }
            Options(R.string.default_mode, listOf(R.string.auto_mode, R.string.book, R.string.receipt, R.string.batch)
                .map { stringResource(it) }, state.mode) { state.mode = it }
            val labels = remember(locale) {
                val format = NumberFormat.getPercentInstance(locale)
                qualities.map { format.format(it / 100.0) }
            }
            Options(R.string.quality, labels, qualities.indexOf(state.quality)) { state.quality = qualities[it] }
        }
        DetectorCard()
        PackCard()
        BenchmarkCard()
        Section(R.string.security_title, Icons.Default.Lock) {
            Toggle(R.string.protect, R.string.protect_desc, state.hide) { state.hide = it }
            Detail(stringResource(R.string.security_detail))
        }
        Section(R.string.storage_backup, batchIcon) {
            for ((label, dir) in listOf(R.string.storage_usage to ctx.filesDir, R.string.cache_usage to ctx.cacheDir)) {
                val bytes by produceState<Long?>(null, dir) {
                    value = withContext(Dispatchers.IO) { dir.walkTopDown().filter { it.isFile }.sumOf { it.length() } }
                }
                Detail(stringResource(label) + " · " + (bytes?.let { android.text.format.Formatter.formatFileSize(ctx, it) } ?: "…"))
            }
            HorizontalDivider()
            backup()
        }
        Section(R.string.about, Icons.Default.Refresh) { Updates() }
        Section(R.string.project_title, Icons.Default.Info) {
            Detail(stringResource(R.string.project_summary))
            Licenses()
        }
    }
}

@Composable
private fun Licenses() {
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { open = true }) { Text(stringResource(R.string.oss_licenses)) }
    if (!open) return
    val resources = LocalContext.current.resources
    val notices by produceState("", resources) {
        value = withContext(Dispatchers.IO) {
            listOf(R.raw.apache_2, R.raw.inter_ofl, R.raw.ibmplexsansarabic_ofl).joinToString("\n\n") {
                resources.openRawResource(it).bufferedReader().use { reader -> reader.readText() }
            }
        }
    }
    AlertDialog(onDismissRequest = { open = false }, title = { Text(stringResource(R.string.oss_licenses)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("AndroidX · Kotlin · Dagger · OpenCV · Tesseract", style = MaterialTheme.typography.titleMedium)
                Detail("Apache License 2.0")
                Spacer(Modifier.height(Ara.gap))
                Text("Inter · IBM Plex Sans Arabic", style = MaterialTheme.typography.titleMedium)
                Detail("SIL Open Font License 1.1")
                HorizontalDivider(Modifier.padding(vertical = Ara.gap))
                Text(notices, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.close)) } })
}

internal data class Tool(val name: Int, val icon: ImageVector, val action: () -> Unit)

@Composable
internal fun ToolGroup(title: Int, vararg tools: Tool) {
    AraSectionHeader(stringResource(title))
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns=if(maxWidth.value/LocalDensity.current.fontScale<235) 1 else 2
        Column(verticalArrangement = Arrangement.spacedBy(Ara.gap)) {
            tools.toList().chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(Ara.gap)) {
                    row.forEach { tool ->
                        StudioCard(tool,Modifier.weight(1f).fillMaxHeight())
                    }
                    if(row.size<columns) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun StudioCard(tool:Tool,modifier:Modifier,available:Boolean=true){
    AraGlassSurface(modifier,shape=Ara.card,raised=false) {
        Surface(onClick=tool.action,enabled=available,color=androidx.compose.ui.graphics.Color.Transparent) {
            Row(Modifier.fillMaxWidth().heightIn(min=56.dp).padding(10.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Icon(tool.icon,null,tint=MaterialTheme.colorScheme.primary)
                Text(stringResource(tool.name),style=MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
internal fun ToolsScreen(
    scan: (Int, Boolean) -> Unit,
    importFiles: () -> Unit,
    library: () -> Unit,
    dao: ai.tahadeab.aravision.core.database.LibraryDao? = null,
    chatDao: ai.tahadeab.aravision.core.database.ChatDao? = null,
    openDocument: (String) -> Unit = {},
) {
    var translation by remember { mutableStateOf(false) }
    var qrOpen by remember { mutableStateOf(false) }
    var pageNumOpen by remember { mutableStateOf(false) }
    var diffOpen by remember { mutableStateOf(false) }
    var ragOpen by remember { mutableStateOf(false) }
    var extractOpen by remember { mutableStateOf(false) }
    if(translation) TranslationStudio(dao = dao) { translation=false }
    if(qrOpen) QrStudioDialog { qrOpen=false }
    if(pageNumOpen) PageNumberingDialog { pageNumOpen=false }
    if(diffOpen) DocumentDiffDialog(dao) { diffOpen=false }
    if(ragOpen && dao != null) AiChatStudio(dao = dao, chatDao = chatDao, openDocument = openDocument) { ragOpen=false }
    if(extractOpen) StructuredExtractDialog(dao = dao) { extractOpen=false }
    Page(R.string.studio_title) {
        ToolGroup(R.string.studio_ai,
            Tool(R.string.rag_title, askAiIcon) { if (dao != null) ragOpen = true else library() },
            Tool(R.string.extract_fields_short, receiptIcon) { extractOpen = true },
            Tool(R.string.studio_restore,Icons.Default.Star) { scan(9,true) },
            Tool(R.string.import_edit,photoIcon) { scan(0,true) },
            Tool(R.string.studio_ocr,Icons.Default.Search,library),
            Tool(R.string.studio_translation,Icons.Default.Send) { translation=true })
        SmartWorkflowsSection(dao)
        ToolGroup(R.string.studio_capture,
            Tool(R.string.book, bookIcon) { scan(1,false) },
            Tool(R.string.studio_id, Icons.Default.Person) { scan(5,false) },
            Tool(R.string.receipt, receiptIcon) { scan(2,false) },
            Tool(R.string.studio_board, Icons.Default.Create) { scan(7,false) },
            Tool(R.string.home_scan, scanIcon) { scan(0,false) },
            Tool(R.string.batch, batchIcon) { scan(3,false) },
            Tool(R.string.qr_studio_title, qrIcon) { qrOpen = true })
        val editor=rememberOrganizer()
        val open=rememberPdfPicker()
        val sign=rememberPdfPicker(true)
        ToolGroup(R.string.studio_pdf,
            Tool(R.string.read_pdf,bookIcon,open),
            Tool(R.string.merge_docs,mergeIcon){editor(true)},
            Tool(R.string.organize_docs,Icons.Default.List){editor(false)},
            Tool(R.string.studio_sign,Icons.Default.Edit,sign),
            Tool(R.string.page_numbers_title,pageNumberIcon){ pageNumOpen = true },
            Tool(R.string.diff_title,diffIcon){ diffOpen = true })
        Detail(stringResource(R.string.pdf_instructions))
        ConversionTools(dao)
        ToolGroup(R.string.tools_docs, Tool(R.string.import_files, photoIcon, importFiles), Tool(R.string.open_library,Icons.Default.List,library))
    }
}

@Composable
private fun BenchmarkCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<OnDeviceBenchmark.Report?>(null) }
    var copied by remember { mutableStateOf(false) }
    Section(R.string.bench_title, Icons.Default.Build) {
        Detail(stringResource(R.string.bench_desc))
        if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
        report?.let { r ->
            androidx.compose.foundation.text.selection.SelectionContainer {
                Detail(r.toMarkdown())
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Ara.sm)) {
            Button(enabled = !running, onClick = {
                running = true
                copied = false
                scope.launch {
                    try {
                        report = withContext(Dispatchers.Default) { OnDeviceBenchmark.run(ctx) }
                    } finally {
                        running = false
                    }
                }
            }) { Text(stringResource(R.string.bench_run)) }
            if (report != null) {
                OutlinedButton(onClick = {
                    val md = report?.toMarkdown().orEmpty()
                    androidx.core.content.ContextCompat.getSystemService(ctx, android.content.ClipboardManager::class.java)
                        ?.setPrimaryClip(android.content.ClipData.newPlainText("AraVision Benchmark", md))
                    copied = true
                }) { Text(stringResource(if (copied) R.string.bench_copied else R.string.bench_copy_md)) }
            }
        }
    }
}

@Composable
private fun PackCard() {
    val root=LocalContext.current.filesDir
    val scope=rememberCoroutineScope()
    var bytes by remember { mutableLongStateOf(0L) }
    var task by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var verified by remember { mutableStateOf(false) }
    var failure by remember { mutableIntStateOf(0) }
    LaunchedEffect(task) {
        if(task==null) try {
            bytes=withContext(Dispatchers.IO) { VlmFiles.bytes(root) }
        } catch(e:kotlinx.coroutines.CancellationException) { throw e }
        catch(_:Exception) { failure=R.string.model_invalid }
    }
    fun run(remove:Boolean) {
        failure=0
        verified=false
        task=scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if(remove) VlmFiles.delete(root)
                    else VlmFiles.install(root,requireNotNull(coroutineContext[kotlinx.coroutines.Job])) { bytes=it }
                }
                verified=!remove
            } catch(e:kotlinx.coroutines.CancellationException) { throw e }
            catch(_:java.io.IOException) { failure=R.string.model_network }
            catch(_:Exception) { failure=R.string.model_invalid }
            finally { task=null }
        }
    }
    Section(R.string.vlm_name,Icons.Default.Star) {
        Detail("Q4_K_M · mmproj · LoRA · 1.98 GB")
        Detail(stringResource(R.string.model_pack))
        LinearProgressIndicator(progress={bytes.toFloat()/VlmFiles.total},modifier=Modifier.fillMaxWidth())
        if(failure!=0) Detail(stringResource(failure))
        if(verified) Detail(stringResource(R.string.model_ready))
        if(task!=null) TextButton({task?.cancel()}) { Text(stringResource(R.string.cancel_download)) }
        else {
            if(!verified) OutlinedButton({run(false)}) {
                Text(stringResource(when(bytes) {
                    0L -> R.string.detector_download
                    VlmFiles.total -> R.string.model_check
                    else -> R.string.model_partial
                }))
            }
            if(bytes>0) TextButton({run(true)}) { Text(stringResource(R.string.detector_delete)) }
        }
    }
}
