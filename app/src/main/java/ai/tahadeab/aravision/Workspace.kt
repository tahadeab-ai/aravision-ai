package ai.tahadeab.aravision

import android.content.*
import android.content.res.Configuration
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ai.tahadeab.aravision.core.database.*
import ai.tahadeab.aravision.feature.scanner.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.catch
import java.util.*
import java.io.File
import java.text.DateFormat

private val Sheet = Ara.panel
private val Gutter = Ara.margin
private val Target = Ara.target

@Composable
fun Workspace(dao:LibraryDao){
    val base=LocalContext.current
    val prefs=remember { base.getSharedPreferences("workspace",Context.MODE_PRIVATE) }
    var theme by remember { mutableIntStateOf(prefs.getInt("theme",0)) }
    var language by remember { mutableIntStateOf(prefs.getInt("language",0)) }
    var auto by remember { mutableStateOf(prefs.getBoolean("auto",false)) }
    var hide by remember { mutableStateOf(prefs.getBoolean("hide",false)) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var gallery by rememberSaveable { mutableStateOf(false) }
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    var previous by rememberSaveable { mutableIntStateOf(0) }
    val system=LocalConfiguration.current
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
    var retry by remember { mutableIntStateOf(0) }
    var dbError by remember(dao,retry) { mutableStateOf(false) }
    val rows by key(dao,retry) {
        remember { dao.recent().catch { dbError=true; emit(emptyList()) } }
            .collectAsStateWithLifecycle(initialValue=null as List<DocumentEntity>?)
    }
    val docs=rows.orEmpty()
    val homeScroll=rememberLazyGridState()
    var search by rememberSaveable { mutableStateOf("") }
    val selected=docs.find { it.id==opened }
    val scan:(Int,Boolean)->Unit={m,g->if(tab!=1){previous=tab;mode=m;gallery=g;tab=1}}
    val back:()->Unit={ if(opened!=null)opened=null else tab=if(tab==1)previous else 0 }
    BackHandler(tab!=0 || opened!=null){back()}
    CompositionLocalProvider(LocalContext provides ctx, LocalConfiguration provides config,
        LocalLayoutDirection provides if(rtl)LayoutDirection.Rtl else LayoutDirection.Ltr){
        AraTheme(dark) {
            val wide=config.screenWidthDp>=600 && config.screenHeightDp>=480
            val showNav=tab!=1 && selected==null
            val routes=mapOf(AraDestination.Home to 0, AraDestination.Library to 2,
                AraDestination.Tools to 4, AraDestination.Settings to 3)
            val active=routes.entries.firstOrNull { it.value==tab }?.key ?: AraDestination.Home
            val labels=AraDestination.entries.zip(listOf(R.string.home,R.string.library,R.string.tools,R.string.settings))
                .associate { (item,res)->item to stringResource(res) }
            val label:(AraDestination)->String={ labels.getValue(it) }
            val navigate:(AraDestination)->Unit={ tab=routes.getValue(it) }
            val startScan:()->Unit={ scan(prefs.getInt("mode",0),false) }
            val scanLabel=stringResource(R.string.scan)
            Scaffold(bottomBar={
                if(showNav && !wide) AraFloatingNavigation(active,label,scanLabel,startScan,navigate)
            }){ padding ->
                Row(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()){
                    if(showNav && wide) AraNavigationRail(active,label,scanLabel,startScan,navigate)
                    Box(Modifier.weight(1f).fillMaxHeight()){
                    when {
                        dbError && tab==2->AraErrorState(stringResource(R.string.error_db),
                            stringResource(R.string.home_retry)){retry++}
                        selected!=null->Viewer(dao,selected,back)
                        tab==1->Column {
                            ScannerEntry(dao,auto,mode,gallery,{
                                language=if(rtl)2 else 1
                                prefs.edit().putInt("language",language).apply()
                            },back,glass={ content ->
                                AraGlassSurface(raised=false,content=content)
                            }){tab=2}
                        }
                        tab==3->Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                            verticalArrangement=Arrangement.spacedBy(Gutter)){
                            Panel {
                                Options(R.string.appearance,listOf(R.string.system,R.string.light,R.string.dark).map {stringResource(it)},theme){
                                    theme=it;prefs.edit().putInt("theme",it).apply()
                                }
                                HorizontalDivider()
                                Options(R.string.language,listOf(stringResource(R.string.system),stringResource(R.string.language_ar),stringResource(R.string.language_en)),language){
                                    language=it;prefs.edit().putInt("language",it).apply()
                                }
                            }
                            Panel {
                                Toggle(R.string.automatic,R.string.auto_desc,auto){auto=it;prefs.edit().putBoolean("auto",it).apply()}
                                HorizontalDivider()
                                Toggle(R.string.protect,R.string.protect_desc,hide){hide=it;prefs.edit().putBoolean("hide",it).apply()}
                            }
                            Panel {
                                BackupControls(dao,prefs) {
                                    theme=it.theme; language=it.language; auto=it.auto; hide=it.hide
                                }
                            }
                            Panel {
                                var defaultMode by remember(prefs.getInt("mode",0)) { mutableIntStateOf(prefs.getInt("mode",0)) }
                                var quality by remember(prefs.getInt("quality",95)) { mutableIntStateOf(prefs.getInt("quality",95)) }
                                Options(R.string.default_mode,listOf(R.string.automatic,R.string.book,R.string.receipt,R.string.batch).map { stringResource(it) },defaultMode){
                                    defaultMode=it;prefs.edit().putInt("mode",it).apply()
                                }
                                val qualities=listOf(75,85,95)
                                val percentages=remember(config){
                                    val formatter=java.text.NumberFormat.getPercentInstance(config.locales[0])
                                    qualities.map { formatter.format(it/100.0) }
                                }
                                Options(R.string.quality,percentages,qualities.indexOf(quality)){
                                    quality=listOf(75,85,95)[it];prefs.edit().putInt("quality",quality).apply()
                                }
                                for((label,dir) in listOf(R.string.storage_usage to ctx.filesDir,R.string.cache_usage to ctx.cacheDir)){
                                    val bytes by produceState<Long?>(null,dir){
                                        value=withContext(Dispatchers.IO){dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }}
                                    }
                                    Text(stringResource(label)+" · "+(bytes?.let { android.text.format.Formatter.formatFileSize(ctx,it) }?:"…"))
                                }
                            }
                            Panel { Updates() }
                        }
                        tab==4->Column(Modifier.verticalScroll(rememberScrollState()).padding(Gutter)){
                            Heading(stringResource(R.string.tools))
                            listOf(R.string.import_photos,R.string.book,R.string.batch).forEachIndexed { i,label->
                                OutlinedButton(onClick={scan(listOf(0,1,3)[i],i==0)},modifier=Modifier.fillMaxWidth()){
                                    ToolGlyph(i)
                                    Text(stringResource(label),Modifier.padding(start=8.dp))
                                }
                            }
                        }
                        tab==0->Dashboard(dao,docs,rows==null,dbError,{retry++},hide,prefs,
                            homeScroll,search,{search=it},startScan,scan,{tab=4},{tab=2},{opened=it})
                        else->Shelf(dao,docs,hide,prefs,rows==null,dbError,{retry++}) { opened=it }
                    }
                    }
                }
            }
        }
    }
}

