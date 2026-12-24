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
    library: () -> Unit, open: (String) -> Unit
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
    if(translate) TranslationDialog { translate=false }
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
        if (draft) item(span = full) {
            AraSecondaryButton(stringResource(R.string.resume_draft)) { scan(0, false) }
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
                            AraToolCard(stringResource(title), icon, Modifier.weight(1f).fillMaxHeight(), action,
                                if(title==R.string.studio_id) stringResource(R.string.id_hint) else null)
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
