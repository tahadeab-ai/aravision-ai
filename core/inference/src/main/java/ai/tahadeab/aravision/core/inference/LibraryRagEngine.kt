package ai.tahadeab.aravision.core.inference

/**
 * Local Document RAG ("Ask Your Library") engine.
 * Combines normalized query term retrieval & snippet scoring with grounded AR/EN prompts
 * and explicit source citations ([Doc Title · p.X]).
 *
 * When `AraDegDocRuntime` weights are installed, callers may pass a `vlmRunner` lambda
 * (which enforces Single-Model-In-Memory inside AraDegDocRuntime). Otherwise, a clean
 * local extractive answer is returned with citations.
 */
object LibraryRagEngine {
    data class PageChunk(
        val documentId: String,
        val documentTitle: String,
        val pagePosition: Int,
        val text: String,
    )

    data class Citation(
        val documentId: String,
        val documentTitle: String,
        val pageNumber: Int,
        val snippet: String,
        val score: Int,
    ) {
        val label: String get() = "[$documentTitle · p.$pageNumber]"
    }

    data class RagResult(
        val answer: String,
        val citations: List<Citation>,
        val usedVlm: Boolean,
        val needsVlmDownload: Boolean,
    )

    private val stopWords = setOf(
        "the", "and", "for", "that", "this", "with", "from", "what", "when", "where", "who", "how", "are", "was", "were",
        "من", "في", "على", "إلى", "عن", "مع", "ما", "ماذا", "أين", "متى", "كيف", "هل", "هذا", "هذه",
    )

    fun queryTerms(query: String): List<String> =
        Regex("[\\p{L}\\p{N}]+")
            .findAll(query.lowercase().take(256))
            .map { it.value }
            .filter { it.length >= 2 && it !in stopWords }
            .distinct()
            .take(12)
            .toList()

    fun rankChunks(query: String, chunks: List<PageChunk>, topK: Int = 5): List<Citation> {
        val terms = queryTerms(query)
        if (terms.isEmpty() || chunks.isEmpty()) return emptyList()
        return chunks.mapNotNull { chunk ->
            val lower = chunk.text.lowercase()
            if (lower.isBlank()) return@mapNotNull null
            var score = 0
            for (term in terms) {
                var idx = lower.indexOf(term)
                while (idx >= 0) {
                    score += if (idx == 0 || !lower[idx - 1].isLetterOrDigit()) 3 else 1
                    idx = lower.indexOf(term, idx + term.length)
                }
            }
            if (score == 0) null
            else Citation(
                documentId = chunk.documentId,
                documentTitle = chunk.documentTitle,
                pageNumber = chunk.pagePosition + 1,
                snippet = buildSnippet(chunk.text, terms),
                score = score,
            )
        }
            .sortedByDescending { it.score }
            .take(topK)
    }

    private fun buildSnippet(text: String, terms: List<String>, radius: Int = 110): String {
        val clean = text.replace(Regex("\\s+"), " ").trim()
        val lower = clean.lowercase()
        val firstHit = terms.map { lower.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: 0
        val start = (firstHit - radius / 2).coerceAtLeast(0)
        val end = (start + radius * 2).coerceAtMost(clean.length)
        val prefix = if (start > 0) "…" else ""
        val suffix = if (end < clean.length) "…" else ""
        return prefix + clean.substring(start, end).trim() + suffix
    }

    fun buildGroundedPrompt(question: String, citations: List<Citation>): String {
        val isArabic = question.any { it.code in 0x0600..0x06FF }
        val context = citations.joinToString("\n\n") { "${it.label}\n${it.snippet}" }
        return if (isArabic) {
            "أجب بدقة اعتمادًا فقط على المقاطع المرجعية التالية مع ذكر المصدر بصيغة [عنوان المستند · p.X]:\n\n$context\n\nالسؤال: $question"
        } else {
            "Answer accurately using ONLY the cited document excerpts below. Include source citations formatted as [Doc Title · p.X]:\n\n$context\n\nQuestion: $question"
        }
    }

    fun answerExtractive(question: String, citations: List<Citation>): String {
        if (citations.isEmpty()) return ""
        val isArabic = question.any { it.code in 0x0600..0x06FF }
        val header = if (isArabic) "نتائج محلية من مكتبتك:" else "Local matches from your library:"
        val body = citations.joinToString("\n\n") { c -> "• ${c.label}\n  ${c.snippet}" }
        return "$header\n\n$body"
    }

    fun ask(
        question: String,
        chunks: List<PageChunk>,
        topK: Int = 5,
        vlmReady: Boolean = false,
        vlmRunner: ((prompt: String, topCitation: Citation) -> String)? = null,
    ): RagResult {
        val citations = rankChunks(question, chunks, topK)
        if (citations.isEmpty()) {
            return RagResult(answer = "", citations = emptyList(), usedVlm = false, needsVlmDownload = !vlmReady)
        }
        if (vlmReady && vlmRunner != null) {
            val prompt = buildGroundedPrompt(question, citations)
            val generated = runCatching { vlmRunner(prompt, citations.first()) }.getOrNull()?.trim()
            if (!generated.isNullOrBlank()) {
                return RagResult(answer = generated, citations = citations, usedVlm = true, needsVlmDownload = false)
            }
        }
        return RagResult(
            answer = answerExtractive(question, citations),
            citations = citations,
            usedVlm = false,
            needsVlmDownload = !vlmReady,
        )
    }
}
