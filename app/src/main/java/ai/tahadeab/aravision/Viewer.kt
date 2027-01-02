package ai.tahadeab.aravision

import kotlinx.coroutines.flow.first

import ai.tahadeab.aravision.workspaceString as stringResource
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import ai.tahadeab.aravision.core.inference.SpatialFiles
import ai.tahadeab.aravision.core.inference.SpatialReader
import ai.tahadeab.aravision.core.opencv.TextModels
import androidx.compose.ui.unit.dp
import ai.tahadeab.aravision.core.database.*
import ai.tahadeab.aravision.feature.scanner.decode
import kotlinx.coroutines.*
import java.io.File

/** Only public document thumbnails. Never retain decrypted vault previews. */
internal object DocumentThumbnails {
    private data class Key(val path: String, val limit: Int, val size: Long, val modified: Long)
    private val cache = object : android.util.LruCache<Key, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: Key, value: Bitmap) = value.allocationByteCount
    }
    fun load(file: File, limit: Int): Bitmap {
        val key = Key(file.absolutePath, limit, file.length(), file.lastModified())
        return cache.get(key) ?: decode(file, limit).also { cache.put(key, it) }
    }
    fun clear() = cache.evictAll()
}

@Composable
internal fun Picture(path:String, limit:Int, modifier:Modifier=Modifier.fillMaxSize()) {
    val ctx=LocalContext.current
    var loaded by remember(path,limit){ mutableStateOf(false) }
    val image by produceState<Bitmap?>(null,path,limit) {
        value=null
        value=withContext(Dispatchers.IO) {
            try {
                val start=System.nanoTime()
                val rawFile=File(path)
                val target=if(VaultCrypto.isEncrypted(rawFile)) VaultCrypto.decryptToEphemeral(rawFile, ctx.cacheDir) else rawFile
                (if (target == rawFile && limit <= 384) DocumentThumbnails.load(target, limit) else decode(target, limit)).also {
                    if(limit<=160 && BuildConfig.DEBUG) android.util.Log.i("AraThumb",((System.nanoTime()-start)/1000000).toString())
                }
            } catch(_:Exception){ null } catch(_:OutOfMemoryError){ null }
        }
        loaded=true
    }
    Box(modifier,contentAlignment=Alignment.Center) {
        image?.let { Image(it.asImageBitmap(),null,Modifier.fillMaxSize()) }
            ?: if(loaded) Text(stringResource(R.string.unavailable),maxLines=2) else CircularProgressIndicator()
    }
}

@Composable
internal fun Updates() {
    val ctx=LocalContext.current
    val info=remember(ctx){ctx.packageManager.getPackageInfo(ctx.packageName,0)}
    Text(stringResource(R.string.product_version,stringResource(R.string.product_name),info.versionName.orEmpty(),info.versionCode),
        style=LocalTextStyle.current.copy(textDirection=androidx.compose.ui.text.style.TextDirection.Ltr))
    Text(stringResource(if(ctx.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0)
        R.string.debug_channel else R.string.release_channel))
    DirectUpdates()
}

