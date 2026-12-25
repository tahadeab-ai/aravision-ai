package ai.tahadeab.aravision

import android.content.SharedPreferences
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.*
import androidx.compose.ui.unit.dp
import ai.tahadeab.aravision.core.database.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

@Composable
internal fun Dashboard(
    importFiles: () -> Unit, catalog: Catalog,
    dao: LibraryDao, documents: List<DocumentEntity>, loading: Boolean, failed: Boolean,
    retry: () -> Unit, privateMode: Boolean, prefs: SharedPreferences,
    scroll: LazyGridState, query: MutableState<String>,
    startScan: () -> Unit, scan: (Int, Boolean) -> Unit, tools: () -> Unit,
    library: () -> Unit, open: (String) -> Unit, openSettings: () -> Unit = {}
) {
    val search by query
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val locale = config.locales[0]
    val date = remember(locale) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
    }
    val draft by produceState(false, context) {
        value = withContext(Dispatchers.IO) { File(context.noBackupFilesDir, "drafts/current.json").isFile }
    }
    val matches by androidx.compose.runtime.key(search) { produceState<Set<String>>(emptySet(),search,dao) {
        if(search.isNotBlank()) {
            dao.findText(search).collect { value=it.toSet() }
        } else value=emptySet()
    } }
    val recent = remember(documents, search, prefs, catalog,matches) {
        val excluded = prefs.getStringSet("trash", emptySet()).orEmpty() +
            prefs.getStringSet("archived", emptySet()).orEmpty()
        // Room already returns newest first. Never promote older starred items.
        documents.asSequence().filter { it.id !in excluded && (it.id in matches || it.title.contains(search.trim(), true) ||
            catalog.summary(it.id)?.contains(search.trim(),true)==true) }
            .take(6).toList()
    }
    val scale = LocalDensity.current.fontScale
    val columns = if (config.screenWidthDp >= 600 && scale < 1.5f) 2 else 1
    val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    val editor = rememberOrganizer()
    val sign=rememberPdfPicker(true)
    val compress=rememberCompression()
    var translate by remember { mutableStateOf(false) }
    var askLibrary by remember { mutableStateOf(false) }
    val expiringDocs = remember(documents) {
        val now = System.currentTimeMillis()
        documents.filter { ai.tahadeab.aravision.core.common.DocumentIntelligence.isExpiringWithin(it.expiryEpochMs, 60L, now) }
            .sortedBy { it.expiryEpochMs }
            .take(4)
    }
    val updatePrefs = remember(context) { context.updates }
    var updateRev by remember { mutableIntStateOf(0) }
    DisposableEffect(updatePrefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> updateRev++ }
        updatePrefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { updatePrefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val updateStatus = remember(updateRev) { updatePrefs.getString("status", "").orEmpty() }
    val updateTag = remember(updateRev) { updatePrefs.getString("releaseTag", "").orEmpty() }
    val showUpdateBanner = (updateStatus == "FOUND" || updateStatus == "READY") && updateTag.isNotBlank()
    LaunchedEffect(context) {
        withContext(Dispatchers.IO) { runCatching { context.maybeAutoCheckUpdates() } }
    }
    if(translate) TranslationStudio(dao = dao) { translate=false }
    if(askLibrary) AiChatStudio(dao = dao, openDocument = open) { askLibrary = false }
    LazyVerticalGrid(GridCells.Fixed(columns), Modifier.fillMaxSize(), state = scroll,
        contentPadding = PaddingValues(Ara.margin), horizontalArrangement = Arrangement.spacedBy(Ara.gap),
        verticalArrangement = Arrangement.spacedBy(Ara.gap)) {
        item(span = full) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Ara.gap)) {
                Image(painterResource(R.drawable.mark), null, Modifier.size(Ara.badge).background(Ara.ink, Ara.field))
                Column {
                    Text(stringResource(R.string.product_name), style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.primary)
                    Text(stringResource(R.string.home_documents), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        item(span = full) { AraSearchField(search, stringResource(R.string.studio_find), onChange = { query.value=it }) }
        item(span = full) {
            Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(Ara.gap)) {
                val tile = Modifier.weight(1f).fillMaxHeight()
                AraActionCard(stringResource(R.string.home_scan), scanIcon, tile, detail=stringResource(R.string.studio_scan_hint), onClick = startScan)
                AraActionCard(stringResource(R.string.studio_ai_hero), Icons.Default.Star, tile, detail=stringResource(R.string.studio_input), onClick=tools)
            }
        }
        item(span=full) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){
                AraGlassSurface(Modifier.weight(1f).padding(3.dp),shape=Ara.capsule) {
                    TextButton(modifier=Modifier.fillMaxWidth(),contentPadding=PaddingValues(6.dp),onClick={scan(0,true)}) { Icon(photoIcon,null,Modifier.size(18.dp)); Spacer(Modifier.width(5.dp)); Text(stringResource(R.string.import_photos)) }
                }
                AraGlassSurface(Modifier.weight(1f).padding(3.dp),shape=Ara.capsule) {
                    TextButton(modifier=Modifier.fillMaxWidth(),contentPadding=PaddingValues(6.dp),onClick=importFiles) { Icon(Icons.Default.List,null,Modifier.size(18.dp)); Spacer(Modifier.width(5.dp)); Text(stringResource(R.string.import_files)) }
                }
            }
        }
        item(span = full) {
            AraGlassSurface(Modifier.fillMaxWidth(), shape = Ara.capsule, raised = false) {
                TextButton(modifier = Modifier.fillMaxWidth(), onClick = { askLibrary = true }) {
                    Icon(askAiIcon, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.rag_title))
                }
            }
        }
        if (draft) item(span = full) {
            AraSecondaryButton(stringResource(R.string.resume_draft)) { scan(0, false) }
        }
        if (showUpdateBanner) item(span = full) {
            AraGlassSurface(shape = Ara.card, raised = false) {
                Row(
                    Modifier.fillMaxWidth().padding(Ara.margin),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.ota_banner_title, updateTag),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            stringResource(if (updateStatus == "READY") R.string.ota_banner_ready else R.string.ota_banner_found),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Spacer(Modifier.width(Ara.sm))
                    Button(onClick = openSettings) {
                        Text(stringResource(if (updateStatus == "READY") R.string.install_update else R.string.ota_banner_action))
                    }
                }
            }
        }
        if (expiringDocs.isNotEmpty()) item(span = full) {
            AraGlassSurface(shape = Ara.card, raised = false) {
                Column(Modifier.fillMaxWidth().padding(Ara.margin), verticalArrangement = Arrangement.spacedBy(Ara.sm)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Ara.sm)) {
                        Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.error)
                        Text(stringResource(R.string.expiring_soon_title), style = MaterialTheme.typography.titleMedium)
                    }
                    val now = System.currentTimeMillis()
                    expiringDocs.forEach { doc ->
                        val days = ai.tahadeab.aravision.core.common.DocumentIntelligence.daysUntil(doc.expiryEpochMs ?: now, now)
                        val badge = if (days <= 0L) stringResource(R.string.expiring_overdue)
                        else stringResource(R.string.expiring_days_left, days.toInt())
                        TextButton(onClick = { open(doc.id) }, modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(doc.title, maxLines = 1, modifier = Modifier.weight(1f))
                                Spacer(Modifier.width(Ara.sm))
                                Text(badge, color = if (days <= 7L) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }
        item(span = full) {
            Column(verticalArrangement = Arrangement.spacedBy(Ara.sm)) {
                AraSectionHeader(stringResource(R.string.home_quick)) {
                    TextButton(onClick=tools){Text(stringResource(R.string.home_more))}
                }
                val shortcuts = listOf(
                    Triple(R.string.book, bookIcon, { scan(1, false) }),
                    Triple(R.string.batch, batchIcon, { scan(3, false) }),
                    Triple(R.string.studio_id, Icons.Default.Person, { scan(5, false) }),
                    Triple(R.string.studio_restore, Icons.Default.Star, { scan(9,true) }),
                    Triple(R.string.merge_docs, Icons.Default.Add, { editor(true) }),
                    Triple(R.string.studio_sign, Icons.Default.Edit, sign),
                    Triple(R.string.studio_compress, receiptIcon, compress),
                    Triple(R.string.studio_translation, translateIcon, { translate=true })
                )
                val count = if (config.screenWidthDp / scale < 330) 2 else 4
                shortcuts.chunked(count).forEach { group ->
                    Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(Ara.sm)) {
                        group.forEach { (title, icon, action) ->
                            AraToolCard(stringResource(title), icon, Modifier.weight(1f).fillMaxHeight(), action, null)
                        }
                    }
                }
            }
        }
        item(span = full) {
            AraSectionHeader(stringResource(R.string.home_recent)) {
                TextButton(onClick = library) { Text(stringResource(R.string.all_items)) }
            }
        }
        when {
            failed -> item(span = full) { AraErrorState(stringResource(R.string.error_db),
                stringResource(R.string.home_retry), retry) }
            loading -> item(span = full) { AraLoadingState(stringResource(R.string.loading)) }
            recent.isEmpty() -> item(span = full) {
                AraGlassSurface(raised = false) {
                    if (search.isBlank()) Column(Modifier.fillMaxWidth().padding(12.dp),horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally) {
                        AraGlassSurface(shape=Ara.capsule) { Icon(scanIcon,null,Modifier.padding(10.dp)) }
                        AraEmptyState(stringResource(R.string.empty), stringResource(R.string.home_hint))
                        AraPrimaryButton(stringResource(R.string.first_scan),onClick=startScan)
                    }
                    else Text(stringResource(R.string.nothing), Modifier.padding(Ara.margin))
                }
            }
            else -> items(recent, key = { it.id }) { doc ->
                val cover by produceState<PageEntity?>(null, dao, doc) {
                    value = try { dao.cover(doc.id) } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Exception) { null }
                }
                val path = cover?.let { it.processedPath ?: it.originalPath }
                val type = when (path?.substringAfterLast('.')?.lowercase()) {
                    "jpg", "jpeg" -> "JPEG"
                    "png" -> "PNG"
                    "webp" -> "WebP"
                    else -> null
                }
                val timestamp = date.format(Date(doc.updatedAt))
                AraDocumentCard(doc.title, listOfNotNull(catalog.summary(doc.id), if (type == null) timestamp else
                    stringResource(R.string.home_metadata, "\u2066$type\u2069", "\u2068$timestamp\u2069")).joinToString(" · "), modifier = Modifier.testTag("recent-document"), action={
                        Surface(shape=Ara.capsule,color=MaterialTheme.colorScheme.primaryContainer){
                            Text(stringResource(R.string.studio_local),Modifier.padding(6.dp),style=MaterialTheme.typography.labelSmall)
                        }
                    }, thumbnail = {
                    when {
                        privateMode -> Icon(Icons.Default.Lock, null)
                        path != null -> Picture(path, 160)
                        else -> Icon(Icons.Default.List, null)
                    }
                }) { open(doc.id) }
            }
        }
    }
}

