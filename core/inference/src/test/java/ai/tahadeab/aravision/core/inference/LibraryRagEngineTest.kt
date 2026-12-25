package ai.tahadeab.aravision.core.inference

import org.junit.Assert.*
import org.junit.Test

class LibraryRagEngineTest {
    private val sampleChunks = listOf(
        LibraryRagEngine.PageChunk("doc-1", "Passport Scan", 0, "Republic passport expiry date 2029-05-12 holder Ahmed."),
        LibraryRagEngine.PageChunk("doc-2", "Electricity Bill", 1, "Monthly invoice total 420 USD due date 2026-11-30."),
    )

    @Test
    fun buildConversationalPromptIncludesBoundedHistory() {
        val citations = LibraryRagEngine.rankChunks("invoice total", sampleChunks, topK = 2)
        assertTrue(citations.isNotEmpty())
        val longHistory = listOf(
            LibraryRagEngine.ChatTurn("user", "First old turn " + "x".repeat(200)),
            LibraryRagEngine.ChatTurn("assistant", "Second old turn " + "y".repeat(200)),
            LibraryRagEngine.ChatTurn("user", "What is the electricity bill total?"),
            LibraryRagEngine.ChatTurn("assistant", "The bill total is 420 USD."),
            LibraryRagEngine.ChatTurn("user", "When is it due?"),
        )
        val prompt = LibraryRagEngine.buildConversationalPrompt(
            question = "And what about the document title?",
            citations = citations,
            history = longHistory,
            maxTurns = 3,
            maxHistoryChars = 160,
        )
        assertFalse("Oldest turn should be excluded by maxTurns=3", prompt.contains("First old turn"))
        assertTrue(prompt.contains("Recent conversation:"))
        assertTrue(prompt.contains("[Electricity Bill · p.2]"))
        assertTrue(prompt.contains("And what about the document title?"))
    }

    @Test
    fun arabicConversationalPromptUsesArabicHeaders() {
        val citations = LibraryRagEngine.rankChunks("expiry passport", sampleChunks, topK = 1)
        val prompt = LibraryRagEngine.buildConversationalPrompt(
            question = "ما تاريخ انتهاء الجواز؟",
            citations = citations,
            history = listOf(LibraryRagEngine.ChatTurn("user", "افتح جواز السفر")),
        )
        assertTrue(prompt.contains("سياق المحادثة السابقة:"))
        assertTrue(prompt.contains("المستخدم: افتح جواز السفر"))
        assertTrue(prompt.contains("السؤال: ما تاريخ انتهاء الجواز؟"))
    }

    @Test
    fun askConversationalAbstainsWhenNoEvidenceMatches() {
        val result = LibraryRagEngine.askConversational(
            question = "quantum physics black hole formula",
            chunks = sampleChunks,
            history = listOf(LibraryRagEngine.ChatTurn("user", "hello")),
            vlmReady = false,
        )
        assertTrue(result.citations.isEmpty())
        assertEquals("", result.answer)
        assertFalse(result.usedVlm)
        assertTrue(result.needsVlmDownload)
    }
}