@Composable
internal fun Viewer(dao:LibraryDao, doc:DocumentEntity, back:()->Unit, chatDao:ChatDao? = null) {
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var message by remember { mutableIntStateOf(0) }
    var rename by rememberSaveable(doc.id){ mutableStateOf(false) }
    var title by rememberSaveable(doc.id,doc.title){ mutableStateOf(doc.title) }
    if(rename) AlertDialog(onDismissRequest={rename=false},
        title={Text(stringResource(R.string.rename))},
        text={OutlinedTextField(title,{title=it.take(160)},singleLine=true)},
        confirmButton={TextButton(enabled=title.isNotBlank(),onClick={
            scope.launch {
                try { dao.rename(doc.id,libraryName(title)); rename=false }
                catch(_:Exception){message=R.string.error_db}
            }
        }){Text(stringResource(R.string.save))}},
        dismissButton={TextButton(onClick={rename=false}){Text(stringResource(R.string.close))}})
    val pages by produceState<List<PageEntity>?>(null,doc.id) {
        value=try { dao.pages(doc.id) } catch(_:Exception){ emptyList() }
    }
    var original by rememberSaveable(doc.id){mutableStateOf(false)}
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingErase by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    fun export(path:String, uri:android.net.Uri?) {
        busy=true
        scope.launch {
            try {
                val share=withContext(Dispatchers.IO) {
                    val source=checkedSource(File(ctx.filesDir,"scans"),path)
                    val file=File.createTempFile("scan",".jpg",exportDir(ctx))
                    try {
                        val bitmap=displayRaster(source, pendingErase, 2560)
                        try {
                            file.outputStream().use {
                                check(bitmap.compress(Bitmap.CompressFormat.JPEG,ctx.getSharedPreferences("workspace",0)
                                    .getInt("quality",95).coerceIn(75,95),it))
                                it.fd.sync()
                            }
                        } finally { bitmap.recycle() }
                        if(uri!=null) saveDocument(ctx,uri,file)
                        file
                    } catch(e:Throwable){ file.delete(); throw e }
                    finally { if(uri!=null) file.delete() }
                }
                if(uri==null) ctx.sendExports(listOf(share),"image/jpeg")
                else message=R.string.saved
            } catch(e:CancellationException){throw e}
            catch(_:Exception){message=R.string.unavailable}
            catch(_:OutOfMemoryError){message=R.string.unavailable}
            finally {busy=false}
        }
    }
    val picker=rememberLauncherForActivityResult(CreateDocument("image/jpeg")) { uri ->
        if(uri!=null) pending?.let { export(it,uri) }
        pending=null
    }
    var askOpen by remember(doc.id) { mutableStateOf(false) }
    var translateOpen by remember(doc.id) { mutableStateOf(false) }
    var extractOpen by remember(doc.id) { mutableStateOf(false) }
    if (askOpen) AiChatStudio(dao = dao, chatDao = chatDao, initialDocId = doc.id, openDocument = {}) { askOpen = false }
    if (translateOpen) TranslationStudio(initialDocId = doc.id, dao = dao) { translateOpen = false }
    if (extractOpen) StructuredExtractDialog(dao = dao, initialDocId = doc.id, initialTitle = doc.title) { extractOpen = false }
    Column(Modifier.fillMaxSize()) {
        AraGlassSurface(Modifier.fillMaxWidth(),raised=false) {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                TextButton(onClick=back,modifier=Modifier.weight(1f,false)){Text(stringResource(R.string.back))}
                TextButton(onClick={title=doc.title;rename=true},modifier=Modifier.weight(1f,false)){Text(stringResource(R.string.rename))}
            }
            Text(doc.title,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                style=LocalTextStyle.current.copy(textDirection=androidx.compose.ui.text.style.TextDirection.Content))
        }
        }
        val items=pages
        if(items==null) { LinearProgressIndicator(); return@Column }
        if(items.isEmpty()){Text(stringResource(R.string.unavailable));return@Column}
        val pdf by produceState<File?>(null,items) {
            value=withContext(Dispatchers.IO) {
                runCatching { checkedSource(File(ctx.filesDir,"scans"),items.first().originalPath)
                    .takeIf { isPdfOriginal(it) } }.getOrNull()
            }
        }
        var readOriginal by rememberSaveable(doc.id){ mutableStateOf(false) }
        if(readOriginal) pdf?.let { PdfReader(it,"document.pdf",doc.id){readOriginal=false} }
        var eraseInk by rememberSaveable(doc.id){ mutableStateOf(false) }
        val visible=if(original) items else items.outputSheets()
        val pager=rememberPagerState { visible.size }
        val citation = LocalCitationRoute.current
        LaunchedEffect(doc.id, citation?.page, items) {
            if (citation != null && citation.page > 0) {
                val target = items.indexOfFirst { it.position == citation.page - 1 }
                if (target < 0) message = R.string.unavailable
                else {
                    val shown = visible.indexOfFirst { it.id == items[target].id }
                    if (shown < 0) {
                        original = true
                        androidx.compose.runtime.snapshotFlow { pager.pageCount }.first { it == items.size }
                    }
                    pager.scrollToPage(if (shown < 0) target else shown)
                }
                citation.consumed()
            }
        }
        fun path(i:Int)=visible[i.coerceIn(visible.indices)].let { if(original && pdf==null) it.originalPath else it.processedPath?:it.originalPath }
        HorizontalPager(pager,Modifier.weight(1f)) { i ->
            var zoom by remember(i,original){mutableFloatStateOf(1f)}
            var pan by remember(i,original){mutableStateOf(Offset.Zero)}
            val state=rememberTransformableState { factor,delta,_ ->
                zoom=(zoom*factor).coerceIn(1f,5f)
                pan=if(zoom==1f) Offset.Zero else pan+delta
            }
            val currentPath = path(i)
            val quality by produceState<ai.tahadeab.aravision.core.opencv.QualityAdvisor.QualityReport?>(null, currentPath) {
                value = withContext(Dispatchers.Default) {
                    runCatching {
                        val bmp = decode(checkedSource(File(ctx.filesDir, "scans"), currentPath), 320)
                        try { ai.tahadeab.aravision.core.opencv.QualityAdvisor.analyzeBitmap(bmp) }
                        finally { bmp.recycle() }
                    }.getOrNull()
                }
            }
            val filtered by produceState<Bitmap?>(null, currentPath, eraseInk) {
                value = if (!eraseInk) null else withContext(Dispatchers.IO) {
                    runCatching {
                        val src = decode(checkedSource(File(ctx.filesDir, "scans"), currentPath), 1600)
                        try {
                            ai.tahadeab.aravision.core.opencv.enhance(src, ai.tahadeab.aravision.core.opencv.Preset.ERASE_HANDWRITING)
                        } finally { src.recycle() }
                    }.getOrNull()
                }
            }
            Box(Modifier.fillMaxSize().graphicsLayer { clip=true }) {
                val transformMod = Modifier.fillMaxSize().transformable(state,canPan={zoom>1f})
                    .graphicsLayer { scaleX=zoom;scaleY=zoom
                        translationX=pan.x.coerceIn(-size.width*(zoom-1)/2,size.width*(zoom-1)/2)
                        translationY=pan.y.coerceIn(-size.height*(zoom-1)/2,size.height*(zoom-1)/2)
                    }
                val bmp = filtered
                if (eraseInk && bmp != null) Image(bmp.asImageBitmap(), null, transformMod)
                else Picture(currentPath,1600,transformMod)
                quality?.let { report ->
                    val labelRes = when {
                        report.isBlurry -> R.string.quality_blurry
                        report.hasGlare -> R.string.quality_glare
                        report.isLowLight -> R.string.quality_low_light
                        else -> R.string.quality_sharp
                    }
                    Surface(
                        modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
                        shape = Ara.capsule,
                        color = if (!report.isSharp) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.88f)
                        else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.88f),
                    ) {
                        Text(
                            stringResource(labelRes),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (!report.isSharp) MaterialTheme.colorScheme.onErrorContainer
                            else MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }
        }
        if(message!=0) Text(stringResource(message))
        Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
            Text(stringResource(R.string.page,pager.currentPage+1,visible.size))
            if(pdf!=null) TextButton({readOriginal=true}){ Text(stringResource(R.string.original_pdf)) }
            else FilterChip(original,{original=!original},{Text(stringResource(if(original) R.string.original else R.string.output))})
            FilterChip(eraseInk,{eraseInk=!eraseInk},{Text(stringResource(R.string.filter_erase_ink))})
            val shownPage = visible[pager.currentPage.coerceIn(visible.indices)]
            key(shownPage.id, path(pager.currentPage), eraseInk) {
                TextExtraction(dao, shownPage, doc.title, path(pager.currentPage), eraseInk)
            }
            TextButton({ extractOpen = true }) { Text(stringResource(R.string.extract_fields_short)) }
            TextButton({ askOpen = true }) { Text(stringResource(R.string.chat_ask_short)) }
            TextButton({ translateOpen = true }) { Text(stringResource(R.string.studio_translation)) }
            PdfExport(
                doc.title,
                visible.indices.map { path(it) },
                !busy,
                ocrTexts = visible.map { it.ocrText },
                eraseInk = eraseInk,
            )
            TextButton(enabled=!busy,onClick={try { pending=path(pager.currentPage);pendingErase=eraseInk;picker.launch("AraVision.jpg") } catch(_:Exception){pending=null;message=R.string.unavailable}}){Text(stringResource(R.string.export_image))}
            QuickShare(dao,doc,visible.indices.map { path(it) },!busy)
        }
    }
}

