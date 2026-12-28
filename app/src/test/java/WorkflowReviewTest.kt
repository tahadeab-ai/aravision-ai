package ai.tahadeab.aravision

import org.junit.Assert.*
import org.junit.Test

class WorkflowReviewTest {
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
}
