package ai.tahadeab.aravision

import org.junit.Assert.*
import org.junit.Test
import ai.tahadeab.aravision.core.database.PageEntity

class WorkflowReviewTest {
    @Test fun latencyUsesNearestRankOnUnsortedSamples() {
        val samples = (100L downTo 1L).toList()
        assertEquals(50L, nearestRank(samples, 50))
        assertEquals(95L, nearestRank(samples, 95))
        assertEquals(99L, nearestRank(samples, 99))
        assertEquals(9L, nearestRank(listOf(4L,9L), 95))
        assertTrue(runCatching { nearestRank(emptyList(), 50) }.isFailure)
    }

    @Test fun exportedReportKeepsBothSidesAndMarksChanges() {
        val diff = ai.tahadeab.aravision.core.common.DocumentDiff.compare("same\nold","same\nnew")
        val report = comparisonReport("a","b","summary",diff)
        assertTrue(report.startsWith("--- a\n+++ b\nsummary\n"))
        assertTrue(report.contains("- old\n") && report.contains("+ new\n") && report.contains("  same\n"))
    }

    @Test fun splitHasNoGapOrDuplicateColumnInEitherDirection() {
        for (width in listOf(2, 3, 501, 1200)) for (gutter in listOf(.25f,.5f,.75f)) {
            val left = bookColumns(width, gutter, false, 0)
            val right = bookColumns(width, gutter, false, 1)
            assertEquals((0 until width).toList(), left + right)
            assertEquals(right, bookColumns(width, gutter, true, 0))
            assertEquals(left, bookColumns(width, gutter, true, 1))
        }
    }

    @Test fun editableTextPreservesMixedScriptAndPageBreaks() {
        val input = "صفحة ١\nTotal 42\n\nصفحة ٢"
        assertEquals(input, workflowReviewText(WorkflowKind.OCR_TO_TEXT, input))
    }

    @Test fun notesKeepSourceOrderAndExcludeLowWeightLine() {
        val input = "Lecture first. Lecture second. x. Lecture third."
        assertEquals("Lecture first\nLecture second\nLecture third",
            workflowReviewText(WorkflowKind.NOTES_TO_SUMMARY, input))
    }

    @Test fun blankOrUnrelatedInputCannotProduceExport() {
        assertTrue(runCatching { workflowReviewText(WorkflowKind.OCR_TO_TEXT,"  ") }.isFailure)
        assertTrue(runCatching { workflowReviewText(WorkflowKind.ID_TO_VAULT,"private") }.isFailure)
    }

    @Test fun reviewedInputRejectsReorderingReplacementAndStaleOcr() {
        val page = PageEntity("a", "doc", 0, "a.jpg", ocrText = "before")
        val second = PageEntity("b", "doc", 1, "b.jpg")
        fun input(first: PageEntity = page, hash: Byte = 1) =
            WorkflowInput(listOf(first, second), listOf(byteArrayOf(hash), byteArrayOf(2)))
        val source = input()
        source.verify(input())
        val updated = input(page.copy(ocrText = "after"))
        source.verify(updated, listOf("after", null))
        for (stale in listOf(updated, input(hash = 3), input(page.copy(processedPath = "edit.jpg")),
            input(page.copy(position = 1)), input(page.copy(documentId = "other")),
            WorkflowInput(listOf(second, page), listOf(byteArrayOf(2), byteArrayOf(1))),
            WorkflowInput(listOf(page), listOf(byteArrayOf(1))))) {
            assertTrue(runCatching { source.verify(stale) }.exceptionOrNull() is IllegalStateException)
        }
    }
}
