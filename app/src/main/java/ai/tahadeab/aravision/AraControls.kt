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
import dev.chrisbanes.haze.*
import androidx.compose.ui.geometry.Offset
import android.app.ActivityManager
import android.os.Build

private val LocalGlass = staticCompositionLocalOf<HazeState?> { null }

@Composable
internal fun AmbientMeshBackground(dark:Boolean,content:@Composable ()->Unit) {
    val context=LocalContext.current
    val enabled=remember(context.applicationContext) {
        Build.VERSION.SDK_INT>=31 && context.getSystemService(ActivityManager::class.java)?.isLowRamDevice==false
    }
    val haze=rememberHazeState(blurEnabled=enabled)
    val canvas=MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxSize().background(canvas),propagateMinConstraints=true) {
        Box(Modifier.matchParentSize().then(if(enabled) Modifier.hazeSource(haze) else Modifier)
            .drawWithCache {
                fun glow(x:Float,y:Float,color:Color)=Brush.radialGradient(
                    listOf(color.copy(alpha=if(dark) .06f else .045f),color.copy(alpha=0f)),
                    Offset(size.width*x,size.height*y),size.maxDimension*.56f)
                val lights=listOf(glow(.02f,.02f,Ara.violet),glow(.95f,.2f,Ara.cyan),
                    glow(.12f,.85f,Ara.indigo),glow(.98f,.94f,Ara.cyan))
                onDrawBehind { drawRect(canvas); lights.forEach { drawRect(it) } }
            })
        CompositionLocalProvider(LocalGlass provides if(enabled) haze else null,
            LocalContentColor provides MaterialTheme.colorScheme.onBackground) { content() }
    }
}

@Composable
fun AraGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = Ara.panel,
    raised: Boolean = true,
    selected: Boolean = false,
    backdrop: (@Composable BoxScope.() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val haze=LocalGlass.current
    val c=MaterialTheme.colorScheme
    val dark=c.background.luminance()<.4f
    val base=if(selected)c.primaryContainer else c.surface
    if (!raised && backdrop == null) {
        Surface(modifier = modifier, shape = shape, color = base,
            contentColor = if (selected) c.onPrimaryContainer else c.onSurface, content = content)
        return
    }
    val edge=if(selected)c.primary else c.outlineVariant
    val sheen=remember(edge,dark) {
        Brush.linearGradient(listOf(Color.White.copy(alpha=if(dark).32f else .65f),
            Color.Transparent,edge.copy(alpha=.25f)))
    }
    val tint=remember(base,dark,haze) {
        val opacity=if(dark) .97f else .96f
        Brush.linearGradient(listOf(base.copy(alpha=opacity),base.copy(alpha=opacity-.06f)))
    }
    Box(modifier.shadow(if(raised) Ara.lift else 0.dp,shape,ambientColor=Ara.indigo,
        spotColor=Ara.indigo).clip(shape).border(1.dp,sheen,shape),propagateMinConstraints=true) {
        if(backdrop!=null) Box(Modifier.matchParentSize(),content=backdrop)
        val blur=if(haze!=null && raised) Modifier.hazeEffect(state=haze) {
            backgroundColor=c.background
            blurRadius=18.dp
            noiseFactor=0f
        } else Modifier
        val finish=blur.background(tint)
        Box(finish,propagateMinConstraints=true) {
            // Never nest effects backed by the same source (for example the
            // scan button inside navigation). Descendants retain the glass tint.
            CompositionLocalProvider(LocalGlass provides null,
                LocalContentColor provides if (selected) c.onPrimaryContainer else c.onSurface) {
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
    AraGlassSurface(shape = CircleShape,raised=false) {
        FilledIconButton(onClick, Modifier.size(Ara.scan).background(remember {
                Brush.linearGradient(listOf(Ara.cyan,Ara.indigo,Ara.violet)) },CircleShape).feedback(source, CircleShape),
            colors=IconButtonDefaults.filledIconButtonColors(containerColor=Color.Transparent),
            enabled = enabled, interactionSource = source) {
            Canvas(Modifier.size(Ara.icon).semantics { contentDescription = label }) {
                val unit = size.width / 24
                val stroke = 2 * unit
                for (i in 0..3) rotate(i * 90f) {
                    drawLine(Color.White, androidx.compose.ui.geometry.Offset(2*unit, 8*unit),
                        androidx.compose.ui.geometry.Offset(2*unit, 2*unit), stroke, StrokeCap.Round)
                    drawLine(Color.White, androidx.compose.ui.geometry.Offset(2*unit, 2*unit),
                        androidx.compose.ui.geometry.Offset(8*unit, 2*unit), stroke, StrokeCap.Round)
                }
                drawLine(Color.White, androidx.compose.ui.geometry.Offset(4*unit, 12*unit),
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
        WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).imePadding().padding(vertical = Ara.xs),
        contentAlignment = Alignment.Center) {
        val showText = maxWidth >= 360.dp && LocalDensity.current.fontScale <= 1.1f
        val narrow = maxWidth < 264.dp
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (narrow) AraFloatingActionButton(scan, onClick = onScan)
            AraGlassSurface(Modifier.widthIn(max = 480.dp).padding(horizontal = if (narrow) 0.dp else Ara.sm),
                shape = Ara.capsule) {
                Row(Modifier.fillMaxWidth().selectableGroup().horizontalScroll(rememberScrollState())
                    .padding(vertical = Ara.xs), verticalAlignment = Alignment.CenterVertically,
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

@Composable
internal fun GlassWorkspace(content:@Composable ()->Unit) {
    AmbientMeshBackground(MaterialTheme.colorScheme.background.luminance()<.4f) {
        AraGlassSurface(Modifier.fillMaxSize(),raised=false,content=content)
    }
}
