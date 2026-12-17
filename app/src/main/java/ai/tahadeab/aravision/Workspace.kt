package ai.tahadeab.aravision

import androidx.compose.ui.graphics.drawscope.rotate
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

private val Ink=Color(0xFF082A36)
private val Mint=Color(0xFF64F1C2)
private val Teal=Color(0xFF006957)
private val Sheet=RoundedCornerShape(22.dp)
private val Gutter=16.dp
private val Target=48.dp
private val AraShapes=Shapes(medium=RoundedCornerShape(16.dp),large=Sheet)
private val AraType=Typography().run {
    copy(bodyLarge=bodyLarge.copy(lineHeight=25.sp),titleLarge=titleLarge.copy(fontWeight=FontWeight.Bold),
        labelMedium=labelMedium.copy(lineHeight=20.sp),labelLarge=labelLarge.copy(lineHeight=22.sp))
}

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
    val dark=theme==2 || (theme==0 && isSystemInDarkTheme()) || tab==1
    val colors=if(dark)darkColorScheme(primary=Mint,onPrimary=Ink,background=Color(0xFF08181F),
        surface=Color(0xFF11262F),surfaceVariant=Color(0xFF203941),secondaryContainer=Color(0xFF185448),
        onSecondaryContainer=Mint,onSurfaceVariant=Color(0xFFBAD0D3),outline=Color(0xFF70898E))
        else lightColorScheme(primary=Teal,onPrimary=Color.White,background=Color(0xFFF3F7F7),
            surface=Color.White,surfaceVariant=Color(0xFFE5EFEE),onSurface=Ink,onBackground=Ink,
            secondaryContainer=Color(0xFFCCF6E7),onSecondaryContainer=Teal,
            onSurfaceVariant=Color(0xFF49606A),outline=Color(0xFF82999E))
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
    var dbError by remember { mutableStateOf(false) }
    val docs by remember(dao){dao.recent().catch { dbError=true; emit(emptyList()) }}.collectAsStateWithLifecycle(emptyList())
    val selected=docs.find { it.id==opened }
    val scan:(Int,Boolean)->Unit={m,g->previous=tab;mode=m;gallery=g;tab=1}
    val back:()->Unit={ if(opened!=null)opened=null else tab=if(tab==1)previous else 0 }
    BackHandler(tab!=0 || opened!=null){back()}
    CompositionLocalProvider(LocalContext provides ctx, LocalConfiguration provides config,
        LocalLayoutDirection provides if(rtl)LayoutDirection.Rtl else LayoutDirection.Ltr){
        MaterialTheme(typography=AraType,shapes=AraShapes,colorScheme=colors.copy(
            error=if(dark) Color(0xFFFFB4AB) else Color(0xFFA62222),
            inversePrimary=if(dark) Teal else Mint,
            secondary=colors.primary,tertiary=colors.primary,onSecondary=colors.onPrimary,onTertiary=colors.onPrimary,
            primaryContainer=colors.secondaryContainer,onPrimaryContainer=colors.onSecondaryContainer,
            tertiaryContainer=colors.secondaryContainer,onTertiaryContainer=colors.onSecondaryContainer,
            surfaceTint=colors.primary,surfaceContainer=colors.surface,surfaceContainerHigh=colors.surfaceVariant,
            surfaceContainerHighest=colors.surfaceVariant,surfaceContainerLow=colors.surface,
            surfaceContainerLowest=colors.surface)){
            val wide=config.screenWidthDp>=600 && config.screenHeightDp>=480
            val showNav=tab!=1 && selected==null
            val labels=listOf(R.string.home,R.string.scan,R.string.library,R.string.tools)
            val navigate:(Int)->Unit={ i-> if(i==1) scan(prefs.getInt("mode",0),false) else tab=if(i==3)4 else i }
            val active=if(tab==4)3 else if(tab==3)-1 else tab
            Scaffold(topBar={
                if(showNav) Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal=Gutter),
                    verticalAlignment=Alignment.CenterVertically){
                    Image(painterResource(R.drawable.mark),null,Modifier.size(40.dp).background(Ink,RoundedCornerShape(12.dp)))
                    Text(stringResource(R.string.product_name),Modifier.weight(1f).padding(start=8.dp),style=MaterialTheme.typography.titleMedium)
                    TextButton(onClick={tab=3},modifier=Modifier.widthIn(max=160.dp).testTag("open-settings")){
                        Icon(Icons.Default.Settings,null)
                        Text(stringResource(R.string.settings))
                    }
                }
            },bottomBar={
                if(showNav && !wide) NavigationBar(containerColor=colors.surface,tonalElevation=0.dp){
                    labels.forEachIndexed { i,res ->
                        NavigationBarItem(active==i,{navigate(i)},icon={ DestinationGlyph(i) },
                            label={Text(stringResource(res),textAlign=androidx.compose.ui.text.style.TextAlign.Center)})
                    }
                }
            }){ padding ->
                Row(Modifier.fillMaxSize().padding(padding).imePadding()){
                    if(showNav && wide) NavigationRail {
                        labels.forEachIndexed { i,res ->
                            NavigationRailItem(active==i,{navigate(i)},icon={DestinationGlyph(i)},label={Text(stringResource(res))})
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxHeight()){
                    when {
                        dbError && tab!=1 && tab!=3->Text(stringResource(R.string.error_db))
                        selected!=null->Viewer(dao,selected,back)
                        tab==1->Column {
                            ScannerEntry(dao,auto,mode,gallery,{
                                language=if(rtl)2 else 1
                                prefs.edit().putInt("language",language).apply()
                            },back){tab=2}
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
                        else->Shelf(dao,docs,tab==0,hide,prefs,scan,{tab=2},{opened=it})
                    }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScanGlyph(){
    val color=LocalContentColor.current
    Canvas(Modifier.size(24.dp)){
        val a=size.width
        for(i in 0..3) rotate(90f*i){
            drawLine(color,Offset(a*.12f,a*.4f),Offset(a*.12f,a*.12f),2.dp.toPx(),StrokeCap.Round)
            drawLine(color,Offset(a*.12f,a*.12f),Offset(a*.4f,a*.12f),2.dp.toPx(),StrokeCap.Round)
        }
        drawLine(color,Offset(0f,a/2),Offset(a,a/2),2.dp.toPx())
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

@Composable private fun Shelf(dao:LibraryDao,docs:List<DocumentEntity>,home:Boolean,hide:Boolean,
    prefs:SharedPreferences,scan:(Int,Boolean)->Unit,all:()->Unit,open:(String)->Unit){
    var query by rememberSaveable { mutableStateOf("") }
    var stars by remember { mutableStateOf(prefs.getStringSet("stars",emptySet()).orEmpty().toSet()) }
    var onlyStars by rememberSaveable { mutableStateOf(false) }
    var alpha by rememberSaveable { mutableStateOf(false) }
    val pages by remember(dao){dao.allPages()}.collectAsStateWithLifecycle(emptyList())
    val groups=remember(pages){pages.groupBy { it.documentId }}
    val scope=rememberCoroutineScope()
    val ctx=LocalContext.current
    var grid by remember { mutableStateOf(prefs.getBoolean("grid",false)) }
    var bySize by rememberSaveable { mutableStateOf(false) }
    var folder by rememberSaveable(home){mutableIntStateOf(0)}
    var trash by remember { mutableStateOf(prefs.getStringSet("trash",emptySet()).orEmpty().toSet()) }
    var archived by remember { mutableStateOf(prefs.getStringSet("archived",emptySet()).orEmpty().toSet()) }
    var selection by remember { mutableStateOf(emptySet<String>()) }
    var selecting by remember { mutableStateOf(false) }
    var copying by remember { mutableStateOf(false) }
    val sizes by produceState<Map<String,Long>>(emptyMap(),bySize,groups){
        if(bySize) value=withContext(Dispatchers.IO){
            groups.mapValues { (_,rows)->rows.sumOf { File(it.originalPath).length()+(it.processedPath?.let { f->File(f).length() }?:0L) } }
        }
    }
    val visible=docs.filter { d->
        val location=if(d.id in trash)2 else if(d.id in archived)1 else 0
        location==folder && d.title.contains(query,true)
    }
    val shown=if(home)visible.sortedByDescending { it.id in stars }.take(6)
        else visible.filter { !onlyStars || it.id in stars }.let { list->
            when {
                bySize->list.sortedByDescending { sizes[it.id]?:0L }
                alpha->list.sortedBy { it.title.lowercase() }
                else->list
            }
        }
    fun finishSelection(){ selection=emptySet(); selecting=false }
    fun move(destination:Int){
        trash=if(destination==2)trash+selection else trash-selection
        if(destination!=2) archived=if(destination==1) archived+selection else archived-selection
        prefs.edit().putStringSet("trash",trash).putStringSet("archived",archived).apply()
        finishSelection()
    }
    val inset=if(LocalConfiguration.current.screenWidthDp>=840) 80.dp else 18.dp
    val columns=if((grid || home && LocalConfiguration.current.screenWidthDp>=600) && LocalDensity.current.fontScale<1.5f && LocalConfiguration.current.screenWidthDp>=360) 2 else 1
    val dateFormat=remember(LocalConfiguration.current.locales){ DateFormat.getDateInstance(DateFormat.MEDIUM,ctx.resources.configuration.locales[0]) }
    LazyVerticalGrid(GridCells.Fixed(columns),Modifier.fillMaxSize(),contentPadding=PaddingValues(horizontal=inset,vertical=18.dp),
        horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        if(home){
            item(span={GridItemSpan(maxLineSpan)}) {
                Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                    OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,
                        placeholder={Text(stringResource(R.string.find))},leadingIcon={Icon(Icons.Default.Search,null)})
                    Button({scan(prefs.getInt("mode",0),false)},Modifier.fillMaxWidth().heightIn(min=56.dp)){
                        ScanGlyph();Spacer(Modifier.width(8.dp));Text(stringResource(R.string.scan))
                    }
                    val context=LocalContext.current
                    if(remember { File(context.noBackupFilesDir,"drafts/current.json").exists() })
                        OutlinedButton({scan(0,false)}){Text(stringResource(R.string.resume_draft))}
                }
            }
            item(span={GridItemSpan(maxLineSpan)}) {
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    listOf(R.string.import_photos,R.string.book,R.string.batch).forEachIndexed { i,res ->
                        Surface(onClick={scan(listOf(0,1,3)[i],i==0)},modifier=Modifier.weight(1f),shape=RoundedCornerShape(16.dp)){
                            Column(Modifier.padding(vertical=16.dp),horizontalAlignment=Alignment.CenterHorizontally){
                                ToolGlyph(i)
                                Spacer(Modifier.height(6.dp));Text(stringResource(res),style=MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
            item(span={GridItemSpan(maxLineSpan)}) {Row(verticalAlignment=Alignment.CenterVertically){
                Text(stringResource(R.string.recent),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                TextButton(all){Text(stringResource(R.string.all_items))}
            }}
        } else item(span={GridItemSpan(maxLineSpan)}) {
            val filters=remember { androidx.compose.ui.focus.FocusRequester() }
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.library),Modifier.testTag("library-title"),
                    style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
                Text(stringResource(R.string.count,shown.size),Modifier.testTag("library-count"),
                    color=MaterialTheme.colorScheme.primary)
                OutlinedTextField(query,{query=it},Modifier.fillMaxWidth().testTag("library-search"),
                    singleLine=true,shape=Sheet,
                    keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(
                        imeAction=androidx.compose.ui.text.input.ImeAction.Search),
                    keyboardActions=androidx.compose.foundation.text.KeyboardActions(onSearch={filters.requestFocus()}),
                    leadingIcon={Icon(Icons.Default.Search,null)},placeholder={Text(stringResource(R.string.find))})
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(Modifier.fillMaxWidth().testTag("library-filters"),
                    horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    FilterChip(onlyStars,{onlyStars=!onlyStars},{Text(stringResource(R.string.starred))},modifier=Modifier.heightIn(min=Target).focusRequester(filters))
                    FilterChip(alpha,{bySize=false;alpha=!alpha},{Text(stringResource(if(alpha)R.string.sort_az else R.string.sort_new))})
                    FilterChip(bySize,{alpha=false;bySize=!bySize},{Text(stringResource(R.string.sort_size))})
                    FilterChip(grid,{grid=!grid;prefs.edit().putBoolean("grid",grid).apply()},
                        {Text(stringResource(if(grid)R.string.list_view else R.string.grid_view))})
                    FilterChip(selecting,{selecting=!selecting;selection=emptySet()},{Text(stringResource(R.string.select_docs))})
                    for((i,label) in listOf(1 to R.string.archive_docs,2 to R.string.trash_docs))
                        FilterChip(folder==i,{folder=if(folder==i)0 else i;finishSelection()},{Text(stringResource(label))})
                }
                if(selection.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState())){
                    Text(selection.size.toString())
                    if(folder!=0) TextButton(enabled=!copying,onClick={move(0)}){Text(stringResource(R.string.restore_docs))}
                    if(folder==0) TextButton(enabled=!copying,onClick={move(1)}){Text(stringResource(R.string.move_docs))}
                    if(folder!=2) TextButton(enabled=!copying,onClick={move(2)}){Text(stringResource(R.string.trash_docs))}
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
        if(shown.isEmpty())item(span={GridItemSpan(maxLineSpan)}) {Panel { Text(stringResource(if(docs.isEmpty())R.string.empty else R.string.nothing)) }}
        items(shown,key={it.id}){ doc ->
            Surface(onClick={
                if(!selecting || home) open(doc.id)
                else selection=if(doc.id in selection) selection-doc.id else selection+doc.id
            },color=if(doc.id in selection)MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,shape=RoundedCornerShape(18.dp)){
                Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                    val cover=groups[doc.id]?.firstOrNull()?.let { it.processedPath?:it.originalPath }
                    if(selecting && !home && !grid) Checkbox(doc.id in selection,null)
                    Box(Modifier.size(if(grid)32.dp else 52.dp,64.dp).clip(RoundedCornerShape(9.dp)).background(MaterialTheme.colorScheme.surfaceVariant),contentAlignment=Alignment.Center){
                        if(selecting && grid) Checkbox(doc.id in selection,null) else if(!hide && cover!=null) Picture(cover,160) else Icon(Icons.Default.Lock,null)
                    }
                    Column(Modifier.weight(1f)){
                        Text(doc.title,maxLines=2,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.SemiBold,
                            style=LocalTextStyle.current.copy(textDirection=androidx.compose.ui.text.style.TextDirection.Content))
                        Text(dateFormat.format(Date(doc.updatedAt)),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconToggleButton(doc.id in stars,{on->
                        stars=if(on)stars+doc.id else stars-doc.id
                        prefs.edit().putStringSet("stars",stars).apply()
                    }) {Icon(Icons.Default.Star,stringResource(R.string.starred),tint=if(doc.id in stars)Color(0xFFD69400) else MaterialTheme.colorScheme.outline)}
                }
            }
        }
        if(home)item(span={GridItemSpan(maxLineSpan)}) { Panel {Text(stringResource(R.string.tip_label),color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.Bold)
            Text(stringResource(R.string.tip),style=MaterialTheme.typography.bodyMedium) } }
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


@Composable private fun DestinationGlyph(i:Int){
    when(i){
        0->Icon(Icons.Default.Home,null)
        1->ScanGlyph()
        2->Icon(Icons.AutoMirrored.Filled.List,null)
        else->Icon(Icons.Default.Build,null)
    }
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
