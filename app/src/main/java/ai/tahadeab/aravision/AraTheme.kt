package ai.tahadeab.aravision

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*

object Ara {
    val xs = 4.dp
    val sm = 8.dp
    val gap = 12.dp
    val margin = 16.dp
    val inset = 20.dp
    val icon = 24.dp
    val section = 32.dp
    val badge = 40.dp
    val target = 48.dp
    val scan = 56.dp
    val hairline = 1.dp
    val lift = 4.dp
    val small = RoundedCornerShape(sm)
    val field = RoundedCornerShape(gap)
    val card = RoundedCornerShape(margin)
    val panel = RoundedCornerShape(inset)
    val sheet = RoundedCornerShape(icon)
    val capsule = RoundedCornerShape(section)
    val indigo = Color(0xFF6366F1)
    val violet = Color(0xFF8B5CF6)
    val cyan = Color(0xFF38BDF8)
    val success = Color(0xFF16A34A)
    val warning = Color(0xFFF59E0B)
    val error = Color(0xFFDC2626)
    val ink = Color(0xFF101828)
    const val press = 120
    const val select = 180
    const val enter = 240
}

private val shapes = Shapes(Ara.small, Ara.field, Ara.card, Ara.panel, Ara.sheet)

private fun palette(dark: Boolean): ColorScheme {
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val primary = if (dark) Color(0xFF8298FF) else Color(0xFF315BE8)
    val onPrimary = if (dark) Ara.ink else Color.White
    val paper = if (dark) Color(0xFF171D2B) else Color.White
    val canvas = if (dark) Color(0xFF0D111C) else Color(0xFFF4F6FA)
    val layer = if (dark) Color(0xFF222A3A) else Color(0xFFEDF1F7)
    val text = if (dark) Color(0xFFF4F6FC) else Ara.ink
    val muted = if (dark) Color(0xFFA6B0C3) else Color(0xFF515E75)
    val accent = if (dark) Color(0xFFB3C1FF) else Color(0xFF2445B5)
    val wash = if (dark) Color(0xFF24335A) else Color(0xFFE4EAFF)
    return base.copy(
        primary = primary, onPrimary = onPrimary, primaryContainer = wash, onPrimaryContainer = accent,
        secondary = accent, onSecondary = onPrimary, secondaryContainer = wash, onSecondaryContainer = accent,
        tertiary = if (dark) Color(0xFFC2BBFF) else Color(0xFF5045B9), onTertiary = onPrimary,
        tertiaryContainer = wash, onTertiaryContainer = accent, surfaceTint = primary,
        background = canvas, onBackground = text, surface = paper, onSurface = text,
        surfaceVariant = layer, onSurfaceVariant = muted, surfaceContainerLowest = paper,
        surfaceContainerLow = paper, surfaceContainer = paper, surfaceContainerHigh = layer,
        surfaceContainerHighest = layer, surfaceBright = paper, surfaceDim = canvas,
        outline = muted, outlineVariant = if (dark) Color(0xFF343E52) else Color(0xFFDCE3ED),
        error = if (dark) Color(0xFFFFB4AB) else Color(0xFFB42318),
        inversePrimary = if (dark) Color(0xFF315BE8) else Color(0xFFB3C1FF),
        inverseSurface = text, inverseOnSurface = canvas
    )
}

internal val araLight = palette(false)
internal val araDark = palette(true)

private fun type(family: FontFamily): Typography {
    fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
        TextStyle(fontFamily = family, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)
    val bold = FontWeight.SemiBold
    return Typography(
        displayLarge = style(36, 46, bold), displayMedium = style(32, 42, bold),
        displaySmall = style(30, 40, bold), headlineLarge = style(28, 38, bold),
        headlineMedium = style(26, 36, bold), headlineSmall = style(24, 34, bold),
        titleLarge = style(22, 32, bold), titleMedium = style(18, 28, bold),
        titleSmall = style(16, 24, bold), bodyLarge = style(16, 26),
        bodyMedium = style(14, 22), bodySmall = style(13, 20),
        labelLarge = style(15, 24, bold), labelMedium = style(14, 22, bold),
        labelSmall = style(12, 20)
    )
}

private val english = type(FontFamily(Font(R.font.inter)))
private val arabic = type(FontFamily(Font(R.font.plex_ar), Font(R.font.plex_ar_bold, FontWeight.SemiBold)))

@Composable
fun AraTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) araDark else araLight,
        typography = if (LocalLayoutDirection.current == LayoutDirection.Rtl) arabic else english,
        shapes = shapes, content = content
    )
}
