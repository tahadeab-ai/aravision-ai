package ai.tahadeab.aravision

import ai.tahadeab.aravision.workspaceString as stringResource
import ai.tahadeab.aravision.core.database.DocumentEntity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Search the whole active library. A single selected title keeps the main tool compact. */
@Composable
internal fun DocumentChoice(
    docs: List<DocumentEntity>, selected: String?, enabled: Boolean = true,
    choose: (DocumentEntity) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val current = docs.firstOrNull { it.id == selected }
    OutlinedButton({ open = true }, enabled = enabled && docs.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
        Text(current?.title ?: stringResource(R.string.wf_select_doc), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    if (!open) return
    var query by rememberSaveable { mutableStateOf("") }
    val matches = remember(query,docs) { docs.filter { it.title.contains(query.trim(),ignoreCase=true) } }
    AlertDialog(onDismissRequest = { open = false }, title = { Text(stringResource(R.string.wf_select_doc)) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                OutlinedTextField(query,{ query = it },singleLine = true,modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.find)) })
                Text(stringResource(R.string.count, matches.size),modifier = Modifier.padding(vertical = Ara.sm))
                LazyColumn(Modifier.fillMaxWidth().height(260.dp)) {
                    items(matches, key = { it.id }) { doc ->
                        Row(Modifier.fillMaxWidth().heightIn(min = Ara.target)
                            .selectable(doc.id == selected,role = Role.RadioButton) { open = false; choose(doc) },
                            verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(doc.id == selected, onClick = null)
                            Spacer(Modifier.width(Ara.sm))
                            Text(doc.title, maxLines = 3,overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }, confirmButton = { TextButton({open=false}) { Text(stringResource(R.string.close)) } })
}
