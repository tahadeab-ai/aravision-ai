package ai.tahadeab.aravision

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class AraDesignTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun glassPalette(){
        check(araLight.primary==Color(0xFF5056D8))
        check(araDark.background==Color(0xFF0D111B))
        check(araDark.secondary==araDark.onSurfaceVariant && araLight.tertiary==Ara.violet)
    }

    @Test fun readableColors() {
        fun contrast(a: Color, b: Color): Float {
            val x = a.luminance()
            val y = b.luminance()
            return (maxOf(x, y) + .05f) / (minOf(x, y) + .05f)
        }
        for (c in listOf(araLight, araDark)) {
            for (bg in listOf(c.surface, c.background, c.surfaceVariant)) {
                for (fg in listOf(c.onSurface, c.onSurfaceVariant, c.error))
                    check(contrast(fg, bg) >= 4.5f)
                check(contrast(c.primary, bg) >= 3f)
            }
            check(contrast(c.secondary, c.onSecondary) >= 4.5f)
            check(contrast(c.primary, c.onPrimary) >= 4.5f)
            check(contrast(c.primaryContainer, c.onPrimaryContainer) >= 4.5f)
        }
    }

    @Test fun compactBidiNavigation() {
        val rtl = mutableStateOf(false)
        var scans = 0
        ui.setContent {
            var active by remember { mutableStateOf(AraDestination.Home) }
            CompositionLocalProvider(LocalLayoutDirection provides if (rtl.value) LayoutDirection.Rtl else LayoutDirection.Ltr,
                LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                AraTheme(rtl.value) {
                    check(androidx.compose.material3.LocalContentColor.current==MaterialTheme.colorScheme.onBackground)
                    check(MaterialTheme.colorScheme.background == (if (rtl.value) araDark else araLight).background)
                    Box(Modifier.width(320.dp)) {
                        AraFloatingNavigation(active, { it.name }, "Scan", { scans++ }) { active = it }
                    }
                }
            }
        }
        for (reverse in listOf(false, true)) {
            ui.runOnIdle { rtl.value = reverse }
            val nodes = listOf("Home", "Library", "Scan", "Tools", "Settings").map {
                ui.onNodeWithContentDescription(it).assertIsDisplayed().assertHasClickAction()
                    .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).fetchSemanticsNode().boundsInRoot
            }
            nodes.zipWithNext().forEach { (a, b) -> check(if (reverse) a.left >= b.right else a.right <= b.left) }
            ui.onNodeWithContentDescription("Scan").performClick()
            ui.onNodeWithContentDescription("Tools").performClick().assertIsSelected()
        }
        ui.runOnIdle { check(scans == 2) }
    }

    @Test fun expandedRailAndSearch() {
        ui.setContent { AraShowcase(arabic = true, dark = false, expanded = true) }
        ui.onNodeWithContentDescription("المكتبة").performClick().assertIsSelected()
        ui.onNode(hasSetTextAction()).performTextInput("missing")
        ui.onNodeWithText("تقرير Q4 2026.pdf").assertDoesNotExist()
        ui.onNode(hasSetTextAction()).performTextClearance()
        ui.onNodeWithText("تقرير Q4 2026.pdf").assertExists()
    }
}
