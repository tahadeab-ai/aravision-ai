package ai.tahadeab.aravision

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

@Composable
fun AraActionCard(
    title: String, icon: ImageVector, modifier: Modifier = Modifier, detail: String? = null,
    selected: Boolean = false, enabled: Boolean = true, onClick: () -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val c = MaterialTheme.colorScheme
    AraGlassSurface(modifier.feedback(source, Ara.card), Ara.card, raised = true, selected = selected) {
        Column(Modifier.fillMaxWidth().heightIn(min = Ara.target).clip(Ara.card)
            .clickable(source, LocalIndication.current, enabled, role = Role.Button, onClick = onClick)
            .semantics { this.selected = selected }.alpha(if (enabled) 1f else .5f)
            .padding(horizontal = Ara.sm, vertical = Ara.gap), horizontalAlignment=Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Ara.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(Ara.badge)
                    .background(remember(c.primaryContainer,c.surfaceVariant) { Brush.linearGradient(listOf(c.primaryContainer, c.surfaceVariant)) }, Ara.field)
                    .padding(Ara.sm), tint = c.onPrimaryContainer)
                if (selected) {
                    Spacer(Modifier.weight(1f))
                    Icon(Icons.Default.Check, null)
                }
            }
            Text(title, style = MaterialTheme.typography.titleSmall,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                textAlign=androidx.compose.ui.text.style.TextAlign.Center) }
        }
    }
}

@Composable
fun AraFolderCard(title: String, metadata: String, icon: ImageVector, modifier: Modifier = Modifier,
                  selected: Boolean = false, onClick: () -> Unit) = AraActionCard(title, icon, modifier, metadata, selected = selected, onClick = onClick)

@Composable
fun AraToolCard(title: String, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit,detail:String?=null) {
    AraGlassSurface(modifier, shape=Ara.card,raised=false) {
        Column(Modifier.fillMaxWidth().clickable(role=Role.Button,onClick=onClick).sizeIn(minWidth = Ara.target, minHeight = Ara.target).padding(horizontal=4.dp,vertical=10.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Ara.sm)) {
            Icon(icon, null, Modifier.size(Ara.icon), tint = MaterialTheme.colorScheme.primary)
            Text(title, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                style = MaterialTheme.typography.labelMedium.copy(
                    lineBreak = androidx.compose.ui.text.style.LineBreak.Heading))
            if(detail!=null) Text(detail,style=MaterialTheme.typography.labelSmall,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AraDocumentCard(title: String, metadata: String, thumbnail: @Composable () -> Unit,
                    modifier: Modifier = Modifier, grid: Boolean = false, selected: Boolean = false,
                    action: (@Composable () -> Unit)? = null, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier.fillMaxWidth().clip(Ara.card).combinedClickable(role = Role.Button, onLongClick = onLongClick, onClick = onClick)
        .semantics { this.selected = selected }, shape = Ara.card,
        color = if (selected) colors.primaryContainer else colors.surface,
        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface) {
        val preview: @Composable () -> Unit = {
            Box((if (grid) Modifier.fillMaxWidth().height(128.dp) else Modifier.size(Ara.target, Ara.scan))
                .clip(Ara.small).background(colors.surfaceVariant), contentAlignment = Alignment.Center) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { thumbnail() }
                if (grid && action != null) Surface(Modifier.align(Alignment.TopEnd), shape = CircleShape) { action() }
            }
        }
        val details: @Composable () -> Unit = {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(
                textDirection = androidx.compose.ui.text.style.TextDirection.Content),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(metadata, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (grid) Column(Modifier.padding(Ara.gap), verticalArrangement = Arrangement.spacedBy(Ara.xs)) {
            preview()
            details()
        } else Row(Modifier.padding(Ara.gap), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Ara.sm)) {
            preview()
            Column(Modifier.weight(1f)) { details() }
            action?.invoke()
        }
    }
}

@Composable
fun AraSearchField(value: String, label: String, enabled: Boolean = true, error: String? = null,
                   fieldModifier: Modifier = Modifier, onSearch: (() -> Unit)? = null,
                   onChange: (String) -> Unit) {
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    AraGlassSurface(Modifier.fillMaxWidth(), shape=Ara.card, raised=false) {
        OutlinedTextField(value, onChange, fieldModifier.fillMaxWidth(),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { onSearch?.invoke() ?: focus.clearFocus() }), enabled = enabled, singleLine = true,
            label = { Text(label) }, leadingIcon = { Icon(Icons.Default.Search, null) },
            isError = error != null, supportingText = error?.let { { Text(it) } }, shape = Ara.card,
            colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Color.Transparent))
    }
}

@Composable
fun AraFilterChip(title: String, selected: Boolean, enabled: Boolean = true,
                  modifier: Modifier = Modifier, onClick: () -> Unit) {
    FilterChip(selected, onClick, { Text(title) }, modifier.heightIn(min = Ara.target), enabled = enabled,
        leadingIcon = if (selected) { { Icon(Icons.Default.Check, null) } } else null)
}

@Composable
fun AraSegmentedControl(labels: List<String>, index: Int, onSelect: (Int) -> Unit) {
    AraGlassSurface(raised = false) {
        Row(Modifier.selectableGroup().horizontalScroll(rememberScrollState()).padding(Ara.xs)) {
            labels.forEachIndexed { i, title ->
                val active = i == index
                val c = MaterialTheme.colorScheme
                Box(Modifier.sizeIn(minWidth = Ara.target, minHeight = Ara.target).clip(Ara.field)
                    .background(if (active) c.primaryContainer else Color.Transparent)
                    .selectable(active, role = Role.Tab) { onSelect(i) }.padding(horizontal = Ara.gap),
                    contentAlignment = Alignment.Center) {
                    Text(title, style = if (active) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
fun AraSectionHeader(title: String, action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        action()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AraTopBar(title: String, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }, actions = actions)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AraBottomSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismiss, containerColor = Color.Transparent, dragHandle = null) {
        AraGlassSurface(Modifier.fillMaxWidth(), Ara.sheet) {
            Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
                .padding(Ara.inset), content = content)
        }
    }
}

@Composable
fun AraDialog(title: String, message: String, confirm: String, cancel: String,
              onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(onDismiss, { AraPrimaryButton(confirm, onClick = onConfirm) },
        dismissButton = { AraSecondaryButton(cancel, onClick = onDismiss) },
        title = { Text(title) }, text = { Text(message) }, shape = Ara.sheet)
}

@Composable
fun AraEmptyState(title: String, message: String) {
    Column(Modifier.padding(Ara.margin)) {
        AraSectionHeader(title)
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun AraErrorState(message: String, retry: String, onRetry: () -> Unit) {
    Column(Modifier.padding(Ara.margin).semantics { liveRegion = LiveRegionMode.Polite }) {
        Text(message, Modifier.semantics { error(message) }, color = MaterialTheme.colorScheme.error)
        AraSecondaryButton(retry, onClick = onRetry)
    }
}

@Composable
fun AraProgressIndicator(progress: Float?) {
    if (progress == null) CircularProgressIndicator()
    else {
        val value by animateFloatAsState(progress.coerceIn(0f, 1f), tween(Ara.enter), label = "progress")
        LinearProgressIndicator(progress = { value })
    }
}

@Composable
fun AraLoadingState(label: String) {
    Row(Modifier.padding(Ara.margin).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Ara.gap)) {
        AraProgressIndicator(null)
        Text(label)
    }
}
