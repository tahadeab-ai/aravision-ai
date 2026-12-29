package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.common.StructuredExtractor

private val totalQuery = Regex(
    """(?i)\b(?:grand\s+total|total|الإجمالي|الاجمالي|إجمالي|اجمالي|المجموع|المبلغ الكلي)\b"""
)
private val otherAmount = Regex(
    """(?i)\b(?:sub|tax|vat|discount|paid|balance|الفرعي|الضريبة|ضريبة|الخصم|المدفوع|المتبقي)\b"""
)

// null delegates non-total questions to the ordinary document assistant.
internal suspend fun printedTotal(question: String, review: String, transcription: suspend () -> String): String? {
    if (!totalQuery.containsMatchIn(question) || otherAmount.containsMatchIn(question)) return null
    val doc = StructuredExtractor.extract(transcription())
    val evidence = doc.evidence["total"] ?: return review
    if (evidence.requiresReview || doc.total == null) return review
    return listOfNotNull(evidence.normalized, doc.currency).joinToString(" ")
}
