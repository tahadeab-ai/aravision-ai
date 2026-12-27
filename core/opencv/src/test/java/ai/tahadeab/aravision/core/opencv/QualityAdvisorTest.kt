package ai.tahadeab.aravision.core.opencv

import org.junit.Assert.*
import org.junit.Test

class QualityAdvisorTest {
    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    @Test
    fun sharpHighContrastPageIsSharp() {
        val w = 64
        val h = 64
        val pixels = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            // Crisp alternating dark/mid stripes simulate sharp printed text lines.
            if ((y / 2) % 2 == 0 && x in 8 until 56) argb(30, 30, 30) else argb(215, 215, 215)
        }
        val report = QualityAdvisor.analyze(pixels, w, h)
        assertFalse("Expected not blurry, got blurScore=${report.blurScore}", report.isBlurry)
        assertFalse("Expected no glare, got glareRatio=${report.glareRatio}", report.hasGlare)
        assertFalse("Expected not low light, got luma=${report.meanLuminance}", report.isLowLight)
        assertTrue(report.isSharp)
    }

    @Test
    fun flatBlurredPageIsFlaggedBlurry() {
        val w = 64
        val h = 64
        val pixels = IntArray(w * h) { argb(160, 160, 160) }
        val report = QualityAdvisor.analyze(pixels, w, h)
        assertTrue(report.isBlurry)
        assertEquals(0.0, report.blurScore, 0.001)
    }

    @Test
    fun overexposedPageFlagsGlare() {
        val w = 64
        val h = 64
        val pixels = IntArray(w * h) { idx ->
            if (idx < w * h / 2) argb(255, 255, 255) else argb(140, 140, 140)
        }
        val report = QualityAdvisor.analyze(pixels, w, h)
        assertTrue(report.hasGlare)
        assertTrue(report.glareRatio >= 0.45)
    }

    @Test
    fun darkPageFlagsLowLight() {
        val w = 64
        val h = 64
        val pixels = IntArray(w * h) { argb(20, 20, 20) }
        val report = QualityAdvisor.analyze(pixels, w, h)
        assertTrue(report.isLowLight)
        assertTrue(report.meanLuminance < 30.0)
    }

    @Test fun localizedClippingAndShadowsAreDistinctFromWhitePaper() {
        val paper = QualityAdvisor.lighting(IntArray(256) { if (it % 5 == 0) 20 else 255 })
        assertFalse(paper.shadow)
        assertFalse(paper.localizedGlare)
        val shadow = QualityAdvisor.lighting(IntArray(256) { if (it < 64) 80 else 210 })
        assertTrue(shadow.shadow)
        assertFalse(shadow.localizedGlare)
        val reflection = QualityAdvisor.lighting(IntArray(256) { if (it < 64) 255 else 170 })
        assertFalse(reflection.shadow)
        assertTrue(reflection.localizedGlare)
        assertEquals(.25,reflection.clipping,.001)
    }
}
