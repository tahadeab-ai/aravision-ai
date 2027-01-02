package ai.tahadeab.aravision

import org.junit.Assert.*
import org.junit.Test

class RelatedSearchTest {
    @Test fun requiresDistinctSupportedAlternatives() {
        val first = "a" to .75
        assertEquals("a", relatedWinner(listOf(first, "b" to .4, "a" to .74)))
        assertNull(relatedWinner(listOf(first, "b" to .71)))
        assertNull(relatedWinner(listOf(first, "a" to .1)))
        assertNull(relatedWinner(listOf("a" to .44, "b" to .1)))
        assertNull(relatedWinner(listOf(first, "b" to Double.NaN)))
    }

    @Test fun exactReferencesStayLexical() {
        assertTrue(conceptQuery("تاريخ الفاتورة"))
        assertFalse(conceptQuery("فاتورة ١٢٣"))
        assertFalse(conceptQuery("INV-123"))
        assertFalse(conceptQuery("^invoice"))
    }
}
