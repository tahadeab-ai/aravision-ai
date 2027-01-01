package ai.tahadeab.aravision

import ai.tahadeab.aravision.workspaceString as stringResource
import android.content.*
import android.content.res.Configuration
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.*
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ai.tahadeab.aravision.core.database.*
import ai.tahadeab.aravision.feature.scanner.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.catch
import java.util.*
import java.io.File
import java.text.DateFormat

private val Gutter = Ara.margin

@Composable
internal fun Workspace(dao:LibraryDao, organization:OrganizationDao? = null, incoming:Incoming? = null, chatDao:ChatDao? = null){
    val contextForRecovery = LocalContext.current
    LaunchedEffect(dao) {
        withContext(Dispatchers.IO) {
            try { recoverCopies(File(contextForRecovery.filesDir,"scans"),dao) }
            catch(e:CancellationException){ throw e }
            catch(_:Exception){ /* Keep journal for the next open. */ }
        }
    }
    val base=LocalContext.current
    val prefs=remember { base.getSharedPreferences("workspace",Context.MODE_PRIVATE) }
    val settings=remember(prefs) { WorkspaceSettings(prefs) }
    DisposableEffect(settings) {
        settings.observe()
        onDispose { settings.dispose() }
    }
    val language=settings.language
    val theme=settings.theme
    var privateIds by remember { mutableStateOf(prefs.getStringSet("private_ids",emptySet()).orEmpty().toSet()) }
    DisposableEffect(prefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { store, key ->
            if (key == "private_ids" || key == null) {
                privateIds = store.getStringSet("private_ids",emptySet()).orEmpty().toSet()
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    var vault by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var gallery by rememberSaveable { mutableStateOf(false) }
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(opened) {
        opened?.takeUnless { vault || it in privateIds }?.let {
            prefs.edit().putLong("opened-$it", System.currentTimeMillis()).apply()
        }
    }
    val hide=settings.hide || vault || (opened != null && opened in privateIds)
    var previous by rememberSaveable { mutableIntStateOf(0) }
    val host=base as? androidx.fragment.app.FragmentActivity
    val system=LocalConfiguration.current
    DisposableEffect(host) {
        val observer=androidx.lifecycle.LifecycleEventObserver { _,event ->
            if(event==androidx.lifecycle.Lifecycle.Event.ON_STOP && vault) {
                vault=false
                opened=null
                VaultCrypto.wipeDirectory(File(base.cacheDir, "vault_open"))
            }
        }
        host?.lifecycle?.addObserver(observer)
        onDispose { host?.lifecycle?.removeObserver(observer) }
    }
    LaunchedEffect(tab) {
        if(tab!=2 && vault) {
            vault=false
            VaultCrypto.wipeDirectory(File(base.cacheDir, "vault_open"))
        }
    }
    val config=remember(system,language) { Configuration(system).apply {
        val selectedLocale=when(language){
            1->Locale("ar")
            2->Locale.ENGLISH
            else->system.locales.get(0).takeIf { it.language in setOf("ar","en") } ?: Locale.ENGLISH
        }
        setLocale(selectedLocale)
    } }
    val ctx=remember(config,base) {
        // Launcher and Back dispatchers resolve their owners through the Activity context chain.
        android.view.ContextThemeWrapper(base,0).apply { applyOverrideConfiguration(config) }
    }
    val rtl=config.layoutDirection==1
    val dark=theme==2 || (theme==0 && isSystemInDarkTheme())
    val view=LocalView.current
    DisposableEffect(base,hide){
        val window=(base as? android.app.Activity)?.window
        val flag=android.view.WindowManager.LayoutParams.FLAG_SECURE
        if(hide) window?.addFlags(flag)
        onDispose { if(hide) window?.clearFlags(flag) }
    }
    LaunchedEffect(base,view,dark) {
        (base as? android.app.Activity)?.let {
            WindowCompat.getInsetsController(it.window,view).apply {
                isAppearanceLightStatusBars=!dark
                isAppearanceLightNavigationBars=!dark
            }
        }
    }
    val homeScroll=rememberLazyGridState()
    val libraryState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    LaunchedEffect(vault) {
        if (!vault) libraryState.removeState("vault")
    }
    LaunchedEffect(privateIds) { DocumentThumbnails.clear() }
    val search = rememberSaveable { mutableStateOf("") }
    val scan:(Int,Boolean)->Unit={m,g->if(tab!=1){previous=tab;mode=m;gallery=g;tab=1}}
    var citedPage by rememberSaveable { mutableIntStateOf(0) }
    val route = CitationRoute(citedPage, { id, number ->
        if (id !in privateIds && number > 0) {
            vault = false
            tab = 2
            opened = id
            citedPage = number
        }
    }, { citedPage = 0 })
    val back:()->Unit={ citedPage=0; if(opened!=null)opened=null else if(vault) vault=false else tab=if(tab==1)previous else 0 }
    BackHandler(tab!=0 || opened!=null){back()}
    CompositionLocalProvider(LocalCitationRoute provides route, LocalWorkspaceResources provides ctx.resources, LocalContext provides ctx, LocalConfiguration provides config,
        LocalLayoutDirection provides if(rtl)LayoutDirection.Rtl else LayoutDirection.Ltr){
        AraTheme(dark) {
            val importFiles=rememberImport(dao,incoming) { opened=null; tab=2 }
            val wide=config.screenWidthDp>=600 && config.screenHeightDp>=480
            val showNav=tab!=1 && opened==null
            val routes=mapOf(AraDestination.Home to 0, AraDestination.Library to 2,
                AraDestination.Tools to 4, AraDestination.Settings to 3)
            val active=routes.entries.firstOrNull { it.value==tab }?.key ?: AraDestination.Home
            val labels=AraDestination.entries.zip(listOf(R.string.home,R.string.library,R.string.tools,R.string.settings))
                .associate { (item,res)->item to stringResource(res) }
            val label:(AraDestination)->String={ labels.getValue(it) }
            val navigate:(AraDestination)->Unit={ tab=routes.getValue(it) }
            val scope = rememberCoroutineScope()
            var scanPending by remember { mutableStateOf(false) }
            fun acquisitionFailed() {
                scanPending = false
                android.widget.Toast.makeText(ctx, R.string.cv_fail, android.widget.Toast.LENGTH_LONG).show()
            }
            val mlkitLauncher = rememberLauncherForActivityResult(StartIntentSenderForResult()) { res ->
                scanPending = false
                if (res.resultCode == android.app.Activity.RESULT_OK) {
                    val pages = runCatching { res.data?.let { GmsDocumentScanningResult.fromActivityResultIntent(it)?.pages } }
                        .getOrNull().orEmpty()
                    if (pages.isEmpty()) acquisitionFailed()
                    else {
                        scanPending = true
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    persistScan(ctx, dao, pages.map { it.imageUri })
                                }
                                tab = 2
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                acquisitionFailed()
                            } finally { scanPending = false }
                        }
                    }
                } else if (res.resultCode != android.app.Activity.RESULT_CANCELED) acquisitionFailed()
            }
            val startScan: () -> Unit = start@{
                if (scanPending) return@start
                if (useLocalScanner(settings.scannerEngine, settings.mode, settings.auto) || host == null) {
                    scan(settings.mode, false)
                } else {
                    scanPending = true
                    fun fallback() {
                        scanPending = false
                        if (!host.isFinishing && !host.isDestroyed) scan(settings.mode, false)
                    }
                    try {
                        MlKitProScanner.buildIntentSender(
                            activity = host,
                            onReady = { sender ->
                                if (!host.isFinishing && !host.isDestroyed) {
                                    try { mlkitLauncher.launch(IntentSenderRequest.Builder(sender).build()) }
                                    catch (_: Exception) { fallback() }
                                }
                            },
                            onError = { fallback() },
                        )
                    } catch (_: Exception) { fallback() }
                }
            }
            val scanLabel=stringResource(R.string.scan)
            Scaffold(containerColor=Color.Transparent,contentColor=MaterialTheme.colorScheme.onBackground,bottomBar={
                if(showNav && !wide) AraFloatingNavigation(active,label,scanLabel,startScan,navigate)
            }){ padding ->
                Row(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()){
                    if(showNav && wide) AraNavigationRail(active,label,scanLabel,startScan,navigate)
                    Box(Modifier.weight(1f).fillMaxHeight()){
                    when {
                        tab==1->Column {
                            ScannerEntry(dao,settings.auto,mode,gallery,{
                                settings.language=if(rtl)2 else 1
                            },back,glass={ content ->
                                // CameraX owns a separate SurfaceView. Blurring the app mesh
                                // here would obscure the preview with an unrelated background.
                                AraGlassSurface(shape=Ara.panel,raised=false,content=content)
                            }){tab=2}
                        }
                        tab==3->SettingsScreen(settings) { organization?.let { BackupControls(dao,it,prefs) } }
                        tab==4->ToolsScreen(scan,importFiles, { tab=2 }, dao = dao, chatDao = chatDao, openDocument = { opened = it; tab = 2 })
                        else->DocumentRoute(dao,organization,tab,opened,back,privateIds,vault && tab==2,chatDao) { catalog,docs,loading,dbError,retry ->
                            if(tab==0) Dashboard(importFiles,catalog,dao,docs,loading,dbError,retry,hide,prefs,
                                homeScroll,search,startScan,scan,{tab=4},{tab=2},{opened=it},{tab=3})
                            else libraryState.SaveableStateProvider(if (vault) "vault" else "library") {
                                Shelf(importFiles,organization,catalog,dao,docs,hide,prefs,loading,dbError,retry,
                                    vault,{ ids ->
                                        if(vault && ids.isEmpty()) {
                                            vault=false
                                            scope.launch(Dispatchers.IO) { VaultCrypto.wipeDirectory(File(ctx.cacheDir, "vault_open")) }
                                        }
                                        else if(host!=null) authenticateVault(host,ctx) {
                                            if(tab==2 && opened==null) {
                                                if(ids.isEmpty()) vault=true
                                                else {
                                                    val movingToVault = !vault
                                                    scope.launch {
                                                        try {
                                                            moveVaultDocuments(ctx, dao, ids.toSet(), movingToVault)
                                                        } catch (cancel: kotlinx.coroutines.CancellationException) {
                                                            throw cancel
                                                        } catch (_: Exception) {
                                                            android.widget.Toast.makeText(ctx,R.string.cv_fail,android.widget.Toast.LENGTH_LONG).show()
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }, chatDao = chatDao) { opened=it }
                            }
                        }
                    }
                    }
                }
            }
        }
    }
}

@Composable
private fun DocumentRoute(dao:LibraryDao,organization:OrganizationDao?,tab:Int,opened:String?,back:()->Unit,privateIds:Set<String>,vault:Boolean,chatDao:ChatDao?=null,
    content:@Composable (Catalog,List<DocumentEntity>,Boolean,Boolean,()->Unit)->Unit){
    var retry by remember { mutableIntStateOf(0) }
    var dbError by remember(dao,retry) { mutableStateOf(false) }
    val rows by key(dao,retry) {
        remember { dao.recent().catch { dbError=true; emit(emptyList()) } }
            .collectAsStateWithLifecycle(initialValue=null as List<DocumentEntity>?)
    }
    val docs=rows.orEmpty().filter { (it.id in privateIds)==vault }
    val catalog by key(organization,retry) {
        remember { catalogFlow(organization).catch { dbError=true } }
            .collectAsStateWithLifecycle(Catalog())
    }
    val selected=docs.find { it.id==opened }
    when {
        dbError && (tab==2 || opened!=null)->AraErrorState(stringResource(R.string.error_db),
            stringResource(R.string.home_retry)){retry++}
        selected!=null->Viewer(dao,selected,back,chatDao)
        opened!=null && rows==null->AraLoadingState(stringResource(R.string.loading))
        opened!=null->LaunchedEffect(opened){ back() }
        else->content(catalog,docs,rows==null,dbError){ retry++ }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun Shelf(importFiles:()->Unit,organization:OrganizationDao?,catalog:Catalog,dao:LibraryDao,docs:List<DocumentEntity>,hide:Boolean,
    prefs:SharedPreferences,loading:Boolean,failed:Boolean,retry:()->Unit,vault:Boolean,changeVault:(Set<String>)->Unit,chatDao:ChatDao?=null,open:(String)->Unit){
    var query by rememberSaveable { mutableStateOf("") }
    var folders by rememberSaveable { mutableStateOf(false) }
    var showFilters by rememberSaveable { mutableStateOf(false) }
    var showNewFolder by remember { mutableStateOf(false) }
    var changedDays by rememberSaveable { mutableIntStateOf(0) }
    var sizeBand by rememberSaveable { mutableIntStateOf(0) }
    var byOpened by rememberSaveable { mutableStateOf(false) }
    var onlyStars by rememberSaveable { mutableStateOf(false) }
    var order by rememberSaveable { mutableStateOf(LibraryOrder.DATE) }
    var format by rememberSaveable { mutableStateOf<String?>(null) }
    var smartCollection by rememberSaveable { mutableStateOf("all") }
    var labelTarget by remember { mutableStateOf<DocumentEntity?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var pageError by remember(attempt) { mutableStateOf(false) }
    val previews by key(dao,attempt) {
        remember { dao.previews().catch { pageError=true; emit(emptyList()) } }
            .collectAsStateWithLifecycle(initialValue=null as List<DocumentPreview>?)
    }
    val covers = remember(previews) { previews.orEmpty().associateBy { it.documentId } }
    val scope=rememberCoroutineScope()
    val ctx=LocalContext.current
    var grid by remember { mutableStateOf(prefs.getBoolean("grid",false)) }

    var folder by rememberSaveable{mutableIntStateOf(0)}
    var selection by remember { mutableStateOf(emptySet<String>()) }
    var selecting by remember { mutableStateOf(false) }
    var copying by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var askOpen by remember { mutableStateOf(false) }
    var ledgerOpen by remember { mutableStateOf(false) }
    if (askOpen) AiChatStudio(dao = dao, chatDao = chatDao, openDocument = open) { askOpen = false }
    if (ledgerOpen) ReceiptLedgerDialog(dao, selectedIds = selection) { ledgerOpen = false; selection = emptySet(); selecting = false }
    labelTarget?.let { targetDoc ->
        val labelOptions = listOf(
            "receipt" to R.string.sc_receipts,
            "id-passport" to R.string.sc_ids,
            "contract" to R.string.sc_contracts,
            "invoice" to R.string.sc_invoices,
            "academic" to R.string.sc_academic,
            "medical" to R.string.sc_medical,
        )
        AlertDialog(
            onDismissRequest = { labelTarget = null },
            title = { Text(stringResource(R.string.sc_pick_label)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    labelOptions.forEach { (tag, res) ->
                        TextButton(onClick = {
                            scope.launch(Dispatchers.IO) {
                                runCatching { dao.addLabels(listOf(Label(targetDoc.id, tag))) }
                            }
                            labelTarget = null
                        }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(res))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { labelTarget = null }) { Text(stringResource(R.string.close)) } },
        )
    }
    val locations=remember(docs) {
        docs.groupBy { when { it.trashed -> 2; it.archived -> 1; else -> 0 } }
    }
    var branch by rememberSaveable { mutableStateOf("") }
    val prefix = query.trim().removePrefix("^").trim()
    val indexed by key(organization,query,attempt) {
        remember {
            if (organization != null && prefix.isNotEmpty() && query.trim().startsWith("^"))
                organization.prefixes(globPrefix(prefix),globPrefix(prefix.lowercase()))
                    .catch { pageError=true; emit(emptyList()) }
            else kotlinx.coroutines.flow.flowOf<List<String>?>(null)
        }.collectAsStateWithLifecycle(null)
    }
    val current=remember(locations,folder,branch,catalog,query,indexed) {
        val hits=indexed?.toSet()
        locations[folder].orEmpty().filter {
            (folder!=0 || branch.isEmpty() || catalog.location[it.id]==branch) &&
                (hits==null || it.id in hits)
        }
    }
    val ids = remember(current, covers) { current.map { it.id }.filter { it in covers } }
    val info by key(dao, attempt, ids, previews) {
        produceState<Map<String, LibraryInfo>>(emptyMap()) {
            try {
                for (batch in ids.chunked(64)) {
                    val next = withContext(Dispatchers.IO) {
                        inspectPages(dao.pagePaths(batch).groupBy { it.documentId })
                    }
                    value = value + next
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { pageError = true }
        }
    }
    val types=remember(current,info){ current.flatMap { info[it.id]?.formats.orEmpty() }.toSortedSet() }
    // OCR is fetched for one document at a time, only in an explicit smart collection.
    val inferred by key(dao, attempt, ids, smartCollection, catalog.tags) {
        produceState<Set<String>>(emptySet()) {
            if (smartCollection != "all" && smartCollection != "expiring") {
                try {
                    dao.previews().collect {
                        value = withContext(Dispatchers.Default) {
                            ids.filterTo(mutableSetOf()) { id ->
                                smartCollection !in catalog.tags[id].orEmpty() &&
                                    dao.ocrLines(id).joinToString("\n").let { text ->
                                        text.isNotBlank() && smartCollection in
                                            ai.tahadeab.aravision.core.common.DocumentIntelligence.analyze(text).tags
                                    }
                            }
                        }
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { pageError = true }
            }
        }
    }
    val collectionFiltered=remember(current,smartCollection,catalog,inferred) {
        if(smartCollection=="all") current
        else if(smartCollection=="expiring") {
            val now=System.currentTimeMillis()
            current.filter { ai.tahadeab.aravision.core.common.DocumentIntelligence.isExpiringWithin(it.expiryEpochMs,60L,now) }
        } else current.filter { smartCollection in catalog.tags[it.id].orEmpty() || it.id in inferred }
    }
    val ocrMatches by key(dao, query, attempt) {
        remember {
            if (query.isBlank() || query.trim().startsWith("^")) kotlinx.coroutines.flow.flowOf(emptyList<String>())
            else dao.findText(query).catch { pageError = true; emit(emptyList()) }
        }.collectAsStateWithLifecycle(emptyList())
    }
    val eligibleDocs = remember(collectionFiltered, info, format, order, onlyStars, catalog, indexed,
        ocrMatches, changedDays, sizeBand, byOpened) {
        val since = System.currentTimeMillis() - changedDays * 86_400_000L
        val candidates = collectionFiltered.filter { doc ->
            val bytes = info[doc.id]?.bytes
            (!onlyStars || doc.favorite) && (changedDays == 0 || doc.updatedAt >= since) &&
                when (sizeBand) {
                    1 -> bytes != null && bytes < 1_048_576L
                    2 -> bytes != null && bytes > 10_485_760L
                    else -> true
                }
        }
        libraryResults(candidates, info, "", format, order, catalog.tags)
    }
    val shown = remember(eligibleDocs, info, query, format, order, catalog, indexed, ocrMatches, byOpened) {
        val result = libraryResults(eligibleDocs, info, if (indexed != null) "" else query,
            format, order, catalog.tags, ocrMatches.toSet())
        if (byOpened) result.sortedByDescending { prefs.getLong("opened-${it.id}", 0L) } else result
    }
    fun finishSelection(){ selection=emptySet(); selecting=false }
    val messages = remember { SnackbarHostState() }
    val moved = stringResource(R.string.v2_moved)
    val undo = stringResource(R.string.v2_undo_move)
    fun move(destination:Int){
        val from = folder
        val targets = selection.toList()
        copying = true
        scope.launch {
            try {
                dao.moveDocuments(targets, destination)
                finishSelection()
                scope.launch {
                    messages.currentSnackbarData?.dismiss()
                    if (messages.showSnackbar(moved, undo, duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                        try { dao.moveDocuments(targets, from) }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { Toast.makeText(ctx, R.string.unavailable, Toast.LENGTH_LONG).show() }
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { Toast.makeText(ctx,R.string.unavailable,Toast.LENGTH_LONG).show() }
            finally { copying = false }
        }
    }
    fun favorite(doc: DocumentEntity, enabled: Boolean) {
        scope.launch {
            try { dao.setFavorite(doc.id, enabled) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { Toast.makeText(ctx,R.string.unavailable,Toast.LENGTH_LONG).show() }
        }
    }
    suspend fun selectedPages(targets: List<DocumentEntity>) =
        targets.associate { it.id to dao.pages(it.id) }
    val inset = Ara.margin
    val columns=if(grid && LocalDensity.current.fontScale<1.5f) GridCells.Adaptive(148.dp) else GridCells.Fixed(1)
    val locale=LocalConfiguration.current.locales[0]
    val dateFormat=remember(locale){ DateFormat.getDateInstance(DateFormat.MEDIUM,locale) }
    BackHandler(selecting || folder!=0 || branch.isNotEmpty()) {
        if(selecting) finishSelection()
        else if(folder!=0) { folder=0; format=null }
        else { branch=catalog.byId[branch]?.parent.orEmpty(); format=null }
    }
    if(confirm) AlertDialog(onDismissRequest={confirm=false},
        title={Text(stringResource(R.string.confirm_trash,selection.size))},
        confirmButton={TextButton(modifier=Modifier.testTag("confirm-trash"),onClick={confirm=false;move(2)}) {
            Text(stringResource(R.string.trash_docs))
        }},
        dismissButton={TextButton(onClick={confirm=false}) { Text(stringResource(R.string.close)) }})
    var previewDocId by rememberSaveable { mutableStateOf<String?>(null) }
    val expanded = LocalConfiguration.current.screenWidthDp >= 840
    val hasFilters = format != null || smartCollection != "all" || changedDays != 0 || sizeBand != 0
    if (showFilters) {
        LibraryFilters(smartCollection, types.toList(), format, changedDays, sizeBand,
            close = { showFilters = false },
            apply = { collection, type, days, band ->
                smartCollection = collection
                format = type
                changedDays = days
                sizeBand = band
                showFilters = false
                finishSelection()
            })
    }
    Box(Modifier.fillMaxSize()) {
    Row(Modifier.fillMaxSize()) {
    LazyVerticalGrid(columns,if(expanded) Modifier.weight(0.46f).fillMaxHeight() else Modifier.fillMaxSize(),contentPadding=PaddingValues(horizontal=inset,vertical=Ara.sm),
        horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        item(span={GridItemSpan(maxLineSpan)}) {
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(Ara.sm)) {
                LibraryToolbar(
                    title = when (folder) {
                        1 -> R.string.archive_docs
                        2 -> R.string.trash_docs
                        else -> if (vault) R.string.vault_title else R.string.library
                    }, count = shown.size, grid = grid,
                    toggleGrid = { grid = !grid; prefs.edit().putBoolean("grid", grid).apply() },
                    order = if (byOpened) null else order,
                    sort = { selected -> byOpened = selected == null; if (selected != null) order = selected },
                    newFolder = if (organization != null && folder == 0) ({
                        folders = true; onlyStars = false; showNewFolder = true; finishSelection()
                    }) else null,
                    importFiles = importFiles, select = { selecting = !selecting; selection = emptySet() },
                    location = { folder = it; folders = false; branch = ""; format = null; onlyStars = false; finishSelection() },
                    vault = vault, toggleVault = { changeVault(emptySet()) }, ask = { askOpen = true }
                )
                if (!selecting) {
                    AraSearchField(query, stringResource(R.string.v2_search_hint),
                        fieldModifier = Modifier.testTag("library-search")) { query = it; finishSelection() }
                    if (query.isNotEmpty() && organization != null)
                        Text(stringResource(R.string.org_search), style = MaterialTheme.typography.bodySmall)
                    LibraryTabs(if (onlyStars) 1 else if (folders) 2 else 0, organization != null,
                        activeFilter = hasFilters, filter = { showFilters = true }) { index ->
                        folder = 0; onlyStars = index == 1; folders = index == 2
                        branch = ""; finishSelection()
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.count, selection.size), Modifier.weight(1f))
                        TextButton(onClick = { finishSelection() }) { Text(stringResource(R.string.close)) }
                    }
                }
                if (folder == 0 && organization != null && (folders || selection.isNotEmpty())) {
                    FolderControls(organization, catalog, branch, selection, copying,
                        { branch = it; format = null; query = ""; finishSelection() }, { finishSelection() },
                        showNewFolder, { showNewFolder = false })
                }
                if(selection.isNotEmpty()) FlowRow(Modifier.fillMaxWidth()){
                    TextButton(enabled=!copying,onClick={changeVault(selection.toSet());finishSelection()}) {
                        Text(stringResource(if(vault) R.string.vault_out else R.string.vault_in))
                    }
                    TextButton(enabled=!copying,onClick={ ledgerOpen = true }) {
                        Text(stringResource(R.string.ledger_export_csv))
                    }
                    if(folder!=2) TextButton(enabled=!copying && selection.size<=20,onClick={
                        val targets=docs.filter { it.id in selection }
                        copying=true
                        scope.launch {
                            try { shareDocuments(ctx,targets,selectedPages(targets)); finishSelection() }
                            catch(e:CancellationException){ throw e }
                            catch(_:Exception){ Toast.makeText(ctx,R.string.unavailable,Toast.LENGTH_LONG).show() }
                            catch(_:OutOfMemoryError){ Toast.makeText(ctx,R.string.unavailable,Toast.LENGTH_LONG).show() }
                            finally { copying=false }
                        }
                    }) { Text(stringResource(R.string.share_pdfs)) }
                    if(folder!=0) TextButton(enabled=!copying,onClick={move(0);branch=""}){Text(stringResource(R.string.restore_docs))}
                    if(folder==0) TextButton(enabled=!copying,onClick={move(1)}){Text(stringResource(R.string.move_docs))}
                    if(folder!=2) TextButton(enabled=!copying,onClick={confirm=true}){Text(stringResource(R.string.trash_docs))}
                    TextButton(enabled=!copying,onClick={
                        val targets=docs.filter { it.id in selection }
                        copying=true
                        scope.launch {
                            try {
                                withContext(NonCancellable+Dispatchers.IO){ copyDocuments(ctx,dao,targets,selectedPages(targets)) }
                                finishSelection()
                            } catch(_:Exception){Toast.makeText(ctx,R.string.unavailable,Toast.LENGTH_LONG).show()}
                            finally {copying=false}
                        }
                    }){Text(stringResource(R.string.duplicate_docs))}
                }
            }
        }
        if(failed || pageError || loading || previews==null || shown.isEmpty()) {
            item(span={GridItemSpan(maxLineSpan)}) {
                when {
                    failed || pageError -> AraErrorState(stringResource(R.string.error_db),
                        stringResource(R.string.home_retry)){ attempt++;retry() }
                    loading || previews==null -> AraLoadingState(stringResource(R.string.loading))
                    docs.isEmpty() -> AraEmptyState(stringResource(R.string.empty),stringResource(R.string.home_hint))
                    else -> Column {
                        Text(stringResource(R.string.nothing))
                        if (!vault && folder == 0 && !selecting && !query.trim().startsWith("^")) {
                            RelatedDocumentSearch(dao, query.trim(), eligibleDocs, open)
                        }
                    }
                }
            }
        } else items(shown,key={it.id}) { doc ->
            val details=info[doc.id]
            val metadata=listOfNotNull(
                catalog.summary(doc.id),
                covers[doc.id]?.let { stringResource(R.string.v2_page_total, it.pageCount) },
                details?.formats?.joinToString("/")?.takeIf { it.isNotEmpty() },
                details?.bytes?.let { android.text.format.Formatter.formatShortFileSize(ctx,it) },
                dateFormat.format(Date(doc.updatedAt))
            ).joinToString(" · ")
            val cover=covers[doc.id]?.coverPath
            AraDocumentCard(doc.title,metadata,grid=grid,selected=doc.id in selection,
                onLongClick = { selecting = true; selection = selection + doc.id }, thumbnail={
                if(hide) Icon(Icons.Default.Lock,null)
                else if(cover!=null) Picture(cover,if(grid)384 else 160)
                else Icon(Icons.Default.List,null)
            },action={
                if(selecting) Checkbox(doc.id in selection,null)
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { labelTarget = doc }) {
                        Icon(Icons.Default.Edit, stringResource(R.string.sc_pick_label), tint = MaterialTheme.colorScheme.outline)
                    }
                    IconToggleButton(doc.favorite,{on->
                        favorite(doc,on)
                    }) {Icon(Icons.Default.Star,stringResource(R.string.starred),
                        tint=if(doc.favorite)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)}
                }
            }) {
                if(!selecting) {
                    if (expanded) previewDocId = doc.id else open(doc.id)
                }
                else selection=if(doc.id in selection) selection-doc.id else selection+doc.id
            }
        }
    }
        if (expanded) {
            VerticalDivider(Modifier.fillMaxHeight())
            Box(Modifier.weight(0.60f).fillMaxHeight().padding(8.dp)) {
                val previewDoc = shown.find { it.id == previewDocId } ?: shown.firstOrNull()
                if (previewDoc != null) {
                    Viewer(dao, previewDoc, back = { previewDocId = null }, chatDao = chatDao)
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.tablet_preview_hint), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
        SnackbarHost(messages, Modifier.align(Alignment.BottomCenter))
    }
}

private val backupLock=kotlinx.coroutines.sync.Mutex()

@Composable
private fun BackupControls(dao:LibraryDao,org:OrganizationDao,prefs:SharedPreferences){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var selection by remember { mutableStateOf<android.net.Uri?>(null) }
    var preview by remember { mutableStateOf<Preview?>(null) }
    var settings by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var bytes by remember { mutableLongStateOf(0L) }
    var result by remember { mutableIntStateOf(0) }
    fun clear(){
        password=""
        selection=null
        preview=null
        settings=false
    }
    fun runBackup(uri:android.net.Uri?,importing:Boolean,approved:Preview?=null){
        if(uri==null || !backupLock.tryLock()) return
        result=0
        bytes=0
        val pass=password.toCharArray()
        val replace=settings
        job=scope.launch(start=CoroutineStart.UNDISPATCHED){
            try {
                val root=File(ctx.filesDir,"scans")
                val resolver=ctx.contentResolver
                val owner=currentCoroutineContext()
                val progress:(Long)->Unit={ n -> owner.ensureActive(); bytes=n }
                val info=withContext(Dispatchers.IO){
                    require(uri.scheme=="content" && !uri.authority.isNullOrBlank())
                    require(uri.authority?.substringAfterLast('@') != ctx.packageName+".files")
                    if(importing) requireNotNull(resolver.openInputStream(uri)).buffered().use {
                        importBackup(dao,org,prefs,root,it,pass,approved,replace,progress)
                    } else {
                        requireNotNull(resolver.openOutputStream(uri,"wt")).buffered().use {
                            exportBackup(dao,org,prefs,root,File(ctx.noBackupFilesDir,"drafts"),
                                ctx.getString(R.string.backup_draft),it,pass,progress)
                        }
                        null
                    }
                }
                if(info!=null && approved==null){
                    selection=uri
                    preview=info
                } else result=R.string.backup_success
            } catch(e:CancellationException){ result=R.string.backup_cancelled }
            catch(e:UnsupportedBackup){ result=R.string.backup_version }
            catch(e:javax.crypto.BadPaddingException){ result=R.string.backup_password_error }
            catch(e:SettingsFailure){ result=R.string.backup_partial }
            catch(e:Exception){ result=R.string.backup_failed }
            finally {
                pass.fill('\u0000')
                if(result!=0) clear()
                job=null
                backupLock.unlock()
            }
        }
    }
    val export=rememberLauncherForActivityResult(CreateDocument("application/octet-stream")){runBackup(it,false)}
    val restore=rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()){runBackup(it,true)}
    Text(stringResource(R.string.backup_privacy))
    val info=preview
    if(job!=null){
        LinearProgressIndicator()
        Text(stringResource(R.string.backup_progress,bytes.coerceAtLeast(0)/1024))
        TextButton(enabled=bytes>=0,onClick={job?.cancel()}){ Text(stringResource(R.string.backup_cancel)) }
    } else if(info!=null){
        val summary: BackupPreview = info.toBackupPreview()
        val formattedDate = remember(summary.createdAtMs) {
            if (summary.createdAtMs > 0L) DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(summary.createdAtMs))
            else "—"
        }
        Text(stringResource(R.string.backup_preview,summary.documentCount,summary.pageCount,summary.folderCount,info.conflicts))
        Text(stringResource(R.string.backup_created_at, formattedDate), style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment=Alignment.CenterVertically){
            Checkbox(settings,{settings=it})
            Text(stringResource(R.string.backup_settings))
        }
        Button({runBackup(selection,true,info)}){ Text(stringResource(R.string.backup_confirm)) }
        TextButton({clear()}){ Text(stringResource(R.string.backup_cancel)) }
    } else {
        OutlinedTextField(password,{if(it.length<=256) password=it},singleLine=true,
            visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation(),
            keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(
                keyboardType=androidx.compose.ui.text.input.KeyboardType.Password),
            label={Text(stringResource(R.string.backup_password))})
        Button(enabled=password.length>=12,onClick={runCatching { export.launch("AraVision.avb") }
            .onFailure { result=R.string.backup_failed }}){ Text(stringResource(R.string.backup_export)) }
        OutlinedButton(enabled=password.length>=12,onClick={runCatching { restore.launch(arrayOf("*/*")) }
            .onFailure { result=R.string.backup_failed }}){ Text(stringResource(R.string.backup_import)) }
    }
    if(result!=0) Text(stringResource(result))
}

// Android dialogs install their own LocalContext. Keep the selected app locale
// across that boundary without changing the Activity or the system locale.
internal class CitationRoute(val page: Int, val open: (String, Int) -> Unit, val consumed: () -> Unit)
internal val LocalCitationRoute = compositionLocalOf<CitationRoute?> { null }

private val LocalWorkspaceResources = staticCompositionLocalOf<android.content.res.Resources?> { null }

@Composable
internal fun workspaceString(@androidx.annotation.StringRes id: Int, vararg args: Any): String {
    val resources = LocalWorkspaceResources.current ?: LocalContext.current.resources
    return if (args.isEmpty()) resources.getString(id) else resources.getString(id, *args)
}

internal fun authenticateVault(host:androidx.fragment.app.FragmentActivity,ctx:Context,success:()->Unit) {
    val prompt=androidx.biometric.BiometricPrompt(host,androidx.core.content.ContextCompat.getMainExecutor(host),
        object:androidx.biometric.BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result:androidx.biometric.BiometricPrompt.AuthenticationResult) {
                if(!host.isFinishing && !host.isDestroyed) success()
            }
            override fun onAuthenticationError(errorCode:Int,errString:CharSequence) {
                android.widget.Toast.makeText(ctx,errString,android.widget.Toast.LENGTH_LONG).show()
            }
        })
    prompt.authenticate(androidx.biometric.BiometricPrompt.PromptInfo.Builder()
        .setTitle(ctx.getString(R.string.vault_title))
        .setSubtitle(ctx.getString(R.string.vault_note))
        .setAllowedAuthenticators(androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK or
            androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL).build())
}
