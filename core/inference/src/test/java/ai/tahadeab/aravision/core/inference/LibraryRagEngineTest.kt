package ai.tahadeab.aravision.core.inference

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryRagEngineTest {
    private val chunks = listOf(
        LibraryRagEngine.PageChunk("d1", "Car Insurance", 0, "Policy expires on 2026-12-31. Annual premium is 1850 SAR."),
        LibraryRagEngine.PageChunk("d2", "Electricity Bill", 1, "فاتورة الكهرباء شهر نوفمبر المبلغ المطلوب 420 ريال"),
        LibraryRagEngine.PageChunk("d3", "Meeting Notes", 0, "Discuss quarterly roadmap and hiring goals."),
    )

    @Test
    fun retrievesGroundedCitationsInEnglishAndArabic() {
        val en = LibraryRagEngine.ask("When does my insurance policy expire?", chunks, vlmReady = false)
        assertFalse(en.usedVlm)
        assertTrue(en.needsVlmDownload)
        assertEquals("d1", en.citations.first().documentId)
        assertEquals("[Car Insurance · p.1]", en.citations.first().label)
        assertTrue(en.answer.contains("[Car Insurance · p.1]"))

        val ar = LibraryRagEngine.ask("كم فاتورة الكهرباء؟", chunks, vlmReady = false)
        assertEquals("d2", ar.citations.first().documentId)
        assertEquals("[Electricity Bill · p.2]", ar.citations.first().label)
    }

    @Test
    fun usesVlmRunnerWhenAvailable() {
        var capturedTop: LibraryRagEngine.Citation? = null
        val res = LibraryRagEngine.ask(
            question = "فاتورة الكهرباء",
            chunks = chunks,
            vlmReady = true,
            vlmRunner = { prompt, topCitation ->
                capturedTop = topCitation
                assertTrue(prompt.contains("[Electricity Bill · p.2]"))
                "420 ريال [Electricity Bill · p.2]"
            },
        )
        assertTrue(res.usedVlm)
        assertFalse(res.needsVlmDownload)
        assertEquals("Highest-scoring citation must be passed, not first chunk", "d2", capturedTop?.documentId)
        assertEquals(2, capturedTop?.pageNumber)
        assertTrue(res.answer.contains("420 ريال"))
    }
}
