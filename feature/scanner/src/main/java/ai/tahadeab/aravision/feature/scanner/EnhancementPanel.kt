package ai.tahadeab.aravision.feature.scanner

import ai.tahadeab.aravision.core.opencv.*
import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlin.math.roundToInt

@Composable
internal fun EnhancementPanel(r:Review,source:Bitmap?,enabled:Boolean,
                              change:(Review,Boolean)->Unit,checkpoint:()->Unit) {
    val past=remember(r.shot.file){mutableStateListOf<Review>()}
    val future=remember(r.shot.file){mutableStateListOf<Review>()}
    var dragging by remember(r.shot.file){mutableStateOf(false)}
    var index by remember {mutableIntStateOf(-1)}
    fun push(){
        if(past.size>=40) past.removeAt(0)
        past.add(r)
        future.clear()
    }
    fun apply(next:Review){
        if(next!=r){push();change(next,true)}
    }
    val thumbs=remember(source){mutableStateMapOf<Preset,Bitmap>()}
    val quality by produceState<QualityAdvisor.QualityReport?>(null, source) {
        value = if (source == null) null else withContext(Dispatchers.Default) {
            runCatching { QualityAdvisor.analyzeBitmap(source) }.getOrNull()
        }
    }
    LaunchedEffect(source){
        if(source==null)return@LaunchedEffect
        try {
            val small=withContext(Dispatchers.Default){
                val scale=112f/maxOf(source.width,source.height)
                Bitmap.createScaledBitmap(source,maxOf(1,(source.width*scale).roundToInt()),
                    maxOf(1,(source.height*scale).roundToInt()),true)
            }
            for(p in Preset.entries) thumbs[p]=enhance(small,p)
        } catch(e:CancellationException){throw e}
        catch(_:OutOfMemoryError){thumbs.clear()}
    }
    val names=listOf(R.string.original,R.string.tone_doc,R.string.gray,R.string.tone_adaptive,
        R.string.tone_auto,R.string.tone_binary,R.string.tone_erase_ink)
    val controls=listOf(R.string.tone_light,R.string.tone_contrast,R.string.tone_saturation,
        R.string.tone_sharp,R.string.tone_noise,R.string.tone_shadow,R.string.tone_warmth)
    val t=r.tune
    val values=listOf(t.light,t.contrast,t.saturation,t.sharp,t.noise,t.shadows,t.warmth)
    Surface(Modifier.fillMaxWidth().padding(horizontal=10.dp),shape=MaterialTheme.shapes.large,
        color=MaterialTheme.colorScheme.surface.copy(alpha=.58f),
        border=BorderStroke(1.dp,MaterialTheme.colorScheme.outlineVariant.copy(alpha=.6f))){
        Column {
            quality?.let { report ->
                val badgeText = when {
                    report.hasGlare -> R.string.quality_glare
                    report.isLowLight -> R.string.quality_low_light
                    report.hasShadow -> R.string.capture_shadow
                    report.isBlurry -> R.string.quality_blurry
                    else -> R.string.quality_sharp
                }
                val isWarn = !report.isSharp
                Surface(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    shape = MaterialTheme.shapes.small,
                    color = if (isWarn) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
                    else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                ) {
                    Text(
                        stringResource(badgeText),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isWarn) MaterialTheme.colorScheme.onErrorContainer
                        else MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(6.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                for(p in listOf(Preset.ORIGINAL,Preset.AUTO,Preset.MAGIC_COLOR,Preset.GRAYSCALE,Preset.BINARY,Preset.BW_HIGH_CONTRAST,Preset.ERASE_HANDWRITING)){
                    val active=p==r.preset && (p!=Preset.ORIGINAL || t==Tune())
                    Surface(onClick={apply(r.copy(preset=p,tune=if(p==Preset.ORIGINAL) Tune() else t))},
                        enabled=enabled,shape=MaterialTheme.shapes.medium,
                        modifier=Modifier.semantics { selected=active },
                        border=if(active) BorderStroke(1.dp,androidx.compose.ui.graphics.Color(0xFF38DDED)) else null,
                        color=if(active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface){
                        Column(Modifier.padding(5.dp),horizontalAlignment=Alignment.CenterHorizontally){
                            Box(Modifier.size(74.dp,42.dp)){
                                thumbs[p]?.let { Image(it.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop) }
                            }
                            Text(stringResource(names[p.ordinal]),style=MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState())){
                TextButton(enabled=enabled,onClick={index=if(index<0)0 else -1}){Text(stringResource(R.string.tone_adjust))}
                TextButton(enabled=enabled && past.isNotEmpty(),onClick={future.add(r);change(past.removeAt(past.lastIndex),true)}){Text(stringResource(R.string.tone_undo))}
                TextButton(enabled=enabled && future.isNotEmpty(),onClick={past.add(r);change(future.removeAt(future.lastIndex),true)}){Text(stringResource(R.string.tone_redo))}
                TextButton(enabled=enabled,onClick={apply(r.copy(preset=Preset.ORIGINAL,tune=Tune()))}){Text(stringResource(R.string.tone_reset))}
            }
            if(index>=0){
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    controls.forEachIndexed { i,label ->
                        FilterChip(index==i,{index=i},{Text(stringResource(label))},enabled=enabled)
                    }
                }
                Row(Modifier.padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically){
                    val label=stringResource(controls[index])
                    Slider(values[index].toFloat(),{ value ->
                        if(!dragging){push();dragging=true}
                        val n=value.roundToInt()
                        val next=when(index){
                            0->t.copy(light=n)
                            1->t.copy(contrast=n)
                            2->t.copy(saturation=n)
                            3->t.copy(sharp=n)
                            4->t.copy(noise=n)
                            5->t.copy(shadows=n)
                            else->t.copy(warmth=n)
                        }
                        change(r.copy(tune=next),false)
                    },Modifier.weight(1f).semantics { contentDescription=label },enabled=enabled,
                        valueRange=if(index in 3..5) 0f..100f else -100f..100f,
                        onValueChangeFinished={dragging=false;checkpoint()})
                    Text(values[index].toString(),Modifier.width(40.dp))
                }
            }
        }
    }
}
