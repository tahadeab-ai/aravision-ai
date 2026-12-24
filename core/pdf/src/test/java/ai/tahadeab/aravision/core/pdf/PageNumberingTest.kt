package ai.tahadeab.aravision.core.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageNumberingTest {
    @Test
    fun formatsLabelsAndPositions() {
        val optsTotal = PageNumbering.Options(
            position = PageNumbering.Position.BOTTOM_CENTER,
            format = PageNumbering.Format.NUMBER_OF_TOTAL,
            startAt = 1,
        )
        assertEquals("1 / 5", PageNumbering.formatLabel(0, 5, optsTotal))
        assertEquals("5 / 5", PageNumbering.formatLabel(4, 5, optsTotal))

        val optsSingle = optsTotal.copy(format = PageNumbering.Format.NUMBER_ONLY, startAt = 3)
        assertEquals("3", PageNumbering.formatLabel(0, 4, optsSingle))
        assertEquals("6", PageNumbering.formatLabel(3, 4, optsSingle))

        val left = PageNumbering.computeX(595f, 30f, PageNumbering.Position.BOTTOM_LEFT, 36f)
        val center = PageNumbering.computeX(595f, 30f, PageNumbering.Position.BOTTOM_CENTER, 36f)
        val right = PageNumbering.computeX(595f, 30f, PageNumbering.Position.BOTTOM_RIGHT, 36f)
        assertTrue(left < center && center < right)
        assertEquals(36f, left, 0.01f)
        assertEquals(529f, right, 0.01f)
    }
}
