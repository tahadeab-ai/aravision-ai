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
        labelLarge=labelLarge.copy(lineHeight=22.sp))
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
        if(language!=0)setLocale(Locale(if(language==1)"ar" else "en"))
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
    SideEffect {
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
                    Text("AraVision AI",Modifier.weight(1f).padding(start=8.dp),style=MaterialTheme.typography.titleMedium)
                    TextButton(onClick={tab=3}){
                        Icon(Icons.Default.Settings,null)
                        Text(stringResource(R.string.settings))
                    }
                }
            },bottomBar={
                if(showNav && !wide) NavigationBar(containerColor=colors.surface,tonalElevation=0.dp){
                    labels.forEachIndexed { i,res ->
                        NavigationBarItem(active==i,{navigate(i)},icon={ DestinationGlyph(i) },
                            label={Text(stringResource(res),maxLines=1)})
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
                            Heading(stringResource(R.string.settings))
                            Panel {
                                Options(R.string.appearance,listOf(R.string.system,R.string.light,R.string.dark).map {stringResource(it)},theme){
                                    theme=it;prefs.edit().putInt("theme",it).apply()
                                }
                                HorizontalDivider()
                                Options(R.string.language,listOf(stringResource(R.string.system),"العربية","English"),language){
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
@Composable private fun Options(title:Int,labels:List<String>,index:Int,choose:(Int)->Unit){
    Text(stringResource(title),fontWeight=FontWeight.SemiBold)
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        labels.forEachIndexed { i,s->FilterChip(i==index,{choose(i)},{Text(s)}) }
    }
}

@Composable private fun Shelf(dao:LibraryDao,docs:List<DocumentEntity>,home:Boolean,hide:Boolean,
    prefs:SharedPreferences,scan:(Int,Boolean)->Unit,all:()->Unit,open:(String)->Unit){
    var query by rememberSaveable { mutableStateOf("") }
    var stars by remember { mutableStateOf(prefs.getStringSet("stars",emptySet()).orEmpty().toSet()) }
    var onlyStars by rememberSaveable { mutableStateOf(false) }
    var alpha by rememberSaveable { mutableStateOf(false) }
    val shown=if(home)docs.filter { it.title.contains(query,true) }.sortedByDescending { it.id in stars }.take(6) else docs.filter { it.title.contains(query,true) && (!onlyStars || it.id in stars) }
        .let { if(alpha) it.sortedBy { d->d.title.lowercase() } else it }
    val inset=if(LocalConfiguration.current.screenWidthDp>=840) 80.dp else 18.dp
    val columns=if(LocalConfiguration.current.screenWidthDp>=600 && LocalConfiguration.current.fontScale<1.5f) 2 else 1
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
                Text(stringResource(R.string.count,docs.size),Modifier.testTag("library-count"),
                    color=MaterialTheme.colorScheme.primary)
                OutlinedTextField(query,{query=it},Modifier.fillMaxWidth().testTag("library-search"),
                    singleLine=true,shape=Sheet,
                    keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(
                        imeAction=androidx.compose.ui.text.input.ImeAction.Search),
                    keyboardActions=androidx.compose.foundation.text.KeyboardActions(onSearch={filters.requestFocus()}),
                    leadingIcon={Icon(Icons.Default.Search,null)},placeholder={Text(stringResource(R.string.find))})
                Row(Modifier.fillMaxWidth().testTag("library-filters").horizontalScroll(rememberScrollState()),
                    horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    FilterChip(onlyStars,{onlyStars=!onlyStars},{Text(stringResource(R.string.starred))},modifier=Modifier.heightIn(min=Target).focusRequester(filters))
                    FilterChip(alpha,{alpha=!alpha},{Text(stringResource(if(alpha)R.string.sort_az else R.string.sort_new))})
                }
            }
        }
        if(shown.isEmpty())item(span={GridItemSpan(maxLineSpan)}) {Panel { Text(stringResource(if(docs.isEmpty())R.string.empty else R.string.nothing)) }}
        items(shown,key={it.id}){ doc ->
            Surface(onClick={open(doc.id)},shape=RoundedCornerShape(18.dp)){
                Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                    val cover by produceState<String?>(null,doc.id,hide){value=if(hide)null else runCatching { dao.cover(doc.id)?.let { it.processedPath?:it.originalPath } }.getOrNull()}
                    Box(Modifier.size(52.dp,64.dp).clip(RoundedCornerShape(9.dp)).background(MaterialTheme.colorScheme.surfaceVariant),contentAlignment=Alignment.Center){
                        if(!hide && cover!=null) Picture(cover!!,160) else Icon(Icons.Default.Lock,null)
                    }
                    Column(Modifier.weight(1f)){
                        Text(doc.title,maxLines=2,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.SemiBold)
                        Text(DateFormat.getDateInstance().format(Date(doc.updatedAt)),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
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