// Monochrome 24dp paths use the host card tint in both themes.
private fun glyph(name: String, draw: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit) =
    ImageVector.Builder(name, Ara.icon, Ara.icon, 24f, 24f).apply {
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
            strokeLineCap = androidx.compose.ui.graphics.StrokeCap.Round,
            strokeLineJoin = androidx.compose.ui.graphics.StrokeJoin.Round) { draw() }
    }.build()

internal val scanIcon = glyph("Scan") {
    moveTo(3f, 8f); verticalLineTo(4f); horizontalLineTo(8f)
    moveTo(16f, 4f); horizontalLineTo(21f); verticalLineTo(8f)
    moveTo(3f, 16f); verticalLineTo(20f); horizontalLineTo(8f)
    moveTo(16f, 20f); horizontalLineTo(21f); verticalLineTo(16f)
    moveTo(3f, 12f); horizontalLineTo(21f)
}

internal val photoIcon = glyph("Photo") {
    moveTo(3f, 4f); horizontalLineTo(21f); verticalLineTo(20f); horizontalLineTo(3f); close()
    moveTo(3f, 17f); lineTo(8f, 12f); lineTo(11f, 15f); lineTo(16f, 10f); lineTo(21f, 15f)
    moveTo(8f, 8f); horizontalLineTo(8.4f)
}

