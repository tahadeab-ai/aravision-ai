package ai.tahadeab.aravision

import android.graphics.Bitmap
import android.view.WindowInsets
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Rule
import org.junit.Test

/** Runs after the main navigation suite on the disposable API 31 emulator. */
class AdaptiveLayoutTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun verifyViewport() {
        val runner = InstrumentationRegistry.getInstrumentation()
        val ctx = runner.targetContext
        check(ctx.packageName.endsWith(".emulator"))
        val profile = requireNotNull(InstrumentationRegistry.getArguments().getString("profile"))
        val prefs = ctx.getSharedPreferences("workspace", 0)
        val config = ui.activity.resources.configuration
        when (profile) {
            "narrow" -> check(config.screenWidthDp in 305..335)
            "note" -> check(config.screenWidthDp in 395..420)
            "large" -> check(config.fontScale >= 1.45f)
            "tablet" -> check(config.smallestScreenWidthDp >= 600)
            else -> error("Unknown viewport")
        }
        fun capture(name: String) {
            ui.waitForIdle()
            runner.uiAutomation.waitForIdle(250, 5000)
            val bitmap = requireNotNull(runner.uiAutomation.takeScreenshot())
            try {
                val folder = File(ctx.getExternalFilesDir(null), "adaptive").apply { mkdirs() }
                File(folder, "$profile-$name.png").outputStream().use {
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
            } finally { bitmap.recycle() }
        }
        ui.waitUntil(15000) { ui.onAllNodesWithTag("nav-Home").fetchSemanticsNodes().isNotEmpty() }
        for ((language, theme) in listOf(2 to 1, 1 to 2)) {
            ui.runOnIdle { prefs.edit().putInt("language",language).putInt("theme",theme).apply() }
            val buttons = listOf("Home","Library","Tools","Settings").map {
                ui.onNodeWithTag("nav-$it").assertIsDisplayed().assertHasClickAction().fetchSemanticsNode().boundsInRoot
            }
            for (i in buttons.indices) for (j in 0 until i) check(!buttons[i].overlaps(buttons[j]))
            ui.onNodeWithText("AraVision AI").assertIsDisplayed()
            capture(if (language == 1) "ar-dark" else "en-light")
        }
        ui.onNodeWithTag("nav-Library").performClick()
        val search = ui.onNodeWithTag("library-search")
        search.assertIsDisplayed().performClick()
        search.performTextInput("2026")
        search.assertIsFocused().assertTextContains("2026")
        if (profile == "note") {
            val decor = ui.activity.window.decorView
            ui.waitUntil(10000) {
                ui.runOnUiThread { decor.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true }
            }
            search.assertIsDisplayed()
            capture("keyboard")
        }
    }
}
