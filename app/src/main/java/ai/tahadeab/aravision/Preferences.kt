package ai.tahadeab.aravision

import ai.tahadeab.aravision.workspaceString as stringResource
import android.content.SharedPreferences
import ai.tahadeab.aravision.core.inference.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import ai.tahadeab.aravision.core.opencv.TextModels
import ai.tahadeab.aravision.core.inference.TranslationModels
import java.io.File
import kotlinx.coroutines.job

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
        get() = number("scanner_engine", 2).takeIf { it in 0..2 } ?: 2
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
    FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Ara.xs)) {
        labels.forEachIndexed { position, label ->
            val chip = Modifier.heightIn(min = Ara.target)
            val target = if (title == R.string.language && position == 0) chip.testTag("language-system") else chip
            val selected = position == index
            val c = MaterialTheme.colorScheme
            Surface(target.selectable(selected, role = Role.RadioButton, onClick = { choose(position) }),
                shape = Ara.field, color = if (selected) c.primaryContainer else c.surface,
                contentColor = if (selected) c.onPrimaryContainer else c.onSurfaceVariant) {
                Box(Modifier.padding(horizontal = Ara.gap, vertical = Ara.xs), contentAlignment = Alignment.Center) {
                    Text(label, style = MaterialTheme.typography.labelMedium)
                }
            }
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
private fun ModelDetails(revision: String, format: String) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }) {
        Text(stringResource(if (expanded) R.string.close else R.string.v2_advanced))
    }
    if (expanded) Detail(stringResource(R.string.models_details, revision, format))
}