internal val bookIcon = glyph("Book") {
    moveTo(12f, 6f); quadTo(7f, 3f, 2f, 5f); verticalLineTo(19f)
    quadTo(7f, 17f, 12f, 20f); quadTo(17f, 17f, 22f, 19f)
    verticalLineTo(5f); quadTo(17f, 3f, 12f, 6f); verticalLineTo(20f)
}

internal val batchIcon = glyph("Batch") {
    moveTo(7f, 3f); horizontalLineTo(20f); verticalLineTo(17f); horizontalLineTo(7f); close()
    moveTo(3f, 7f); verticalLineTo(21f); horizontalLineTo(16f)
    moveTo(10f, 8f); horizontalLineTo(17f)
    moveTo(10f, 12f); horizontalLineTo(15f)
}

internal val receiptIcon = glyph("Receipt") {
    moveTo(5f, 3f); horizontalLineTo(19f); verticalLineTo(21f)
    lineTo(15.5f, 18f); lineTo(12f, 21f); lineTo(8.5f, 18f); lineTo(5f, 21f); close()
    moveTo(9f, 8f); horizontalLineTo(15f)
    moveTo(9f, 12f); horizontalLineTo(13f)
}

private val translateIcon = glyph("Translate") {
    moveTo(2f,5f); lineTo(14f,5f); moveTo(8f,2f); lineTo(8f,5f)
    moveTo(12f,5f); lineTo(9f,11f); lineTo(3f,16f)
    moveTo(5f,8f); lineTo(7f,11f); lineTo(11f,14f)
    moveTo(12f,21f); lineTo(17f,9f); lineTo(22f,21f)
    moveTo(14f,17f); lineTo(20f,17f)
}

