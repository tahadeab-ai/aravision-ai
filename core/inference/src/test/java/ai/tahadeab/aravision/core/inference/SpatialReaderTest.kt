package ai.tahadeab.aravision.core.inference

import ai.tahadeab.aravision.core.inference.OfflineText.Line
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SpatialReaderTest {
    private val labels = setOf("Total", "المبلغ")

    private fun box(text: String, x: Int, y: Int = 0) = Line(text, x, y, x + 40, y + 20)

    @Test fun repeatedLabelsAndReversedColumnsUsePositionRegardlessOfIteratorOrder() {
        val words = listOf(
            box("TOTAL:", 0), box("101", 150), box("Total", 200), box("202", 350),
            box("303", 0, 80), box("المبلغ：", 150, 80), box("404", 200, 80), box("المبلغ", 350, 80)
        )
        val expected = setOf(0 to "101", 200 to "202", 150 to "303", 350 to "404")
        for (input in listOf(words, words.reversed(), words.shuffled(kotlin.random.Random(47)))) {
            val pairs = SpatialReader.pair(input, labels)
            assertEquals(4, pairs.size)
            assertEquals(expected, pairs.map { it.label.left to it.value.text }.toSet())
        }
    }

    @Test fun ambiguousMalformedAndDistantBoxesDoNotProduceGuesses() {
        val label = box("Total", 100)
        val invalid = listOf(
            box("negative", -3), box("empty", 150).copy(right = 150),
            box("inverted", 150).copy(bottom = -1), box(" ", 190), box("far", 800)
        )
        assertTrue(SpatialReader.pair(invalid + label, labels).isEmpty())
        assertTrue(SpatialReader.pair(listOf(label, box("a", 30), box("b", 170)), labels).isEmpty())
        assertTrue(SpatialReader.pair(listOf(label, box("a", 100, 25), box("b", 100, 50)), labels).isEmpty())
        assertTrue(SpatialReader.pair(listOf(label, box("a", 180), box("المبلغ", 260)), labels).isEmpty())
    }

    @Test fun stackedValuesNeverCrossAnInterveningHeader() {
        val first = box("Total", 0)
        val second = box("المبلغ", 0, 25)
        val value = box("545", 0, 54)
        assertEquals(listOf(SpatialReader.Match(second, value)),
            SpatialReader.pair(listOf(value, second, first), labels))
    }

    @Test fun denseInputIsBoundedBeforeInference() {
        val words = List(256) { i -> listOf(box("Total", 0, i * 80), box(i.toString(), 80, i * 80)) }.flatten()
        val pairs = SpatialReader.pair(words, labels)
        assertEquals(256, pairs.size)
        assertTrue(pairs.all { it.label.top == it.value.top })
        assertThrows(IllegalArgumentException::class.java) {
            SpatialReader.pair(words + box("overflow", 0), labels)
        }
    }
}
