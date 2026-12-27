package ai.tahadeab.aravision

import ai.tahadeab.aravision.workspaceString as stringResource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
internal fun LibraryToolbar(
    title: Int, count: Int, grid: Boolean, toggleGrid: () -> Unit,
    order: LibraryOrder?, sort: (LibraryOrder?) -> Unit,
    newFolder: (() -> Unit)?, importFiles: () -> Unit, select: () -> Unit,
    location: (Int) -> Unit, vault: Boolean, toggleVault: () -> Unit, ask: () -> Unit
) {
    var menu by remember { mutableIntStateOf(0) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Ara.xs)) {
            Text(stringResource(title), Modifier.testTag("library-title"), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.count, count), Modifier.testTag("library-count"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box {
            AraIconButton(sortIcon, stringResource(R.string.v2_sort)) { menu = 1 }
            DropdownMenu(menu == 1, { menu = 0 }) {
                listOf(LibraryOrder.DATE to R.string.sort_new, null to R.string.v2_recently_opened,
                    LibraryOrder.NAME to R.string.sort_az, LibraryOrder.SIZE to R.string.sort_size).forEach { (mode, label) ->
                    DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = { sort(mode); menu = 0 },
                        trailingIcon = { if (mode == order) Icon(Icons.Default.Check, null) })
                }
            }
        }
        AraIconButton(if (grid) Icons.Default.List else gridIcon,
            stringResource(if (grid) R.string.list_view else R.string.grid_view), onClick = toggleGrid)
        Box {
            AraIconButton(Icons.Default.Add, stringResource(R.string.v2_add)) { menu = 2 }
            DropdownMenu(menu == 2, { menu = 0 }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.import_files)) }, onClick = { menu = 0; importFiles() })
                if (newFolder != null) DropdownMenuItem(text = { Text(stringResource(R.string.org_new)) },
                    onClick = { menu = 0; newFolder() })
            }
        }
        Box {
            AraIconButton(Icons.Default.MoreVert, stringResource(R.string.v2_more)) { menu = 3 }
            DropdownMenu(menu == 3, { menu = 0 }) {
                listOf(R.string.select_docs to select, R.string.v2_ask to ask,
                    R.string.archive_docs to { location(1) }, R.string.trash_docs to { location(2) },
                    (if (vault) R.string.vault_lock else R.string.vault_title) to toggleVault).forEach { (label, action) ->
                    DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = { menu = 0; action() })
                }
            }
        }
    }
}

@Composable
internal fun LibraryTabs(active: Int, folders: Boolean, activeFilter: Boolean, filter: () -> Unit, change: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().testTag("library-filters"), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
            listOf(R.string.sc_all, R.string.starred, R.string.v2_folders).take(if (folders) 3 else 2)
                .forEachIndexed { index, label ->
                    val selected = active == index
                    Surface(Modifier.weight(if (index == 0) .7f else 1.15f).clip(Ara.field)
                        .selectable(selected, role = Role.Tab) { change(index) },
                        color = if (selected) c.primaryContainer else c.background,
                        contentColor = if (selected) c.onPrimaryContainer else c.onSurfaceVariant) {
                        Box(Modifier.heightIn(min = Ara.target), contentAlignment = Alignment.Center) {
                            Text(stringResource(label), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
        }
        IconButton(onClick = filter) {
            Icon(filterIcon, stringResource(R.string.v2_filters), tint = if (activeFilter) c.primary else c.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LibraryFilters(
    collection: String, types: List<String>, fileType: String?, changedDays: Int, sizeBand: Int,
    close: () -> Unit, apply: (String, String?, Int, Int) -> Unit
) {
    var category by rememberSaveable { mutableStateOf(collection) }
    var format by rememberSaveable { mutableStateOf(fileType) }
    var days by rememberSaveable { mutableIntStateOf(changedDays) }
    var size by rememberSaveable { mutableIntStateOf(sizeBand) }
    AraBottomSheet(close) {
        AraSectionHeader(stringResource(R.string.v2_filters)) {
            TextButton({ apply("all", null, 0, 0) }) { Text(stringResource(R.string.v2_reset)) }
        }
        Text(stringResource(R.string.v2_collection), style = MaterialTheme.typography.labelLarge)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Ara.sm)) {
            listOf("all" to R.string.sc_all, "expiring" to R.string.sc_expiring, "receipt" to R.string.sc_receipts,
                "id-passport" to R.string.sc_ids, "contract" to R.string.sc_contracts, "invoice" to R.string.sc_invoices,
                "academic" to R.string.sc_academic, "medical" to R.string.sc_medical).forEach { (key, label) ->
                FilterChip(category == key, { category = key }, { Text(stringResource(label)) })
            }
        }
        if (types.isNotEmpty()) {
            Text(stringResource(R.string.v2_file_type), style = MaterialTheme.typography.labelLarge)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Ara.sm)) {
                types.forEach { type ->
                    FilterChip(type == format, { format = if (type == format) null else type }, { Text(type) })
                }
            }
        }
        Text(stringResource(R.string.v2_modified), style = MaterialTheme.typography.labelLarge)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Ara.sm)) {
            listOf(7 to R.string.v2_week, 30 to R.string.v2_month).forEach { (n, label) ->
                FilterChip(days == n, { days = if (days == n) 0 else n }, { Text(stringResource(label)) })
            }
        }
        Text(stringResource(R.string.sort_size), style = MaterialTheme.typography.labelLarge)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Ara.sm)) {
            listOf(1 to R.string.v2_small, 2 to R.string.v2_large).forEach { (n, label) ->
                FilterChip(size == n, { size = if (size == n) 0 else n }, { Text(stringResource(label)) })
            }
        }
        Button({ apply(category, format, days, size) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(R.string.save))
        }
    }
}