private suspend fun displayRaster(source: File, eraseInk: Boolean, edge: Int): Bitmap {
    val raw = decode(source, if (eraseInk) 1600 else edge)
    if (!eraseInk) return raw
    return try {
        ai.tahadeab.aravision.core.opencv.enhance(raw, ai.tahadeab.aravision.core.opencv.Preset.ERASE_HANDWRITING)
    } finally { raw.recycle() }
}

@Composable private fun TextExtraction(dao:LibraryDao,page:PageEntity,title:String,source:String,eraseInk:Boolean) {
    val ctx=LocalContext.current
    var show by remember(page.id) { mutableStateOf(false) }
    var translating by remember(page.id) { mutableStateOf(false) }
    val canonical = !eraseInk && source == (page.processedPath ?: page.originalPath)
    var result by remember(page.id) { mutableStateOf(if (canonical) page.ocrText.orEmpty() else "") }
    var recognized by remember { mutableStateOf<ImageRevision?>(null) }
    val ocrRoot = remember(ctx) { File(ctx.noBackupFilesDir, "ocr") }
    var task by remember { mutableStateOf<Job?>(null) }
    var suggestions by remember(page.id, source, eraseInk, show, result) { mutableStateOf<String?>(null) }
    val fieldReader by produceState<Boolean?>(null, show, task) {
        if (!show) value = null
        else if (task == null) value = withContext(Dispatchers.IO) {
            try { SpatialFiles.verified(ocrRoot) && TextModels.status(ocrRoot).verified }
            catch (_: java.io.IOException) { false }
            catch (_: IllegalArgumentException) { false }
        }
    }
    var error by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    suspend fun <T> withRaster(block: (File) -> T): T {
        val file = checkedSource(File(ctx.filesDir,"scans"),source)
        val image = displayRaster(file, eraseInk, 2400)
        try {
            val stage = File.createTempFile("ocr-raster-", ".jpg", ctx.cacheDir)
            try {
                stage.outputStream().use { check(image.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
                return block(stage)
            } finally { stage.delete() }
        } finally { image.recycle() }
    }
    fun execute(block:suspend ()->Unit) {
        error=false
        task=scope.launch {
            try { withContext(Dispatchers.IO) { block() } }
            catch(e:CancellationException) { throw e }
            catch(_:Exception) { error=true }
            catch(_:LinkageError) { error=true }
            finally { task=null }
        }
    }
    fun save(uri:android.net.Uri?,pdf:Boolean) {
        if(uri==null) return
        execute {
            val tmp=File.createTempFile("text-",if(pdf) ".pdf" else ".txt",ctx.cacheDir)
            try {
                if(pdf) {
                    withRaster { file ->
                        val revision = recognized
                        if (revision != null) check(revision.textFor(file) == result)
                        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        android.graphics.BitmapFactory.decodeFile(file.path, bounds)
                        val input = ai.tahadeab.aravision.core.pdf.SearchablePdfExporter.PageInput(
                            file, result, bounds.outWidth, bounds.outHeight)
                        ai.tahadeab.aravision.core.pdf.SearchablePdfExporter.export(listOf(input), tmp)
                    }
                } else tmp.writeText(result)
                saveDocument(ctx,uri,tmp)
            } finally { tmp.delete() }
        }
    }
    val txt=rememberLauncherForActivityResult(CreateDocument("text/plain")) { save(it,false) }
    val md=rememberLauncherForActivityResult(CreateDocument("text/markdown")) { save(it,false) }
    val docx=rememberLauncherForActivityResult(CreateDocument("application/vnd.openxmlformats-officedocument.wordprocessingml.document")) { uri ->
        if(uri==null) return@rememberLauncherForActivityResult
        execute {
            val tmp=File.createTempFile("doc-",".docx",ctx.cacheDir)
            try {
                ai.tahadeab.aravision.core.pdf.DocxWriter.write(tmp,title,result)
                saveDocument(ctx,uri,tmp)
            } finally { tmp.delete() }
        }
    }
    val pdf=rememberLauncherForActivityResult(CreateDocument("application/pdf")) { save(it,true) }
    var askOpen by remember(page.id) { mutableStateOf(false) }
    var question by remember(page.id) { mutableStateOf("") }
    var askAnswer by remember(page.id) { mutableStateOf("") }
    val vlmRuntime = remember(ctx) {
        ai.tahadeab.aravision.core.inference.AraDegDocRuntime(
            nativeLibDir = File(ctx.applicationInfo.nativeLibraryDir),
            modelsDir = ai.tahadeab.aravision.core.opencv.VlmFiles.modelsDir(ctx.filesDir),
            cacheDir = ctx.cacheDir,
            releaseDetector = { ai.tahadeab.aravision.core.opencv.NcnnYoloSegDetector.releaseActive() },
        )
    }
    if(askOpen) AlertDialog(
        onDismissRequest={ askOpen=false },
        title={ Text(stringResource(R.string.ask_document)) },
        text={
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement=Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(question, { question=it }, label={ Text(stringResource(R.string.ask_document_hint)) })
                if(askAnswer.isNotBlank()) androidx.compose.foundation.text.selection.SelectionContainer { Text(askAnswer) }
                if(error) Text(stringResource(R.string.ocr_error))
            }
        },
        confirmButton={
            TextButton(enabled=task==null && question.isNotBlank(), onClick={
                execute {
                    val bytes = withRaster { it.modelBytes() }
                    askAnswer = printedTotal(question, ctx.getString(R.string.total_review)) {
                        result.ifBlank { if (vlmRuntime.canRunVlm()) kotlinx.coroutines.runInterruptible { vlmRuntime.ocr(bytes) } else "" }
                    } ?: if(vlmRuntime.canRunVlm()) {
                        kotlinx.coroutines.runInterruptible { vlmRuntime.askDocument(bytes, question) }
                    } else {
                        ai.tahadeab.aravision.core.inference.summarizeLocal("$question\n$result")
                    }
                }
            }) { Text(stringResource(R.string.ask_document)) }
        },
        dismissButton={ TextButton({ askOpen=false }) { Text(stringResource(R.string.close)) } },
    )
    TextButton({show=true}) { Text(stringResource(R.string.studio_ocr)) }
    if(translating) TranslationStudio(initialText = result, initialDocId = page.documentId, dao = dao) { translating=false }
    if(show) AlertDialog(onDismissRequest={task?.cancel();show=false},
        title={Text(stringResource(R.string.studio_ocr))},
        text={Column(Modifier.verticalScroll(rememberScrollState())) {
            if(error) Text(stringResource(R.string.ocr_error))
            if(task!=null) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (fieldReader == true) {
                OutlinedButton(enabled = task == null, modifier = Modifier.testTag("spatial-read"), onClick = {
                    suggestions = null
                    execute {
                        check(page.documentId !in ctx.excludedFromChat())
                        val file = checkedSource(File(ctx.filesDir, "scans"), source)
                        val hash = ImageRevision.hash(file)
                        val bitmap = displayRaster(file, eraseInk, 2400)
                        val fields = try {
                            SpatialReader.readPage(ocrRoot, bitmap, setOf(
                                "Total", "Date", "Count", "Price", "ID", "Vendor", "Quantity", "Amount",
                                "الإجمالي", "الاجمالي", "المجموع", "التاريخ", "العدد", "السعر", "الرقم",
                                "المورد", "الكمية", "المبلغ"
                            )).suggestions
                        } finally { bitmap.recycle() }
                        check(page.documentId !in ctx.excludedFromChat() && hash.contentEquals(ImageRevision.hash(file)))
                        currentCoroutineContext().ensureActive()
                        suggestions = fields.filter { it.text.isNotBlank() }.joinToString("\n") {
                            "\u2068${it.match.label.text}\u2069  ·  \u2068${it.text}\u2069"
                        }
                    }
                }) { Text(stringResource(R.string.spatial_read)) }
                suggestions?.let { fields ->
                    Text(stringResource(if (fields.isBlank()) R.string.spatial_empty else R.string.spatial_review),
                        style = MaterialTheme.typography.bodySmall)
                    if (fields.isNotBlank()) androidx.compose.foundation.text.selection.SelectionContainer {
                        Text(fields)
                    }
                    HorizontalDivider()
                }
            } else if (fieldReader == false) {
                Text(stringResource(R.string.spatial_hint, stringResource(R.string.v2_models)),
                    style = MaterialTheme.typography.bodySmall)
            }
            if(result.isEmpty()) Text(stringResource(R.string.ocr_download))
            else {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton({translating=true}) { Text(stringResource(R.string.translate_summary)) }
                    TextButton({askOpen=true}) { Text(stringResource(R.string.ask_document)) }
                    TextButton({
                        val card = ai.tahadeab.aravision.core.common.BusinessCardParser.parse(result)
                        val intent = android.content.Intent(android.provider.ContactsContract.Intents.Insert.ACTION).apply {
                            type = android.provider.ContactsContract.RawContacts.CONTENT_TYPE
                            if(card.name.isNotBlank()) putExtra(android.provider.ContactsContract.Intents.Insert.NAME, card.name)
                            card.phone?.let { putExtra(android.provider.ContactsContract.Intents.Insert.PHONE, it) }
                            card.email?.let { putExtra(android.provider.ContactsContract.Intents.Insert.EMAIL, it) }
                        }
                        runCatching { ctx.startActivity(intent) }.onFailure { error=true }
                    }) { Text(stringResource(R.string.add_contact)) }
                }
                androidx.compose.foundation.text.selection.SelectionContainer { Text(result) }
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton({androidx.core.content.ContextCompat.getSystemService(ctx,android.content.ClipboardManager::class.java)
                        ?.setPrimaryClip(android.content.ClipData.newPlainText(title,result))}) { Text(stringResource(R.string.ocr_copy)) }
                    TextButton({txt.launch("$title.txt")}) { Text(".txt") }
                    TextButton({md.launch("$title.md")}) { Text(".md") }
                    TextButton({docx.launch("$title.docx")}) { Text(".docx") }
                    TextButton({pdf.launch("$title.pdf")}) { Text(stringResource(R.string.ocr_pdf)) }
                }
            }
        }},
        confirmButton={TextButton(enabled=task==null,onClick={
            execute {
                val job=currentCoroutineContext().job
                val vision = vlmRuntime.canRunVlm()
                val root=File(ctx.noBackupFilesDir,"ocr")
                if (!vision) ai.tahadeab.aravision.core.opencv.TextModels.prepare(root,job)
                val sourceHash = if (canonical) ImageRevision.hash(
                    checkedSource(File(ctx.filesDir,"scans"),source)) else null
                val revision = withRaster { file ->
                    ImageRevision.recognize(file) { raster ->
                        if (vision) vlmRuntime.ocr(raster.modelBytes())
                        else {
                            val bitmap = decode(raster, 2400)
                            try { ai.tahadeab.aravision.core.inference.OfflineText.read(root,bitmap) }
                            finally { bitmap.recycle() }
                        }
                    }
                }
                job.ensureActive()
                val text = revision.text
                check(text.isNotBlank())
                if (canonical) dao.persistOcr(ctx,page,requireNotNull(sourceHash),text,vision)
                recognized = revision
                result = text
                if (!canonical) return@execute
                val intel = ai.tahadeab.aravision.core.common.DocumentIntelligence.analyze(text)
                if (intel.expiryEpochMs != null) {
                    runCatching { dao.updateExpiry(page.documentId, intel.expiryEpochMs) }
                }
                if (intel.tags.isNotEmpty()) {
                    runCatching { dao.addLabels(intel.tags.map { Label(page.documentId, it) }) }
                }
                if(page.position==0 && Regex(".*_\\d{4}-\\d{2}-\\d{2}(_\\d+)?").matches(title)) {
                    val line=text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
                        .filter { it.isLetterOrDigit() || it==' ' }.trim().take(48).replace(' ','_')
                    if(line.isNotBlank()) dao.rename(page.documentId,libraryName("${title}_$line"))
                }
            }
        }) { Text(stringResource(R.string.studio_ocr)) }},
        dismissButton={TextButton({task?.cancel();show=false}) { Text(stringResource(R.string.close)) }})
}

