package ai.tahadeab.aravision.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentDiffTest {
    @Test
    fun computesLcsAdditionsAndRemovals() {
        val oldDoc = "Line 1\nOld line\nLine 3"
        val newDoc = "Line 1\nNew line\nLine 3\nExtra"
        val diff = DocumentDiff.compare(oldDoc, newDoc)
        assertEquals(2, diff.summary.unchanged)
        assertEquals(2, diff.summary.added)
        assertEquals(1, diff.summary.removed)
        assertTrue(diff.lines.any { it.kind == DocumentDiff.Kind.REMOVED && it.text == "Old line" })
        assertTrue(diff.lines.any { it.kind == DocumentDiff.Kind.ADDED && it.text == "Extra" })
    }
}
