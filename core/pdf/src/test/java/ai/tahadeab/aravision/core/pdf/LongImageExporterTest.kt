package ai.tahadeab.aravision.core.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LongImageExporterTest {
    @Test
    fun computesSafeLayoutAndPreventsOomHeight() {
        val normal = LongImageExporter.computeLayout(
            dimensions = listOf(1000 to 1400, 1000 to 1400),
            targetWidth = 1080,
            maxTotalHeight = 16000,
            gapPx = 16,
        )
        assertEquals(1080, normal.width)
        assertEquals(2, normal.pageHeights.size)
        assertTrue(normal.totalHeight in 2900..3100)

        val giant = LongImageExporter.computeLayout(
            dimensions = List(25) { 1000 to 1500 },
            targetWidth = 1080,
            maxTotalHeight = 12000,
            maxPixels = 12_000_000L,
            gapPx = 16,
        )
        assertTrue("Total height must be capped", giant.totalHeight <= 12500)
        assertTrue("Total pixels must stay bounded", giant.width.toLong() * giant.totalHeight <= 13_000_000L)
    }
}
