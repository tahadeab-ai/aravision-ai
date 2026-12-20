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

import androidx.compose.ui.graphics.drawscope.rotate
import android.app.ActivityManager
import android.os.Build

@Composable
fun AraGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = Ara.panel,
    raised: Boolean = true,
    selected: Boolean = false,
    backdrop: (@Composable BoxScope.() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val capable = remember(context) {
        Build.VERSION.SDK_INT >= 31 && context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == false
    }
    val c = MaterialTheme.colorScheme
    val base = if (selected) c.primaryContainer else c.surface
    val edge = if (selected) c.primary else c.outlineVariant
    val sheen = remember(edge) {
        Brush.linearGradient(listOf(Color.White.copy(alpha = .32f), edge.copy(alpha = .85f)))
    }
    Box(modifier.shadow(if (raised) Ara.lift else 0.dp, shape).clip(shape)
        .border(Ara.hairline, sheen, shape)) {
        // Only a caller-provided static background is blurred. Children stay sharp.
        if (capable && backdrop != null) Box(Modifier.matchParentSize().blur(Ara.gap), content = backdrop)
        val finish = if (capable) Modifier.background(Brush.linearGradient(listOf(
            androidx.compose.ui.graphics.lerp(base, c.primary, .075f).copy(alpha = .94f),
            base.copy(alpha = .98f), base.copy(alpha = .90f)
        ))) else Modifier.background(base)
        Box(finish) {
            CompositionLocalProvider(LocalContentColor provides if (selected) c.onPrimaryContainer else c.onSurface) {
                content()
            }
        }
    }
}

@Composable
internal fun Modifier.feedback(source: MutableInteractionSource, shape: Shape): Modifier {
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val zoom by animateFloatAsState(if (pressed) .97f else 1f, tween(Ara.press), label = "press")
    return graphicsLayer { scaleX = zoom; scaleY = zoom }
        .then(if (focused) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
}

@Composable
fun AraPrimaryButton(label: String, enabled: Boolean = true, loading: Boolean = false, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Button(onClick, Modifier.heightIn(min = Ara.target).feedback(source, Ara.field),
        enabled = enabled && !loading, shape = Ara.field, interactionSource = source) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(Ara.inset), color = LocalContentColor.current)
            Spacer(Modifier.width(Ara.sm))
        }
        Text(label)
    }
}

@Composable
fun AraSecondaryButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(onClick, Modifier.heightIn(min = Ara.target), enabled = enabled, shape = Ara.field) {
        Text(label)
    }
}

@Composable
fun AraIconButton(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick, Modifier.size(Ara.target), enabled = enabled) { Icon(icon, label, Modifier.size(Ara.icon)) }
}

@Composable
fun AraFloatingActionButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val c = MaterialTheme.colorScheme
    AraGlassSurface(shape = CircleShape) {
        FilledIconButton(onClick, Modifier.size(Ara.scan).feedback(source, CircleShape),
            enabled = enabled, interactionSource = source) {
            Canvas(Modifier.size(Ara.icon).semantics { contentDescription = label }) {
                val unit = size.width / 24
                val stroke = 2 * unit
                for (i in 0..3) rotate(i * 90f) {
                    drawLine(c.onPrimary, androidx.compose.ui.geometry.Offset(2*unit, 8*unit),
                        androidx.compose.ui.geometry.Offset(2*unit, 2*unit), stroke, StrokeCap.Round)
                    drawLine(c.onPrimary, androidx.compose.ui.geometry.Offset(2*unit, 2*unit),
                        androidx.compose.ui.geometry.Offset(8*unit, 2*unit), stroke, StrokeCap.Round)
                }
                drawLine(c.onPrimary, androidx.compose.ui.geometry.Offset(4*unit, 12*unit),
                    androidx.compose.ui.geometry.Offset(20*unit, 12*unit), stroke, StrokeCap.Round)
            }
        }
    }
}

enum class AraDestination(val icon: ImageVector) {
    Home(Icons.Default.Home), Library(Icons.Default.List), Tools(Icons.Default.Build), Settings(Icons.Default.Settings)
}

@Composable
private fun Destination(
    item: AraDestination, current: AraDestination, label: String, showText: Boolean,
    onSelect: (AraDestination) -> Unit
) {
    val active = item == current
    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (active) c.primaryContainer else Color.Transparent,
        tween(Ara.select), label = "selection")
    val source = remember { MutableInteractionSource() }
    Column(Modifier.testTag("nav-${item.name}").sizeIn(minWidth = Ara.target, minHeight = Ara.target)
        .feedback(source, Ara.field).clip(Ara.field).background(bg)
        .selectable(active, source, LocalIndication.current, role = Role.Tab) { onSelect(item) }
        .padding(Ara.xs), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        val tint = if (active) c.onPrimaryContainer else c.onSurfaceVariant
        Icon(item.icon, if (showText) null else label, tint = tint)
        if (showText) Text(label, color = tint, style = MaterialTheme.typography.labelSmall,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun AraFloatingNavigation(
    current: AraDestination, label: (AraDestination) -> String, scan: String,
    onScan: () -> Unit, onSelect: (AraDestination) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(
        WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).imePadding().padding(vertical = Ara.sm),
        contentAlignment = Alignment.Center) {
        val showText = maxWidth >= 360.dp && LocalDensity.current.fontScale <= 1.1f
        val narrow = maxWidth < 264.dp
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (narrow) AraFloatingActionButton(scan, onClick = onScan)
            AraGlassSurface(Modifier.widthIn(max = 480.dp).padding(horizontal = if (narrow) 0.dp else Ara.sm),
                shape = Ara.capsule) {
                Row(Modifier.fillMaxWidth().selectableGroup().horizontalScroll(rememberScrollState())
                    .padding(vertical = Ara.sm), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly) {
                    AraDestination.entries.forEach {
                        if (it == AraDestination.Tools && !narrow) AraFloatingActionButton(scan, onClick = onScan)
                        Destination(it, current, label(it), showText, onSelect)
                    }
                }
            }
        }
    }
}

@Composable
fun AraNavigationRail(
    current: AraDestination, label: (AraDestination) -> String, scan: String,
    onScan: () -> Unit, onSelect: (AraDestination) -> Unit
) {
    NavigationRail(windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical)) {
        Column(Modifier.selectableGroup().verticalScroll(rememberScrollState()).padding(Ara.sm),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Ara.sm)) {
            AraFloatingActionButton(scan, onClick = onScan)
            AraDestination.entries.forEach { Destination(it, current, label(it), false, onSelect) }
        }
    }
}

@Composable
fun AraEditorToolbar(actions: @Composable RowScope.() -> Unit) {
    AraGlassSurface {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(Ara.xs),
            verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

@Composable
fun AraScannerControls(label: String, onCapture: () -> Unit, before: @Composable () -> Unit,
                       after: @Composable () -> Unit) {
    AraEditorToolbar {
        before()
        Spacer(Modifier.width(Ara.gap))
        AraFloatingActionButton(label, onClick = onCapture)
        Spacer(Modifier.width(Ara.gap))
        after()
    }
}
