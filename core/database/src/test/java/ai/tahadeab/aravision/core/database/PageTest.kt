package ai.tahadeab.aravision.core.database

import org.junit.Assert.*
import org.junit.Test

class PageTest {
    private val page = PageEntity("p", "d", 0, "original.jpg")

    @Test fun defaults() {
        assertEquals("PENDING", page.embeddingStatus)
        assertTrue(listOf(page.ocrText, page.ocrConfidence, page.aiStructuredJson,
            page.visualCaption, page.processedByModel).all { it == null })
    }
    @Test(expected = IllegalArgumentException::class)
    fun protectSource() { page.copy(processedPath = page.originalPath) }

    @Test(expected = IllegalArgumentException::class)
    fun invalidStatus() { page.copy(embeddingStatus = "UNKNOWN") }
}