@Composable internal fun TranslationDialog(initial:String="",dismiss:()->Unit) {
    val scope=rememberCoroutineScope()
    var text by remember { mutableStateOf(initial) }
    var output by remember { mutableStateOf("") }
    var fromArabic by remember { mutableStateOf(initial.any { it.code in 0x600..0x6ff }) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    androidx.compose.ui.window.Dialog(dismiss) {
        AraGlassSurface {
        Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
            Text(stringResource(R.string.translate_summary),style=MaterialTheme.typography.titleLarge)
            OutlinedTextField(text,{text=it;output=""},enabled=!busy,maxLines=6)
            FilterChip(fromArabic,{fromArabic=!fromArabic;output=""},{Text(if(fromArabic) "العربية → English" else "English → العربية")},enabled=!busy)
            Text(stringResource(R.string.translate_note))
            TextButton({output=ai.tahadeab.aravision.core.inference.summarizeLocal(text)},enabled=!busy && text.isNotBlank()) {
                Text(stringResource(R.string.summarize))
            }
            if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(error) Text(stringResource(R.string.model_network))
            if(output.isNotBlank()) androidx.compose.foundation.text.selection.SelectionContainer { Text(output) }
        TextButton({
            busy=true
            error=false
            scope.launch {
                try { output=ai.tahadeab.aravision.core.inference.translateLocal(text,fromArabic) }
                catch(e:CancellationException) { throw e }
                catch(_:Exception) { error=true }
                finally { busy=false }
            }
        },enabled=!busy && text.isNotBlank()){Text(stringResource(R.string.studio_translation))}
        TextButton(dismiss){Text(stringResource(R.string.close))}
        }
        }
    }
}