@Composable private fun Heading(text:String)=Text(text,style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
@Composable private fun Panel(content:@Composable ColumnScope.()->Unit){
    Surface(shape=Sheet,modifier=Modifier.fillMaxWidth()){
        Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(14.dp),content=content)
    }
}
@Composable private fun Toggle(name:Int,desc:Int,enabled:Boolean,change:(Boolean)->Unit){
    Row(verticalAlignment=Alignment.CenterVertically){
        Column(Modifier.weight(1f).padding(end=10.dp)){
            Text(stringResource(name),fontWeight=FontWeight.SemiBold)
            Text(stringResource(desc),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(enabled,change)
    }
}
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun Options(title:Int,labels:List<String>,index:Int,choose:(Int)->Unit){
    Text(stringResource(title),fontWeight=FontWeight.SemiBold)
    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        labels.forEachIndexed { position,label ->
            val chip=Modifier.heightIn(min=Target)
            FilterChip(position==index,{choose(position)},{Text(label)},
                modifier=if(title==R.string.language && position==0) chip.testTag("language-system") else chip)
        }
    }
}

@Composable private fun Shelf(dao:LibraryDao,docs:List<DocumentEntity>,hide:Boolean,
    prefs:SharedPreferences,loading:Boolean,failed:Boolean,retry:()->Unit,open:(String)->Unit){
    var query by rememberSaveable { mutableStateOf("") }
    var stars by remember { mutableStateOf(prefs.getStringSet("stars",emptySet()).orEmpty().toSet()) }
    var onlyStars by rememberSaveable { mutableStateOf(false) }
    var order by rememberSaveable { mutableStateOf(LibraryOrder.DATE) }
    var format by rememberSaveable { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var pageError by remember(attempt) { mutableStateOf(false) }
    val pages by key(dao,attempt) {
        remember { dao.allPages().catch { pageError=true; emit(emptyList()) } }
            .collectAsStateWithLifecycle(initialValue=null as List<PageEntity>?)
    }
    val groups=remember(pages){pages.orEmpty().groupBy { it.documentId }}
    val scope=rememberCoroutineScope()
    val ctx=LocalContext.current
    var grid by remember { mutableStateOf(prefs.getBoolean("grid",false)) }

    var folder by rememberSaveable{mutableIntStateOf(0)}
    var trash by remember { mutableStateOf(prefs.getStringSet("trash",emptySet()).orEmpty().toSet()) }
    var archived by remember { mutableStateOf(prefs.getStringSet("archived",emptySet()).orEmpty().toSet()) }
    var selection by remember { mutableStateOf(emptySet<String>()) }
    var selecting by remember { mutableStateOf(false) }
    var copying by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val info by produceState<Map<String,LibraryInfo>>(emptyMap(),groups,attempt) {
        try { value=withContext(Dispatchers.IO) { inspectPages(groups) } }
        catch(e:CancellationException){ throw e }
        catch(_:Exception){ pageError=true }
    }
    val locations=remember(docs,trash,archived) {
        docs.groupBy { when(it.id) { in trash->2; in archived->1; else->0 } }
    }
    val current=locations[folder].orEmpty()
    val types=remember(current,info){ current.flatMap { info[it.id]?.formats.orEmpty() }.toSortedSet() }
    val shown=remember(current,info,query,format,order,stars,onlyStars) {
        libraryResults(if(onlyStars) current.filter { it.id in stars } else current,
            info,query,format,order)
    }
    fun finishSelection(){ selection=emptySet(); selecting=false }
    fun move(destination:Int){
        trash=if(destination==2)trash+selection else trash-selection
        if(destination!=2) archived=if(destination==1) archived+selection else archived-selection
        prefs.edit().putStringSet("trash",trash).putStringSet("archived",archived).apply()
        finishSelection()
    }
    val inset=if(LocalConfiguration.current.screenWidthDp>=840) 80.dp else 18.dp
    val columns=if(grid && LocalDensity.current.fontScale<1.5f) GridCells.Adaptive(148.dp) else GridCells.Fixed(1)
    val locale=LocalConfiguration.current.locales[0]
    val dateFormat=remember(locale){ DateFormat.getDateInstance(DateFormat.MEDIUM,locale) }
    BackHandler(selecting || folder!=0) {
        if(selecting) finishSelection() else { folder=0; format=null }
    }
    if(confirm) AlertDialog(onDismissRequest={confirm=false},
        title={Text(stringResource(R.string.confirm_trash,selection.size))},
        confirmButton={TextButton(modifier=Modifier.testTag("confirm-trash"),onClick={confirm=false;move(2)}) {
            Text(stringResource(R.string.trash_docs))
        }},
        dismissButton={TextButton(onClick={confirm=false}) { Text(stringResource(R.string.close)) }})
    LazyVerticalGrid(columns,Modifier.fillMaxSize(),contentPadding=PaddingValues(horizontal=inset,vertical=18.dp),
        horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        item(span={GridItemSpan(maxLineSpan)}) {
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(Ara.sm)) {
                Text(stringResource(R.string.library),Modifier.testTag("library-title"),
                    style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
                Text(stringResource(R.string.count,shown.size),Modifier.testTag("library-count"),
                    color=MaterialTheme.colorScheme.primary)
                val filters=remember { androidx.compose.ui.focus.FocusRequester() }
                AraSearchField(query,stringResource(R.string.find),fieldModifier=Modifier.testTag("library-search"),
                    onSearch={filters.requestFocus()}) {
                    query=it; finishSelection()
                }
                Row(Modifier.fillMaxWidth().testTag("library-filters").horizontalScroll(rememberScrollState()),
                    horizontalArrangement=Arrangement.spacedBy(Ara.sm)) {
                    AraFilterChip(stringResource(R.string.select_docs),selecting,modifier=Modifier.focusRequester(filters)){ selecting=!selecting;selection=emptySet() }
                    AraFilterChip(stringResource(if(grid)R.string.list_view else R.string.grid_view),false){
                        grid=!grid;prefs.edit().putBoolean("grid",grid).apply()
                    }
                    AraFilterChip(stringResource(R.string.starred),onlyStars){ onlyStars=!onlyStars;finishSelection() }
                    types.forEach { type ->
                        AraFilterChip(type,format==type){ format=if(format==type)null else type;finishSelection() }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(Ara.sm)){
                    for((i,label) in listOf(1 to R.string.archive_docs,2 to R.string.trash_docs)) {
                        AraFolderCard(stringResource(label),stringResource(R.string.count,locations[i].orEmpty().size),
                            if(i==1) Icons.Default.List else Icons.Default.Delete,Modifier.width(158.dp),
                            selected=folder==i) {
                            folder=if(folder==i)0 else i;format=null;finishSelection()
                        }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(Ara.sm)){
                    for((mode,label) in listOf(LibraryOrder.DATE to R.string.sort_new,
                        LibraryOrder.NAME to R.string.sort_az,LibraryOrder.SIZE to R.string.sort_size)){
                        AraFilterChip(stringResource(label),order==mode){order=mode}
                    }
                }
                if(selection.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState())){
                    Text(selection.size.toString())
                    if(folder!=0) TextButton(enabled=!copying,onClick={move(0)}){Text(stringResource(R.string.restore_docs))}
                    if(folder==0) TextButton(enabled=!copying,onClick={move(1)}){Text(stringResource(R.string.move_docs))}
                    if(folder!=2) TextButton(enabled=!copying,onClick={confirm=true}){Text(stringResource(R.string.trash_docs))}
                    TextButton(enabled=!copying,onClick={
                        val targets=docs.filter { it.id in selection }
                        copying=true
                        scope.launch {
                            try {
                                withContext(NonCancellable+Dispatchers.IO){ copyDocuments(ctx,dao,targets,groups) }
                                finishSelection()
                            } catch(_:Exception){Toast.makeText(ctx,R.string.unavailable,Toast.LENGTH_LONG).show()}
                            finally {copying=false}
                        }
                    }){Text(stringResource(R.string.duplicate_docs))}
                }
            }
        }
        if(failed || pageError || loading || pages==null || shown.isEmpty()) {
            item(span={GridItemSpan(maxLineSpan)}) {
                when {
                    failed || pageError -> AraErrorState(stringResource(R.string.error_db),
                        stringResource(R.string.home_retry)){ attempt++;retry() }
                    loading || pages==null -> AraLoadingState(stringResource(R.string.loading))
                    docs.isEmpty() -> AraEmptyState(stringResource(R.string.empty),stringResource(R.string.home_hint))
                    else -> Text(stringResource(R.string.nothing))
                }
            }
        } else items(shown,key={it.id}) { doc ->
            val details=info[doc.id]
            val metadata=listOfNotNull(
                details?.formats?.joinToString("/")?.takeIf { it.isNotEmpty() },
                details?.bytes?.let { android.text.format.Formatter.formatShortFileSize(ctx,it) },
                dateFormat.format(Date(doc.updatedAt))
            ).joinToString(" · ")
            val cover=groups[doc.id]?.firstOrNull()?.let { it.processedPath?:it.originalPath }
            AraDocumentCard(doc.title,metadata,grid=grid,selected=doc.id in selection,thumbnail={
                if(hide) Icon(Icons.Default.Lock,null)
                else if(cover!=null) Picture(cover,if(grid)384 else 160)
                else Icon(Icons.Default.List,null)
            },action={
                if(selecting) Checkbox(doc.id in selection,null)
                else IconToggleButton(doc.id in stars,{on->
                    stars=if(on)stars+doc.id else stars-doc.id
                    prefs.edit().putStringSet("stars",stars).apply()
                }) {Icon(Icons.Default.Star,stringResource(R.string.starred),
                    tint=if(doc.id in stars)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)}
            }) {
                if(!selecting) open(doc.id)
                else selection=if(doc.id in selection) selection-doc.id else selection+doc.id
            }
        }
    }
}

private val backupLock=kotlinx.coroutines.sync.Mutex()

@Composable
private fun BackupControls(dao:LibraryDao,prefs:SharedPreferences,restored:(Snapshot)->Unit){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableIntStateOf(0) }
    fun runBackup(uri:android.net.Uri?,importing:Boolean){
        if(uri==null || !backupLock.tryLock()) return
        busy=true
        result=0
        scope.launch(start=CoroutineStart.UNDISPATCHED){
            try {
                val root=File(ctx.filesDir,"scans")
                val resolver=ctx.contentResolver
                val s=withContext(Dispatchers.IO+NonCancellable){
                    if(importing) requireNotNull(resolver.openInputStream(uri)).buffered().use {
                        restoreBackup(dao,prefs,root,it)
                    } else {
                        val current=snapshot(dao,prefs)
                        requireNotNull(resolver.openOutputStream(uri,"wt")).buffered().use {
                            Archive.write(current,root,it)
                        }
                        null
                    }
                }
                if(s!=null) restored(s)
                result=R.string.backup_success
            } catch(e:BackupConflict){ result=R.string.backup_conflict }
            catch(e:Exception){ result=R.string.backup_failed }
            finally { busy=false; backupLock.unlock() }
        }
    }
    val export=rememberLauncherForActivityResult(CreateDocument("application/octet-stream")){runBackup(it,false)}
    val restore=rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()){runBackup(it,true)}
    Text(stringResource(R.string.backup_privacy))
    Button(enabled=!busy,onClick={export.launch("AraVision.avb")}){ Text(stringResource(R.string.backup_export)) }
    OutlinedButton(enabled=!busy,onClick={restore.launch(arrayOf("*/*"))}){ Text(stringResource(R.string.backup_import)) }
    if(busy) LinearProgressIndicator()
    if(result!=0) Text(stringResource(result))
}


@Composable private fun ToolGlyph(i:Int){
    val color=MaterialTheme.colorScheme.primary
    Canvas(Modifier.size(24.dp)){
        val w=size.width/24
        fun line(x:Int,y:Int,u:Int,v:Int)=drawLine(color,Offset(x*w,y*w),Offset(u*w,v*w),2*w,StrokeCap.Round)
        fun frame(x:Int,y:Int,u:Int,v:Int){
            line(x,y,u,y);line(u,y,u,v);line(u,v,x,v);line(x,v,x,y)
        }
        when(i){
            0->{frame(2,4,22,20);line(3,18,9,11);line(9,11,14,16);line(14,16,18,12);line(18,12,22,16)
                drawCircle(color,2*w,Offset(16*w,8*w))}
            1->{frame(2,5,22,19);line(12,5,12,19);line(5,9,9,9);line(15,9,19,9)}
            else->{frame(7,3,20,17);line(3,7,3,21);line(3,21,16,21)}
        }
    }
}


private suspend fun copyDocuments(context:Context,dao:LibraryDao,docs:List<DocumentEntity>,groups:Map<String,List<PageEntity>>){
    val root=File(context.filesDir,"scans").apply { mkdirs() }
    val dir=java.nio.file.Files.createTempDirectory(root.toPath(),"copies").toFile()
    var committed=false
    try {
        val pages=mutableListOf<PageEntity>()
        val copies=docs.map { doc->
            val uid=UUID.randomUUID().toString()
            val source=groups.getValue(doc.id)
            require(source.isNotEmpty())
            source.forEach { p->
                val id=UUID.randomUUID().toString()
                fun copy(path:String,suffix:String)=File(path).copyTo(File(dir,id+suffix)).path
                pages.add(p.copy(id=id,documentId=uid,originalPath=copy(p.originalPath,"_orig"),
                    processedPath=p.processedPath?.let { copy(it,".jpg") },embeddingStatus="PENDING"))
            }
            doc.copy(id=uid,updatedAt=System.currentTimeMillis())
        }
        dao.restore(copies,pages)
        committed=true
    } finally { if(!committed) dir.deleteRecursively() }
}