internal val wordIcon = glyph("WordDocx") {
    moveTo(4f, 3f); horizontalLineTo(15f); lineTo(20f, 8f); verticalLineTo(21f); horizontalLineTo(4f); close()
    moveTo(7f, 10f); lineTo(9f, 17f); lineTo(12f, 12f); lineTo(15f, 17f); lineTo(17f, 10f)
}

internal val longImageIcon = glyph("LongImage") {
    moveTo(7f, 2f); horizontalLineTo(17f); verticalLineTo(22f); horizontalLineTo(7f); close()
    moveTo(7f, 9f); horizontalLineTo(17f)
    moveTo(7f, 15f); horizontalLineTo(17f)
    moveTo(10f, 5.5f); horizontalLineTo(14f)
    moveTo(10f, 12f); horizontalLineTo(14f)
    moveTo(10f, 18.5f); horizontalLineTo(14f)
}

internal val pageNumberIcon = glyph("PageNumber") {
    moveTo(5f, 3f); horizontalLineTo(19f); verticalLineTo(21f); horizontalLineTo(5f); close()
    moveTo(9f, 7f); horizontalLineTo(15f)
    moveTo(9f, 11f); horizontalLineTo(15f)
    moveTo(12f, 15f); verticalLineTo(19f)
    moveTo(10.5f, 16.2f); lineTo(12f, 15f)
}

