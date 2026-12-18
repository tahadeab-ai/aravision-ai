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
    dao: LibraryDao, documents: List<DocumentEntity>, loading: Boolean, failed: Boolean,
    retry: () -> Unit, privateMode: Boolean, prefs: SharedPreferences,
    scroll: LazyGridState, search: String, onSearch: (String) -> Unit,
    startScan: () -> Unit, scan: (Int, Boolean) -> Unit, tools: () -> Unit,
    library: () -> Unit, open: (String) -> Unit
) {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val locale = config.locales[0]
    val date = remember(locale) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
    }
    val draft by produceState(false, context) {
        value = withContext(Dispatchers.IO) { File(context.noBackupFilesDir, "drafts/current.json").isFile }
    }
    val recent = remember(documents, search, prefs) {
        val excluded = prefs.getStringSet("trash", emptySet()).orEmpty() +
            prefs.getStringSet("archived", emptySet()).orEmpty()
        // Room already returns newest first. Never promote older starred items.
        documents.asSequence().filter { it.id !in excluded && it.title.contains(search.trim(), true) }
            .take(6).toList()
    }
    val scale = LocalDensity.current.fontScale
    val columns = if (config.screenWidthDp >= 600 && scale < 1.5f) 2 else 1
    val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    LazyVerticalGrid(GridCells.Fixed(columns), Modifier.fillMaxSize(), state = scroll,
        contentPadding = PaddingValues(Ara.margin), horizontalArrangement = Arrangement.spacedBy(Ara.gap),
        verticalArrangement = Arrangement.spacedBy(Ara.gap)) {
        item(span = full) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Ara.gap)) {
                Image(painterResource(R.drawable.mark), null, Modifier.size(Ara.badge).background(Ara.ink, Ara.field))
                Column {
                    Text(stringResource(R.string.product_name), style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary)
                    Text(stringResource(R.string.home_documents), style = MaterialTheme.typography.headlineSmall)
                }
            }
        }
        item(span = full) { AraSearchField(search, stringResource(R.string.find), onChange = onSearch) }
        item(span = full) {
            Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(Ara.gap)) {
                val tile = Modifier.weight(1f).fillMaxHeight()
                AraActionCard(stringResource(R.string.home_scan), Icons.Default.Add, tile, onClick = startScan)
                AraActionCard(stringResource(R.string.import_photos), Icons.Default.AccountBox, tile) { scan(0, true) }
            }
        }
        if (draft) item(span = full) {
            AraSecondaryButton(stringResource(R.string.resume_draft)) { scan(0, false) }
        }
        item(span = full) {
            Column(verticalArrangement = Arrangement.spacedBy(Ara.sm)) {
                AraSectionHeader(stringResource(R.string.home_quick))
                val shortcuts = listOf(
                    Triple(R.string.book, Icons.Default.DateRange, { scan(1, false) }),
                    Triple(R.string.batch, Icons.Default.List, { scan(3, false) }),
                    Triple(R.string.home_enhance, Icons.Default.Edit, { scan(0, true) }),
                    Triple(R.string.home_more, Icons.Default.Build, tools)
                )
                val count = if (config.screenWidthDp / scale < 380) 2 else 4
                shortcuts.chunked(count).forEach { group ->
                    Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(Ara.sm)) {
                        group.forEach { (title, icon, action) ->
                            AraToolCard(stringResource(title), icon, Modifier.weight(1f).fillMaxHeight(), action)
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
                    if (search.isBlank()) AraEmptyState(stringResource(R.string.empty), stringResource(R.string.home_hint))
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
                AraDocumentCard(doc.title, if (type == null) timestamp else
                    stringResource(R.string.home_metadata, type, timestamp), modifier = Modifier.testTag("recent-document"), thumbnail = {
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