@Composable private fun QuickShare(dao:LibraryDao,doc:DocumentEntity,paths:List<String>,enabled:Boolean) {
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf<Job?>(null) }
    var error by remember { mutableStateOf(false) }
    fun send(kind:String,limit:Long=0L) {
        error=false
        working=scope.launch {
            val files=mutableListOf<File>()
            try {
                val mime=withContext(Dispatchers.IO) {
                    val dir=exportDir(ctx)
                    fun next(ext:String)=File(dir,"${java.util.UUID.randomUUID()}.$ext").also { files.add(it) }
                    val sources=paths.map { checkedSource(File(ctx.filesDir,"scans"),it) }
                    val job=currentCoroutineContext().job
                    when(kind) {
                        "jpg" -> {
                            require(sources.size<=20)
                            for(source in sources) {
                                job.ensureActive()
                                val bitmap=decode(source,2400)
                                try { next("jpg").outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG,95,it)) } }
                                finally { bitmap.recycle() }
                            }
                            "image/jpeg"
                        }
                        "long" -> {
                            val target = next("jpg")
                            ai.tahadeab.aravision.core.pdf.LongImageExporter.export(
                                sources = sources,
                                output = target,
                                png = false,
                                decodePage = { f, edge -> decode(f, edge) },
                                active = { job.ensureActive() },
                            )
                            "image/jpeg"
                        }
                        "txt","md" -> {
                            val text=dao.pages(doc.id).outputSheets().map { requireNotNull(it.ocrText) }
                            next(kind).writeText(text.joinToString("\n\n"))
                            if(kind=="md") "text/markdown" else "text/plain"
                        }
                        else -> {
                            val target=next("pdf")
                            if(limit==0L) {
                                val original=checkedSource(File(ctx.filesDir,"scans"),dao.pages(doc.id).first().originalPath)
                                if(isPdfOriginal(original)) original.copyTo(target)
                                else ai.tahadeab.aravision.core.pdf.createPdf(target,sources,
                                    ai.tahadeab.aravision.core.pdf.PdfOptions(),::decode,{job.ensureActive()})
                            } else {
                                for((edge,quality) in listOf(2000 to 90,1400 to 80,1000 to 65,700 to 50,450 to 35)) {
                                    if(target.exists()) check(target.delete())
                                    ai.tahadeab.aravision.core.pdf.rasterPdf(target,sources.size,quality) { i ->
                                        job.ensureActive()
                                        decode(sources[i],edge)
                                    }
                                    if(target.length()<limit) break
                                }
                                check(target.length()<limit)
                            }
                            "application/pdf"
                        }
                    }
                }
                ctx.sendExports(files,mime)
                open=false
            } catch(e:Exception) {
                files.forEach { it.delete() }
                if(e is CancellationException) throw e
                error=true
            } finally { working=null }
        }
    }
    TextButton({open=true},enabled=enabled){Text(stringResource(R.string.share))}
    if(open) AlertDialog(onDismissRequest={working?.cancel();open=false},
        title={Text(stringResource(R.string.share))},
        text={Column(Modifier.verticalScroll(rememberScrollState())) {
            if(error) Text(stringResource(R.string.share_problem))
            if(working!=null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else {
                TextButton({send("pdf")}) { Text(stringResource(R.string.share_full)) }
                Text(stringResource(R.string.flatten_notice))
                TextButton({send("pdf",2000000L)}) { Text("PDF < 2 MB") }
                TextButton({send("pdf",1000000L)}) { Text("PDF < 1 MB") }
                TextButton({send("jpg")}) { Text("JPEG") }
                TextButton({send("long")}) { Text(stringResource(R.string.cv_long_image)) }
                Text(stringResource(R.string.share_text_note))
                Row {
                    TextButton({send("txt")}) { Text(".txt") }
                    TextButton({send("md")}) { Text(".md") }
                }
            }
        }},confirmButton={TextButton({working?.cancel();open=false}) { Text(stringResource(R.string.close)) }})
}