internal val qrIcon = glyph("QrCode") {
    moveTo(3f, 3f); horizontalLineTo(9f); verticalLineTo(9f); horizontalLineTo(3f); close()
    moveTo(15f, 3f); horizontalLineTo(21f); verticalLineTo(9f); horizontalLineTo(15f); close()
    moveTo(3f, 15f); horizontalLineTo(9f); verticalLineTo(21f); horizontalLineTo(3f); close()
    moveTo(14f, 14f); horizontalLineTo(16f); moveTo(18f, 14f); horizontalLineTo(21f)
    moveTo(14f, 18f); horizontalLineTo(18f); moveTo(19f, 18f); verticalLineTo(21f)
}

internal val compressIcon = glyph("CompressPdf") {
    moveTo(4f, 4f); lineTo(10f, 10f); moveTo(6f, 10f); horizontalLineTo(10f); verticalLineTo(6f)
    moveTo(20f, 4f); lineTo(14f, 10f); moveTo(18f, 10f); horizontalLineTo(14f); verticalLineTo(6f)
    moveTo(4f, 20f); lineTo(10f, 14f); moveTo(6f, 14f); horizontalLineTo(10f); verticalLineTo(18f)
    moveTo(20f, 20f); lineTo(14f, 14f); moveTo(18f, 14f); horizontalLineTo(14f); verticalLineTo(18f)
}

internal val unlockIcon = glyph("UnlockPdf") {
    moveTo(5f, 11f); horizontalLineTo(19f); verticalLineTo(21f); horizontalLineTo(5f); close()
    moveTo(8f, 11f); verticalLineTo(7f); quadTo(8f, 3f, 12f, 3f); quadTo(15f, 3f, 15.8f, 6f)
    moveTo(12f, 15f); verticalLineTo(17f)
}

internal val mergeIcon = glyph("MergePdf") {
    moveTo(4f, 5f); lineTo(10f, 12f); lineTo(4f, 19f)
    moveTo(20f, 5f); lineTo(14f, 12f); lineTo(20f, 19f)
    moveTo(12f, 4f); verticalLineTo(20f)
}

internal val imagesToPdfIcon = glyph("ImagesToPdf") {
    moveTo(3f, 5f); horizontalLineTo(15f); verticalLineTo(17f); horizontalLineTo(3f); close()
    moveTo(18f, 8f); horizontalLineTo(21f); verticalLineTo(20f); horizontalLineTo(8f)
    moveTo(3f, 14f); lineTo(7f, 10f); lineTo(10f, 13f); lineTo(12f, 11f); lineTo(15f, 14f)
}

internal val diffIcon = glyph("DocDiff") {
    moveTo(3f, 4f); horizontalLineTo(10f); verticalLineTo(20f); horizontalLineTo(3f); close()
    moveTo(14f, 4f); horizontalLineTo(21f); verticalLineTo(20f); horizontalLineTo(14f); close()
    moveTo(6.5f, 9f); verticalLineTo(13f); moveTo(4.5f, 11f); horizontalLineTo(8.5f)
    moveTo(15.5f, 11f); horizontalLineTo(19.5f)
}

internal val ledgerIcon = glyph("ReceiptLedger") {
    moveTo(3f, 4f); horizontalLineTo(21f); verticalLineTo(20f); horizontalLineTo(3f); close()
    moveTo(3f, 9f); horizontalLineTo(21f)
    moveTo(3f, 14.5f); horizontalLineTo(21f)
    moveTo(9.5f, 9f); verticalLineTo(20f)
    moveTo(15.5f, 9f); verticalLineTo(20f)
}

internal val askAiIcon = glyph("AskAiLibrary") {
    moveTo(4f, 5f); horizontalLineTo(20f); verticalLineTo(15f); horizontalLineTo(9f); lineTo(4f, 19f); close()
    moveTo(12f, 8f); lineTo(13f, 10f); lineTo(15f, 11f); lineTo(13f, 12f); lineTo(12f, 14f)
    lineTo(11f, 12f); lineTo(9f, 11f); lineTo(11f, 10f); close()
}