@Composable
private fun DetectorCard(wifiOnly: Boolean, refresh: Int) {
    val context = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    val root = LocalContext.current.filesDir
    val scope = rememberCoroutineScope()
    var transfer by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val progress by DetectorModels.progress.collectAsState()
    val version by DetectorModels.version.collectAsState()
    var status by remember { mutableStateOf<DetectorModels.Status?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var stored by remember { mutableLongStateOf(0L) }
    LaunchedEffect(version, busy, refresh) {
        if (!busy) try {
            val snapshot = withContext(Dispatchers.IO) { DetectorModels.status(root) to DetectorModels.storedBytes(root) }
            status = snapshot.first
            stored = snapshot.second
        } catch(e:kotlinx.coroutines.CancellationException) { throw e }
        catch(_:Exception) { failed=true;status=DetectorModels.Status(false,false) }
    }
    Section(R.string.detector_title, scanIcon) {
        Detail(stringResource(R.string.models_detector_purpose))
        if (!busy && status != null) Detail(stringResource(R.string.models_sizes,
            android.text.format.Formatter.formatFileSize(context, stored),
            android.text.format.Formatter.formatFileSize(context, DetectorModels.totalBytes)))
        ModelDetails(DetectorModels.revision, "YOLO11n-seg · NCNN")
        when(val phase = progress) {
            is DownloadState.Downloading -> {
                LinearProgressIndicator(progress={ phase.percent/100f },modifier=Modifier.fillMaxWidth())
                Detail(stringResource(R.string.models_sizes,
                    android.text.format.Formatter.formatFileSize(context, phase.downloadedBytes),
                    android.text.format.Formatter.formatFileSize(context, phase.totalBytes)))
                TextButton(onClick={ transfer?.cancel() }) { Text(stringResource(R.string.cancel_download)) }
            }
            DownloadState.Verifying -> Detail(stringResource(R.string.model_verifying))
            is DownloadState.Error -> Detail(when(phase.reason) {
                "network" -> stringResource(R.string.model_network)
                "verification" -> stringResource(R.string.detector_error)
                else -> stringResource(R.string.detector_error)
            })
            else -> Unit
        }
        val current = status
        if (current != null) {
            Detail(stringResource(if (current.active) R.string.detector_active else R.string.detector_cv))
            if (progress !is DownloadState.Error && failed) Detail(stringResource(R.string.detector_error))
            else if (current.present && !current.active) Detail(stringResource(R.string.models_detector_unavailable))
            fun changeDetector() {
                if (!current.present && !networkAllowed(context, wifiOnly)) return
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
            }
            if (confirm) ConfirmRemoval(stringResource(R.string.detector_title), { confirm = false }) {
                confirm = false
                changeDetector()
            }
            OutlinedButton(enabled = !busy, onClick = {
                if (current.present) confirm = true else changeDetector()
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
    var section by rememberSaveable { mutableIntStateOf(0) }
    BackHandler(section != 0) { section = 0 }
    val sections = listOf(
        R.string.scanner_preferences to scanIcon, R.string.v2_models to askAiIcon,
        R.string.storage_backup to batchIcon, R.string.security_title to Icons.Default.Lock,
        R.string.about to Icons.Default.Refresh, R.string.v2_advanced to Icons.Default.Build,
        R.string.project_title to Icons.Default.Info
    )
    key(section) {
        Page(R.string.settings) {
            if (section == 0) {
                Section(R.string.app_preferences, Icons.Default.Settings) {
                    Options(R.string.appearance, listOf(R.string.system, R.string.light, R.string.dark).map { stringResource(it) },
                        state.theme) { state.theme = it }
                    HorizontalDivider()
                    Options(R.string.language, listOf(R.string.system, R.string.language_ar, R.string.language_en).map { stringResource(it) },
                        state.language) { state.language = it }
                }
                Surface(shape = Ara.card) {
                    Column {
                        sections.forEachIndexed { index, (title, icon) ->
                            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Row(Modifier.fillMaxWidth().heightIn(min = Ara.scan).clickable(role = Role.Button) { section = title }
                                .padding(horizontal = Ara.margin, vertical = Ara.sm),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Ara.gap)) {
                                Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
                                Text(stringResource(title), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                            }
                        }
                    }
                }
            } else {
                TextButton({ section = 0 }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                    Spacer(Modifier.width(Ara.sm))
                    Text(stringResource(R.string.v2_back))
                }
                when (section) {
                    R.string.scanner_preferences -> Section(R.string.scanner_preferences, scanIcon) {
                        Options(
                            R.string.scanner_engine_title,
                            listOf(R.string.v2_recommended, R.string.v2_manual, R.string.v2_automatic).map { stringResource(it) },
                            state.scannerEngine.coerceIn(0, 2)
                        ) { state.scannerEngine = it }
                        Detail(stringResource(R.string.v2_local_hint))
                        HorizontalDivider()
                        Toggle(R.string.automatic, R.string.auto_desc, state.auto) { state.auto = it }
                        Options(R.string.default_mode, listOf(R.string.auto_mode, R.string.book, R.string.receipt, R.string.batch)
                            .map { stringResource(it) }, state.mode) { state.mode = it }
                        val labels = remember(locale) {
                            val format = NumberFormat.getPercentInstance(locale)
                            qualities.map { format.format(it / 100.0) }
                        }
                        Options(R.string.quality, labels, qualities.indexOf(state.quality)) { state.quality = qualities[it] }
                    }
                    R.string.v2_models -> {
                        ModelReadiness()
                    }
                    R.string.v2_advanced -> {
                        Section(R.string.scanner_engine_title, scanIcon) {
                            Detail(stringResource(R.string.scanner_engine_mlkit))
                            Detail(stringResource(R.string.scanner_engine_standalone))
                        }
                        BenchmarkCard()
                    }
                    R.string.security_title -> Section(R.string.security_title, Icons.Default.Lock) {
                        Toggle(R.string.protect, R.string.protect_desc, state.hide) { state.hide = it }
                        Detail(stringResource(R.string.security_detail))
                    }
                    R.string.storage_backup -> Section(R.string.storage_backup, batchIcon) {
                        for ((label, dir) in listOf(R.string.storage_usage to ctx.filesDir, R.string.cache_usage to ctx.cacheDir)) {
                            val bytes by produceState<Long?>(null, dir) {
                                value = withContext(Dispatchers.IO) { dir.walkTopDown().filter { it.isFile }.sumOf { it.length() } }
                            }
                            Detail(stringResource(label) + " · " + (bytes?.let { android.text.format.Formatter.formatFileSize(ctx, it) } ?: "…"))
                        }
                        HorizontalDivider()
                        val installed by produceState<Long?>(null, ctx) {
                            value = withContext(Dispatchers.IO) { runCatching { VlmFiles.bytes(ctx.filesDir) }.getOrNull() }
                        }
                        installed?.let {
                            Detail(stringResource(R.string.v2_storage_models) + " · " + android.text.format.Formatter.formatFileSize(ctx, it))
                        }
                        TextButton(onClick = {
                            DocumentThumbnails.clear()
                            android.widget.Toast.makeText(ctx, R.string.v2_cleared, android.widget.Toast.LENGTH_SHORT).show()
                        }) { Text(stringResource(R.string.v2_thumbnails)) }
                        backup()
                    }
                    R.string.about -> Section(R.string.about, Icons.Default.Refresh) { Updates() }
                    R.string.project_title -> Section(R.string.project_title, Icons.Default.Info) {
                        Detail(stringResource(R.string.project_summary))
                        Detail(stringResource(R.string.v2_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE))
                        Licenses()
                    }
                    else -> Unit
                }
            }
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

private class ToolShelf(private val prefs: SharedPreferences) {
    var favorites by mutableStateOf(prefs.getStringSet("favorites", emptySet()).orEmpty().toSet())
    var recent by mutableStateOf(prefs.getString("recent", "").orEmpty().split(",").filter { it.isNotEmpty() })
    fun toggle(key: String) {
        favorites = if (key in favorites) favorites - key else favorites + key
        prefs.edit().putStringSet("favorites", favorites).apply()
    }
    fun record(key: String) {
        recent = (listOf(key) + (recent - key)).take(6)
        prefs.edit().putString("recent", recent.joinToString(",")).apply()
    }
}

private class ToolView(val shelf: ToolShelf, val filter: Int, val query: String) {
    val groups = mutableStateMapOf<Int, Int>()
}

private val LocalToolView = staticCompositionLocalOf<ToolView?> { null }

private fun toolLabel(name: Int): Int = when (name) {
    R.string.wf_invoice_csv -> R.string.v2_invoice
    R.string.wf_exam_pdf -> R.string.v2_exam
    R.string.wf_contract_docx -> R.string.v2_contract
    R.string.wf_id_vault -> R.string.v2_secure
    R.string.rag_title -> R.string.v2_ask
    R.string.import_edit -> R.string.v2_enhance
    else -> name
}

@Composable
internal fun ToolGroup(title: Int, vararg tools: Tool) {
    val view = LocalToolView.current
    val resources = LocalContext.current.resources
    val category = stringResource(title)
    val filtered = tools.map { tool -> tool to resources.getResourceEntryName(tool.name) }.filter { (tool, key) ->
        view == null || ((view.filter != 1 || key in view.shelf.recent) &&
            (view.filter != 2 || key in view.shelf.favorites) &&
            (category.contains(view.query, true) || resources.getString(toolLabel(tool.name)).contains(view.query, true)
                || resources.getString(tool.name).contains(view.query, true)))
    }.let { entries -> if (view?.filter == 1) entries.sortedBy { view.shelf.recent.indexOf(it.second) } else entries }
    if (view != null) SideEffect { view.groups[title] = filtered.size }
    if (filtered.isEmpty()) return
    AraSectionHeader(category)
    if (title == R.string.studio_pdf) Detail(stringResource(R.string.pdf_instructions))
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth.value / LocalDensity.current.fontScale >= 500) 2 else 1
        Surface(shape = Ara.card) {
            Column {
                filtered.chunked(columns).forEachIndexed { index, row ->
                    if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max)) {
                        row.forEach { (tool, key) ->
                            Row(Modifier.weight(1f).fillMaxHeight().heightIn(min = Ara.scan),
                                verticalAlignment = Alignment.CenterVertically) {
                                Row(Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Button) {
                                    view?.shelf?.record(key)
                                    tool.action()
                                }.padding(horizontal = Ara.gap, vertical = Ara.sm),
                                    horizontalArrangement = Arrangement.spacedBy(Ara.gap),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Icon(tool.icon, null, tint = MaterialTheme.colorScheme.primary)
                                    Column {
                                        Text(stringResource(toolLabel(tool.name)), style = MaterialTheme.typography.labelLarge)
                                        if (tool.name == R.string.rag_title || tool.name == R.string.studio_translation)
                                            Detail(stringResource(if (tool.name == R.string.rag_title)
                                                R.string.v2_offline_pack else R.string.v2_download_translation))
                                    }
                                }
                                if (view != null) {
                                    val saved = key in view.shelf.favorites
                                    IconToggleButton(saved, { view.shelf.toggle(key) },
                                        modifier = Modifier.testTag("favorite-$key")) {
                                        Icon(Icons.Default.Star, stringResource(if (saved) R.string.v2_unfavorite_action
                                            else R.string.v2_favorite_action),
                                            tint = if (saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                                    }
                                }
                            }
                        }
                        if (row.size < columns) Spacer(Modifier.weight(1f))
                    }
                }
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
    val host = LocalContext.current.applicationContext
    val shelf = remember(host) { ToolShelf(host.getSharedPreferences("tool_shelf", 0)) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val view = remember(shelf, filter, query) { ToolView(shelf, filter, query.trim()) }
    Page(R.string.studio_title) {
        AraSearchField(query, stringResource(R.string.v2_search_tools), fieldModifier = Modifier.testTag("tools-search")) { query = it }
        AraSegmentedControl(listOf(R.string.v2_tool_all, R.string.v2_recent_tools, R.string.starred)
            .map { stringResource(it) }, filter) { filter = it }
        CompositionLocalProvider(LocalToolView provides view) {
            ToolGroup(R.string.v2_studio,
                Tool(R.string.rag_title, askAiIcon) { if (dao != null) ragOpen = true else library() },
                Tool(R.string.extract_fields_short, receiptIcon) { extractOpen = true },

                Tool(R.string.studio_ocr,Icons.Default.Search,library),
                Tool(R.string.studio_translation,translateIcon) { translation=true })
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
            ConversionTools(dao)
            ToolGroup(R.string.v2_image_tools,
                Tool(R.string.studio_restore, Icons.Default.Star) { scan(9,true) },
                Tool(R.string.import_edit,photoIcon) { scan(0,true) })
            SmartWorkflowsSection(dao)
            ToolGroup(R.string.tools_docs, Tool(R.string.import_files, photoIcon, importFiles), Tool(R.string.open_library,Icons.Default.List,library))
        }
        if (view.groups.isNotEmpty() && view.groups.values.all { it == 0 }) {
            AraEmptyState(stringResource(R.string.v2_empty_tools), stringResource(when (filter) {
                1 -> R.string.v2_recent_hint
                2 -> R.string.v2_quick_hint
                else -> R.string.v2_search_tools
            }))
        }
    }
}

@Composable
private fun BenchmarkCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<OnDeviceBenchmark.Report?>(null) }
    var copied by remember { mutableStateOf(false) }
    var task by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var failed by remember { mutableStateOf(false) }
    fun runTest(uri: android.net.Uri?) {
        if (running) return
        failed = false
        running = true
        report = null
        copied = false
        task = scope.launch {
            try {
                report = withContext(Dispatchers.Default) { OnDeviceBenchmark.run(ctx, uri) }
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (_: Exception) { failed = true }
            catch (_: LinkageError) { failed = true }
            finally { running = false }
        }
    }
    val selectFixture = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runTest(uri)
    }
    Section(R.string.bench_title, Icons.Default.Build) {
        Detail(stringResource(R.string.bench_desc))
        if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
        report?.let { r ->
            androidx.compose.foundation.text.selection.SelectionContainer {
                Detail(r.toMarkdown())
            }
        }
        if (failed) Detail(stringResource(R.string.cv_fail))
        Column(verticalArrangement = Arrangement.spacedBy(Ara.sm)) {
            if (running) {
                TextButton(onClick = { task?.cancel() }) { Text(stringResource(R.string.pdf_cancel)) }
            } else {
                Button(onClick = { runTest(null) }) { Text(stringResource(R.string.bench_run)) }
                OutlinedButton(onClick = {
                    runCatching { selectFixture.launch(arrayOf("image/*")) }.onFailure { failed = true }
                }) { Text(stringResource(R.string.bench_fixture)) }
            }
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
private fun MiniPackCard(wifiOnly: Boolean, refresh: Int, onChanged: () -> Unit) {
    val context = LocalContext.current
    val root = remember(context) { MiniFiles.root(context.noBackupFilesDir) }
    val scope = rememberCoroutineScope()
    var bytes by remember { mutableLongStateOf(0L) }
    var verified by remember { mutableStateOf(false) }
    var task by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var checking by remember { mutableStateOf(true) }
    var removing by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var message by remember { mutableIntStateOf(0) }
    LaunchedEffect(task, refresh) {
        if (task != null) return@LaunchedEffect
        checking = true
        try {
            val state = withContext(Dispatchers.IO) { MiniFiles.bytes(root) to MiniFiles.verified(root) }
            bytes = state.first
            verified = state.second
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (_: Exception) { verified = false; message = R.string.models_unknown }
        finally { checking = false }
    }
    fun transfer(remove: Boolean) {
        if (task != null || checking || (!remove && !networkAllowed(context, wifiOnly))) return
        message = 0
        removing = remove
        verified = false
        task = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (remove) MiniFiles.delete(root)
                    else MiniFiles.install(root, coroutineContext.job) { bytes = it }
                }
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                message = R.string.models_paused
                throw cancel
            } catch (_: java.io.IOException) {
                message = if (remove) R.string.models_remove_failed else R.string.model_network
            } catch (_: Exception) {
                message = if (remove) R.string.models_remove_failed else R.string.model_invalid
            } finally {
                checking = true
                task = null
                onChanged()
            }
        }
    }
    Section(R.string.mini_name, Icons.Default.Search) {
        Detail(stringResource(R.string.mini_purpose))
        ModelDetails(MiniFiles.revision.take(8), "INT8 · ONNX · Apache 2.0")
        Detail(stringResource(R.string.models_sizes,
            android.text.format.Formatter.formatFileSize(context, bytes),
            android.text.format.Formatter.formatFileSize(context, MiniFiles.total)))
        if (message != 0) Detail(stringResource(message))
        if (task != null) {
            if (removing) LinearProgressIndicator(Modifier.fillMaxWidth())
            else {
                LinearProgressIndicator(progress = { (bytes.toFloat() / MiniFiles.total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth())
                TextButton({ task?.cancel() }) { Text(stringResource(R.string.models_pause)) }
            }
        } else if (checking) Detail(stringResource(R.string.models_checking))
        else {
            Detail(stringResource(when {
                verified -> R.string.model_ready
                bytes > 0 -> R.string.models_partial
                else -> R.string.models_missing
            }))
            if (!verified) OutlinedButton({ transfer(false) }) {
                Text(stringResource(if (bytes in 1L until MiniFiles.total) R.string.model_partial else R.string.detector_download))
            }
            if (bytes > 0) TextButton({ confirm = true }) { Text(stringResource(R.string.detector_delete)) }
            if (confirm) ConfirmRemoval(stringResource(R.string.mini_name), { confirm = false }) {
                confirm = false
                transfer(true)
            }
        }
    }
}

@Composable
private fun PackCard(wifiOnly: Boolean, refresh: Int) {
    val context = LocalContext.current
    val executable = remember { File(context.applicationInfo.nativeLibraryDir, "libllama_mtmd.so").canExecute() }
    var confirm by remember { mutableStateOf(false) }
    val root=LocalContext.current.filesDir
    val scope=rememberCoroutineScope()
    var bytes by remember { mutableLongStateOf(0L) }
    var task by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var verified by remember { mutableStateOf(false) }
    var failure by remember { mutableIntStateOf(0) }
    var checking by remember { mutableStateOf(true) }
    var downloading by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    LaunchedEffect(task, refresh) {
        if(task==null) try {
            checking = true
            bytes=withContext(Dispatchers.IO) { VlmFiles.bytes(root) }
            verified=withContext(Dispatchers.IO) { VlmFiles.isVerifiedInstalled(root) }
        } catch(e:kotlinx.coroutines.CancellationException) { throw e }
        catch(_:Exception) { verified=false; failure=R.string.models_unknown }
        finally { checking = false }
    }
    fun run(remove:Boolean) {
        val verifyOnly = !remove && bytes == VlmFiles.total && failure != R.string.model_invalid
        if (!remove && !verifyOnly && !networkAllowed(context, wifiOnly)) return
        verifying = verifyOnly
        downloading = !remove && !verifyOnly
        paused = false
        failure=0
        verified=false
        task=scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if(remove) VlmFiles.delete(root)
                    else if (verifyOnly) {
                        check(VlmFiles.verify(root, coroutineContext.job))
                    } else VlmFiles.install(root,requireNotNull(coroutineContext[kotlinx.coroutines.Job])) { bytes=it }
                }
                verified=!remove
            } catch(e:kotlinx.coroutines.CancellationException) {
                paused = downloading
                throw e
            }
            catch(_:java.io.IOException) {
                failure = when {
                    remove -> R.string.models_remove_failed
                    verifyOnly -> R.string.model_invalid
                    else -> R.string.model_network
                }
            }
            catch(_:Exception) { failure=R.string.model_invalid }
            finally { task=null }
        }
    }
    Section(R.string.vlm_name,Icons.Default.Star) {
        Detail(stringResource(R.string.models_vision_purpose))
        ModelDetails(VlmFiles.revision, "Q4_K_M · mmproj · LoRA")
        Detail(stringResource(R.string.models_sizes, android.text.format.Formatter.formatFileSize(context,bytes),
            android.text.format.Formatter.formatFileSize(context,VlmFiles.total)))
        if (!executable) Detail(stringResource(R.string.models_incompatible))
        if(failure!=0) Detail(stringResource(failure))
        if (task != null) {
            if (downloading) {
                LinearProgressIndicator(progress = { (bytes.toFloat() / VlmFiles.total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth())
                TextButton({ task?.cancel() }) { Text(stringResource(R.string.models_pause)) }
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                if (verifying) {
                    Detail(stringResource(R.string.model_verifying))
                    TextButton({ task?.cancel() }) { Text(stringResource(R.string.pdf_cancel)) }
                }
            }
        } else if (checking) Detail(stringResource(R.string.models_checking))
        else {
            Detail(stringResource(when {
                verified && executable -> R.string.models_ready
                verified -> R.string.model_ready
                paused && bytes > 0 -> R.string.models_paused
                bytes > 0 -> R.string.models_partial
                else -> R.string.models_missing
            }))
            if (confirm) ConfirmRemoval(stringResource(R.string.vlm_name), { confirm=false }) {
                confirm=false
                run(true)
            }
            if (executable) OutlinedButton({run(false)}) {
                Text(stringResource(when(bytes) {
                    0L -> R.string.detector_download
                    VlmFiles.total -> if (failure == R.string.model_invalid) R.string.detector_download else R.string.model_check
                    else -> R.string.model_partial
                }))
            }
            if(bytes>0) TextButton({confirm=true}) { Text(stringResource(R.string.detector_delete)) }
        }
    }
}

private fun networkAllowed(ctx: android.content.Context, wifiOnly: Boolean): Boolean {
    if (!wifiOnly) return true
    val manager = ctx.getSystemService(android.net.ConnectivityManager::class.java)
    val wifi = manager?.getNetworkCapabilities(manager.activeNetwork)
        ?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true
    if (!wifi) android.widget.Toast.makeText(ctx, R.string.models_needs_wifi, android.widget.Toast.LENGTH_LONG).show()
    return wifi
}

@Composable
private fun ConfirmRemoval(name: String, dismiss: () -> Unit, remove: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(stringResource(R.string.models_remove, name)) },
        text = { Text(stringResource(R.string.models_remove_hint)) },
        confirmButton = { TextButton(remove) { Text(stringResource(R.string.detector_delete)) } },
        dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.pdf_cancel)) } })
}

@Composable
private fun ModelReadiness() {
    val displayLocale = LocalConfiguration.current.locales[0]
    val ctx = LocalContext.current
    val prefs = remember(ctx) { ctx.getSharedPreferences("workspace", 0) }
    var wifi by remember { mutableStateOf(prefs.getBoolean("model_wifi", true)) }
    val root = remember(ctx) { File(ctx.noBackupFilesDir, "ocr") }
    val scope = rememberCoroutineScope()
    var task by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var status by remember { mutableStateOf<TextModels.Status?>(null) }
    var readerReady by remember { mutableStateOf<Boolean?>(null) }
    var readerPresent by remember { mutableStateOf(false) }
    var readerBytes by remember { mutableLongStateOf(0L) }
    var installed by remember { mutableStateOf<Set<String>?>(null) }
    var remove by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableIntStateOf(0) }
    var refresh by remember { mutableIntStateOf(0) }
    var free by remember { mutableLongStateOf(0L) }
    fun size(bytes: Long) = android.text.format.Formatter.formatFileSize(ctx, bytes)
    LaunchedEffect(task,refresh) {
        if (task == null) {
            free = withContext(Dispatchers.IO) { ctx.filesDir.usableSpace }
            status = withContext(Dispatchers.IO) { runCatching { TextModels.status(root) }.getOrNull() }
            val reader = withContext(Dispatchers.IO) {
                runCatching { SpatialFiles.present(root) to SpatialFiles.verified(root) }.getOrNull()
            }
            readerReady = reader?.second
            readerPresent = reader?.first == true
            installed = try { TranslationModels.installed() }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { null }
        }
    }
    fun perform(code: String, deleting: Boolean) {
        if (!deleting && !networkAllowed(ctx,wifi)) return
        message = 0
        readerBytes = 0L
        task = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (code == "ocr") {
                        if (deleting) TextModels.delete(root) else TextModels.prepare(root, coroutineContext.job)
                    } else if (code == "spatial") {
                        if (deleting) SpatialFiles.delete(root)
                        else {
                            val dictionary = ctx.assets.open("arabic.txt").use { it.readBytes() }
                            SpatialFiles.install(root, dictionary, coroutineContext.job) { readerBytes = it }
                        }
                    } else if (deleting) TranslationModels.delete(code) else TranslationModels.download(code,wifi)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                message = R.string.models_cancelled
                throw e
            } catch (_: Exception) {
                message = if (deleting) R.string.models_remove_failed else R.string.model_network
            } finally { task = null }
        }
    }
    Section(R.string.models_overview, scanIcon) {
        Detail(stringResource(R.string.models_local))
        Detail(stringResource(R.string.models_fallback))
        Detail(stringResource(R.string.models_chat))
        Detail(stringResource(R.string.models_update))
        Detail(stringResource(R.string.models_space,size(free)))
        Toggle(R.string.models_wifi,R.string.models_wifi_hint,wifi) {
            wifi = it
            prefs.edit().putBoolean("model_wifi",it).apply()
        }
        if (message != 0) Detail(stringResource(message))
        if (task != null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton({ task?.cancel() }) { Text(stringResource(R.string.cancel_download)) }
        } else TextButton({ refresh++ }) { Text(stringResource(R.string.models_refresh)) }
    }
    DetectorCard(wifi, refresh)
    Section(R.string.models_ocr, scanIcon) {
        Detail(stringResource(R.string.models_ocr_purpose))
        ModelDetails(TextModels.revision, "Apache 2.0")
        val state = status
        if (state != null) {
            Detail(stringResource(R.string.models_sizes,size(state.storedBytes),size(TextModels.totalBytes)))
            if (state.verified) Detail(stringResource(R.string.models_ready))
            else {
                Detail(stringResource(if (state.storedBytes > 0) R.string.models_partial else R.string.models_missing))
                OutlinedButton({ perform("ocr",false) }, enabled=task==null) { Text(stringResource(R.string.detector_download)) }
            }
            if (state.storedBytes>0) TextButton({ remove="ocr" },enabled=task==null) { Text(stringResource(R.string.detector_delete)) }
        } else Detail(stringResource(R.string.models_unknown))
    }
    Section(R.string.spatial_name, scanIcon) {
        Detail(stringResource(R.string.spatial_purpose))
        ModelDetails(SpatialFiles.revision.take(8), "PP-OCRv5 · ONNX")
        if (readerReady == true) {
            Detail(stringResource(if (status?.verified == true) R.string.models_ready else R.string.spatial_base))
        } else {
            if (readerPresent) Detail(stringResource(R.string.models_verify_failed))
            OutlinedButton({ perform("spatial",false) }, enabled = task == null && readerReady != null,
                modifier = Modifier.testTag("spatial-download")) {
                Text(stringResource(R.string.models_required, size(SpatialFiles.total)))
            }
            if (task != null && readerBytes > 0) {
                LinearProgressIndicator(progress = { readerBytes.toFloat() / SpatialFiles.total },
                    modifier = Modifier.fillMaxWidth())
            }
        }
        if (readerPresent) TextButton({ remove = "spatial" }, enabled = task == null,
            modifier = Modifier.testTag("spatial-remove")) { Text(stringResource(R.string.detector_delete)) }
    }
    PackCard(wifi, refresh)
    MiniPackCard(wifi, refresh) { refresh++ }
    Section(R.string.models_translation, Icons.Default.Star) {
        Detail(stringResource(R.string.models_translation_hint))
        Detail(stringResource(R.string.models_check_translation))
        val packs = installed
        if (packs == null) Detail(stringResource(R.string.models_unknown))
        else for (code in TranslationModels.codes) {
            val label = java.util.Locale.forLanguageTag(code).getDisplayLanguage(displayLocale)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(if (code in packs) stringResource(R.string.models_available, label) else label, Modifier.weight(1f))
                TextButton({ if (code in packs) remove=code else perform(code,false) }, enabled=task==null) {
                    Text(stringResource(if (code in packs) R.string.detector_delete else R.string.detector_download))
                }
            }
        }
    }
    remove?.let { code ->
        val name = if (code=="ocr") stringResource(R.string.models_ocr)
            else if (code=="spatial") stringResource(R.string.spatial_name)
            else java.util.Locale.forLanguageTag(code).getDisplayLanguage(displayLocale)
        ConfirmRemoval(name, { remove=null }) { remove=null; perform(code,true) }
    }
}
