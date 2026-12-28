package ai.tahadeab.aravision

import org.junit.Assert.*
import org.junit.Test

class WorkflowReviewTest {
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
