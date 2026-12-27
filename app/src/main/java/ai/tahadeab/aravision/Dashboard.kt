package ai.tahadeab.aravision

import android.content.SharedPreferences
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.launch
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
        DateFormat.getDateInstance(DateFormat.MEDIUM, locale)
    }
    val draft by produceState(false, context) {
        value = withContext(Dispatchers.IO) { File(context.noBackupFilesDir, "drafts/current.json").isFile }
    }
    val matches by androidx.compose.runtime.key(search) { produceState<Set<String>>(emptySet(),search,dao) {
        if(search.isNotBlank()) {
            dao.findText(search).collect { value=it.toSet() }
        } else value=emptySet()
    } }
    val scope = rememberCoroutineScope()
    var starred by rememberSaveable { mutableStateOf(false) }
    val visible = remember(documents) { documents.filterNot { it.trashed || it.archived } }
    val recent = remember(visible, search, starred, catalog, matches) {
        visible.asSequence().filter { (!starred || it.favorite) &&
            (it.id in matches || it.title.contains(search.trim(), true) ||
                catalog.summary(it.id)?.contains(search.trim(),true)==true) }
            .sortedByDescending { prefs.getLong("opened-${it.id}", it.updatedAt) }
            .take(6).toList()
    }
    val previews by produceState<Map<String, DocumentPreview>>(emptyMap(), dao, recent) {
        value = if (recent.isEmpty()) emptyMap() else try {
            dao.previewsFor(recent.map { it.id }).associateBy { it.documentId }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { emptyMap() }
    }
    val scale = LocalDensity.current.fontScale
    val columns = if (config.screenWidthDp >= 600 && scale < 1.5f) 2 else 1
    val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    val editor = rememberOrganizer()
    val sign=rememberPdfPicker(true)
    val compress=rememberCompression()
    var translate by remember { mutableStateOf(false) }
    var askLibrary by remember { mutableStateOf(false) }
    val expiringDocs = remember(visible) {
        val now = System.currentTimeMillis()
        visible.filter { ai.tahadeab.aravision.core.common.DocumentIntelligence.isExpiringWithin(it.expiryEpochMs, 60L, now) }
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
    val actions = linkedMapOf(
        "ocr" to Tool(R.string.studio_ocr, Icons.Default.Search, library),
        "restore" to Tool(R.string.studio_restore, photoIcon) { scan(9, true) },
        "merge" to Tool(R.string.merge_docs, mergeIcon) { editor(true) },
        "translate" to Tool(R.string.studio_translation, translateIcon) { translate = true },
        "ask" to Tool(R.string.v2_ask, askAiIcon) { askLibrary = true },
        "book" to Tool(R.string.book, bookIcon) { scan(1, false) },
        "batch" to Tool(R.string.batch, batchIcon) { scan(3, false) },
        "id" to Tool(R.string.studio_id, Icons.Default.Person) { scan(5, false) },
        "sign" to Tool(R.string.studio_sign, Icons.Default.Edit, sign),
        "compress" to Tool(R.string.studio_compress, receiptIcon, compress)
    )
    var shortcuts by remember(prefs) {
        mutableStateOf(prefs.getString("home_shortcuts", null)?.split(",")?.distinct()
            ?.filter { it in actions }?.takeIf { it.size == 4 } ?: actions.keys.take(4))
    }
    var customize by rememberSaveable { mutableStateOf(false) }
    if (customize) {
        var chosen by remember { mutableStateOf(shortcuts) }
        AlertDialog(onDismissRequest = { customize = false }, title = { Text(stringResource(R.string.v2_choose_four)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    actions.forEach { (key, tool) ->
                        val selected = key in chosen
                        Row(Modifier.fillMaxWidth().heightIn(min = Ara.target)
                            .clickable(enabled = selected || chosen.size < 4) {
                                chosen = if (selected) chosen - key else chosen + key
                            }, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(selected, null, enabled = selected || chosen.size < 4)
                            Spacer(Modifier.width(Ara.sm))
                            Text(stringResource(tool.name))
                        }
                    }
                }
            }, confirmButton = {
                TextButton(enabled = chosen.size == 4, onClick = {
                    shortcuts = chosen
                    prefs.edit().putString("home_shortcuts", chosen.joinToString(",")).apply()
                    customize = false
                }) { Text(stringResource(R.string.save)) }
            }, dismissButton = { TextButton({ customize = false }) { Text(stringResource(R.string.close)) } })
    }
    LazyVerticalGrid(GridCells.Fixed(columns), Modifier.fillMaxSize(), state = scroll,
        contentPadding = PaddingValues(Ara.margin), horizontalArrangement = Arrangement.spacedBy(Ara.gap),
        verticalArrangement = Arrangement.spacedBy(Ara.gap)) {
        item(span = full) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Ara.gap)) {
                Image(painterResource(R.drawable.mark), null, Modifier.size(Ara.badge).background(Ara.ink, Ara.field))
                Text(stringResource(R.string.product_name), Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge)
                AraIconButton(askAiIcon, stringResource(R.string.v2_ask)) { askLibrary = true }
            }
        }
        item(span = full) { AraSearchField(search, stringResource(R.string.studio_find), onChange = { query.value=it }) }
        if (search.isBlank()) item(span = full) {
            Column {
                Button(startScan, Modifier.fillMaxWidth().heightIn(min = Ara.scan), shape = Ara.card) {
                    Icon(scanIcon, null)
                    Spacer(Modifier.width(Ara.sm))
                    Text(stringResource(R.string.home_scan), style = MaterialTheme.typography.titleSmall)
                }
                Row(Modifier.fillMaxWidth()) {
                    listOf(Tool(R.string.import_photos, photoIcon) { scan(0, true) },
                        Tool(R.string.import_files, Icons.Default.List, importFiles)).forEach { tool ->
                        TextButton(tool.action, Modifier.weight(1f), contentPadding = PaddingValues(Ara.xs)) {
                            Icon(tool.icon, null, Modifier.size(Ara.inset))
                            Spacer(Modifier.width(Ara.xs))
                            Text(stringResource(tool.name), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
        if (draft) item(span = full) {
            AraSecondaryButton(stringResource(R.string.resume_draft)) { scan(0, false) }
        }
        if (search.isBlank()) item(span = full) {
            Column {
                AraSectionHeader(stringResource(R.string.home_quick)) {
                    AraIconButton(Icons.Default.Edit, stringResource(R.string.v2_customize)) { customize = true }
                    TextButton(onClick=tools){ Text(stringResource(R.string.home_more)) }
                }
                val count = if (config.screenWidthDp / scale < 330) 2 else 4
                shortcuts.chunked(count).forEach { group ->
                    Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(Ara.sm)) {
                        group.forEach { key ->
                            val tool = actions.getValue(key)
                            AraToolCard(stringResource(tool.name), tool.icon, Modifier.weight(1f).fillMaxHeight(), tool.action)
                        }
                    }
                    if (count == 2) Spacer(Modifier.height(Ara.sm))
                }
            }
        }
        item(span = full) {
            AraSectionHeader(stringResource(if (starred) R.string.starred else R.string.home_recent)) {
                IconToggleButton(starred, { starred = it }) {
                    Icon(Icons.Default.Star, stringResource(if (starred) R.string.v2_all_documents else R.string.v2_show_favorites))
                }
                TextButton(onClick = library) { Text(stringResource(R.string.all_items)) }
            }
        }
        when {
            failed -> item(span = full) { AraErrorState(stringResource(R.string.error_db),
                stringResource(R.string.home_retry), retry) }
            loading -> item(span = full) { AraLoadingState(stringResource(R.string.loading)) }
            recent.isEmpty() -> item(span = full) {
                AraGlassSurface(raised = false) {
                    if (search.isBlank() && !starred) AraEmptyState(stringResource(R.string.empty), stringResource(R.string.home_hint))
                    else Text(stringResource(R.string.nothing), Modifier.padding(Ara.margin))
                }
            }
            else -> items(recent, key = { it.id }) { doc ->
                val preview = previews[doc.id]
                val path = preview?.coverPath
                val metadata = listOfNotNull(preview?.let { stringResource(R.string.v2_page_total, it.pageCount) },
                    date.format(Date(doc.updatedAt))).joinToString(" · ")
                AraDocumentCard(doc.title, metadata, modifier = Modifier.testTag("recent-document"), action = {
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        AraIconButton(if (doc.favorite) Icons.Default.Star else Icons.Default.MoreVert,
                            stringResource(R.string.v2_document_actions)) { menu = true }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.v2_open_document)) },
                                onClick = { menu = false; open(doc.id) })
                            DropdownMenuItem(text = { Text(stringResource(if (doc.favorite) R.string.v2_unfavorite_action
                                else R.string.v2_favorite_action)) }, onClick = {
                                menu = false
                                scope.launch {
                                    try { dao.setFavorite(doc.id, !doc.favorite) }
                                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                    catch (_: Exception) { android.widget.Toast.makeText(context, R.string.unavailable,
                                        android.widget.Toast.LENGTH_LONG).show() }
                                }
                            })
                        }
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

internal val translateIcon = glyph("Translate") {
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

internal val sortIcon = glyph("Sort") {
    moveTo(3f, 5f); horizontalLineTo(21f); verticalLineTo(7f); horizontalLineTo(3f); close()
    moveTo(3f, 11f); horizontalLineTo(16f); verticalLineTo(13f); horizontalLineTo(3f); close()
    moveTo(3f, 17f); horizontalLineTo(11f); verticalLineTo(19f); horizontalLineTo(3f); close()
}
internal val gridIcon = glyph("Grid") {
    for (x in listOf(3f, 13f)) for (y in listOf(3f, 13f)) {
        moveTo(x, y); lineTo(x + 8f, y); lineTo(x + 8f, y + 8f); lineTo(x, y + 8f); close()
    }
}
internal val filterIcon = glyph("Filter") {
    moveTo(3f, 4f); lineTo(21f, 4f); lineTo(21f, 6f); lineTo(13f, 14f)
    lineTo(13f, 20f); lineTo(11f, 21f); lineTo(11f, 14f); lineTo(3f, 6f); close()
}
