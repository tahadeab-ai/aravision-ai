package ai.tahadeab.aravision

import ai.tahadeab.aravision.workspaceString as stringResource
import ai.tahadeab.aravision.core.database.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

internal data class Catalog(
    val folders: List<Folder> = emptyList(),
    val location: Map<String,String> = emptyMap(),
    val tags: Map<String,List<String>> = emptyMap()
) {
    val byId = folders.associateBy { it.id }
    fun summary(id: String) = listOfNotNull(
        byId[location[id]]?.name,
        tags[id]?.joinToString(" ") { "#$it" }
    ).joinToString(" · ").ifBlank { null }

    fun path(folder: Folder) = generateSequence(folder) { byId[it.parent] }
        .take(folders.size).map { it.name }.toList().asReversed().joinToString(" / ")
}

internal fun catalogFlow(dao: OrganizationDao?) = if (dao == null) flowOf(Catalog()) else
    combine(dao.folders(), dao.placements(), dao.labels()) { folders, places, labels ->
        Catalog(folders, places.associate { it.documentId to it.folderId },
            labels.groupBy({ it.documentId }, { it.tag }))
    }

internal fun globPrefix(value: String) = value.replace("[","[[]").replace("*","[*]").replace("?","[?]") + "*"

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FolderControls(
    dao: OrganizationDao, catalog: Catalog, branch: String, selection: Set<String>,
    copying: Boolean, navigate: (String) -> Unit, done: () -> Unit,
    createRequested: Boolean = false, consumed: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val current = catalog.byId[branch]
    var action by remember { mutableIntStateOf(0) }
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    fun show(label: Int, initial: String = "") {
        input = initial
        error = false
        action = label
    }
    LaunchedEffect(createRequested) {
        if (createRequested) {
            show(R.string.org_new)
            consumed()
        }
    }
    fun submit(destination: String = "") {
        if (busy) return
        busy = true
        scope.launch {
            try {
                when (action) {
                    R.string.org_new -> dao.create(branch, input)
                    R.string.org_rename -> dao.renameFolder(branch, input)
                    R.string.org_move -> dao.move(selection.toList(), destination)
                    R.string.org_tags -> dao.replaceTags(selection.toList(), input)
                }
                action = 0
                done()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = true }
            finally { busy = false }
        }
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Ara.xs)) {
        if (selection.isEmpty()) {
            if (current != null) {
                TextButton({ navigate(current.parent) }) { Text("↑ " + catalog.path(current)) }
                TextButton({ show(R.string.org_rename, current.name) }) { Text(stringResource(R.string.org_rename)) }
            }
            AraGlassSurface(shape = Ara.capsule, raised = false) {
                TextButton({ show(R.string.org_new) }) { Text("+ " + stringResource(R.string.org_new)) }
            }
            catalog.folders.filter { it.parent == branch }.forEach { child ->
                FilledTonalButton({ navigate(child.id) }) { Text(child.name) }
            }
        } else {
            TextButton({ show(R.string.org_move) }, enabled = !copying) { Text(stringResource(R.string.org_move)) }
            TextButton({
                show(R.string.org_tags, catalog.tags[selection.singleOrNull()].orEmpty().joinToString(", "))
            }, enabled = !copying) { Text(stringResource(R.string.org_tags)) }
        }
    }
    if (action == 0) return
    val moving = action == R.string.org_move
    AlertDialog(onDismissRequest = { if (!busy) action = 0 },
        title = { Text(stringResource(action)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (moving) {
                    TextButton({ submit() }, enabled = !busy) { Text(stringResource(R.string.org_root)) }
                    catalog.folders.forEach {
                        TextButton({ submit(it.id) }, enabled = !busy) { Text(catalog.path(it)) }
                    }
                } else {
                    if (action == R.string.org_tags) Text(stringResource(R.string.org_hint))
                    OutlinedTextField(input, { input = it; error = false }, modifier = Modifier.testTag("folder-input"), singleLine = true, enabled = !busy,
                        label = { Text(stringResource(action)) })
                }
                if (error) Text(stringResource(R.string.org_invalid), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            if (!moving) TextButton({ submit() }, enabled = !busy) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton({ action = 0 }, enabled = !busy) { Text(stringResource(R.string.close)) } })
}
