package ai.tahadeab.aravision.core.common

import java.util.Locale

/**
 * Deterministic Arabic/English structured document extractor with calibrated heuristic confidence,
 * optional JSON refinement from AraDegDocRuntime, and JSON / UTF-8 BOM CSV serializers.
 */
object StructuredExtractor {
    enum class DocType {
        INVOICE,
        RECEIPT,
        ID_PASSPORT,
        CONTRACT,
        ACADEMIC,
        MEDICAL,
        GENERAL,
    }

    data class StructuredDoc(
        val title: String,
        val documentType: DocType,
        val confidence: Float,
        val documentNumber: String? = null,
        val issuerOrParties: String? = null,
        val issueDate: String? = null,
        val expiryDate: String? = null,
        val currency: String? = null,
        val subtotal: Double? = null,
        val tax: Double? = null,
        val total: Double? = null,
    )

    private val isoDate = Regex("\\b(20\\d{2}[-/.](?:1[0-2]|0?[1-9])[-/.](?:3[01]|[12]\\d|0?[1-9]))\\b")
    private val dmyDate = Regex("\\b((?:3[01]|[12]\\d|0?[1-9])[-/.](?:1[0-2]|0?[1-9])[-/.](?:20\\d{2}|\\d{2}))\\b")
    private val anyDate = Regex("((?:20\\d{2}[-/.](?:1[0-2]|0?[1-9])[-/.](?:3[01]|[12]\\d|0?[1-9]))|(?:(?:3[01]|[12]\\d|0?[1-9])[-/.](?:1[0-2]|0?[1-9])[-/.](?:20\\d{2})))")

    private val docNumberCue = Regex(
        "(?:invoice\\s*(?:no\\.?|number|#)|receipt\\s*(?:no\\.?|number|#)|passport\\s*(?:no\\.?|number)|" +
            "id\\s*(?:no\\.?|number)|contract\\s*(?:no\\.?|number)|ref(?:erence)?\\s*(?:no\\.?|number|#)|" +
            "رقم\\s*الفاتورة|رقم\\s*الإيصال|رقم\\s*الجواز|رقم\\s*الهوية|الرقم\\s*القومي|رقم\\s*العقد|المرجع)" +
            "[:\\s#\\-]*([A-Za-z0-9\\-/]{3,32})",
        RegexOption.IGNORE_CASE,
    )

    private val issueDateCue = Regex(
        "(?:issue\\s*date|issued\\s*on|invoice\\s*date|date\\s*of\\s*issue|تاريخ\\s*الإصدار|تاريخ\\s*الفاتورة|التاريخ)" +
            "[:\\s\\-]*" + anyDate.pattern,
        RegexOption.IGNORE_CASE,
    )

    private val expiryDateCue = Regex(
        "(?:exp(?:iry|ires|iration)?\\s*(?:date)?|valid\\s*(?:until|thru|through)|due\\s*date|" +
            "تاريخ\\s*الانتهاء|ينتهي\\s*في|صالح\\s*حتى|تاريخ\\s*الاستحقاق|انتهاء\\s*الصلاحية)" +
            "[:\\s\\-]*" + anyDate.pattern,
        RegexOption.IGNORE_CASE,
    )

    private val partyCue = Regex(
        "(?:issuer|vendor|merchant|seller|party\\s*a|parties|between|from|patient|student|" +
            "المصدر|البائع|الجهة|الطرف\\s*الأول|المريض|الطالب)[:\\s\\-]+([^\\r\\n]{2,80})",
        RegexOption.IGNORE_CASE,
    )

    private val typeSignals: List<Pair<DocType, List<Regex>>> = listOf(
        DocType.INVOICE to listOf(
            Regex("\\b(tax\\s*invoice|invoice|bill\\s*to|due\\s*date|vat)\\b", RegexOption.IGNORE_CASE),
            Regex("(فاتورة\\s*ضريبية|الرقم\\s*الضريبي|تاريخ\\s*الاستحقاق|فاتورة)"),
        ),
        DocType.RECEIPT to listOf(
            Regex("\\b(receipt|cashier|pos|subtotal|change\\s*due)\\b", RegexOption.IGNORE_CASE),
            Regex("(إيصال|فاتورة\\s*شراء|كاشير|نقطة\\s*بيع)"),
        ),
        DocType.ID_PASSPORT to listOf(
            Regex("\\b(passport|national\\s*id|identity\\s*card|driving\\s*licen[cs]e|date\\s*of\\s*birth|nationality)\\b", RegexOption.IGNORE_CASE),
            Regex("(جواز\\s*سفر|بطاقة\\s*هوية|هوية\\s*وطنية|رخصة\\s*قيادة|الرقم\\s*القومي)"),
        ),
        DocType.CONTRACT to listOf(
            Regex("\\b(agreement|contract|terms\\s*and\\s*conditions|party\\s*a|party\\s*b|whereas|signature)\\b", RegexOption.IGNORE_CASE),
            Regex("(عقد|اتفاقية|بنود\\s*العقد|الطرف\\s*الأول|الطرف\\s*الثاني)"),
        ),
        DocType.ACADEMIC to listOf(
            Regex("\\b(university|transcript|certificate|degree|exam|course|grade|gpa)\\b", RegexOption.IGNORE_CASE),
            Regex("(جامعة|شهادة|اختبار|امتحان|تقرير\\s*دراسي|كلية|تقدير)"),
        ),
        DocType.MEDICAL to listOf(
            Regex("\\b(hospital|clinic|prescription|lab\\s*result|patient|diagnosis|doctor|rx)\\b", RegexOption.IGNORE_CASE),
            Regex("(مستشفى|عيادة|وصفة\\s*طبية|تحليل|مريض|تشخيص|طبيب)"),
        ),
    )

    fun extract(text: String, title: String = "Document"): StructuredDoc {
        val normalized = ReceiptLedger.normalizeDigits(text)
        val lines = normalized.lines().map { it.trim() }.filter { it.isNotEmpty() }

        val (docType, baseConfidence) = classify(normalized)
        val receipt = ReceiptLedger.parse(normalized, title)

        val documentNumber = docNumberCue.find(normalized)?.groupValues?.get(1)?.trim()
        val issueDate = issueDateCue.find(normalized)?.groupValues?.get(1)?.trim()
            ?: receipt.date
            ?: isoDate.find(normalized)?.groupValues?.get(1)
            ?: dmyDate.find(normalized)?.groupValues?.get(1)
        val expiryDate = expiryDateCue.find(normalized)?.groupValues?.get(1)?.trim()
            ?: DocumentIntelligence.analyze(normalized).expiryLabel

        val issuerOrParties = partyCue.find(normalized)?.groupValues?.get(1)?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: lines.firstOrNull { line ->
                line.length in 2..80 &&
                    !anyDate.containsMatchIn(line) &&
                    line.any { it.isLetter() }
            }?.take(80)
            ?: receipt.merchant.takeIf { it.isNotBlank() && it != title }

        val fieldBonus = listOf(
            documentNumber,
            issuerOrParties,
            issueDate,
            expiryDate,
            receipt.currency,
            receipt.total?.toString(),
        ).count { !it.isNullOrBlank() } * 0.03f

        val calibratedConfidence = (baseConfidence + fieldBonus).coerceIn(0.0f, 1.0f)

        val isMonetary = docType == DocType.INVOICE || docType == DocType.RECEIPT || docType == DocType.CONTRACT
        return StructuredDoc(
            title = title.trim().ifBlank { "Document" },
            documentType = docType,
            confidence = calibratedConfidence,
            documentNumber = documentNumber,
            issuerOrParties = issuerOrParties,
            issueDate = issueDate,
            expiryDate = expiryDate,
            currency = if (isMonetary || receipt.currency != null) receipt.currency else null,
            subtotal = if (isMonetary) receipt.subtotal else null,
            tax = if (isMonetary) receipt.tax else null,
            total = if (isMonetary) receipt.total else null,
        )
    }

    private fun classify(normalized: String): Pair<DocType, Float> {
        if (normalized.isBlank()) return DocType.GENERAL to 0.10f
        var bestType = DocType.GENERAL
        var bestHits = 0
        for ((type, patterns) in typeSignals) {
            val hits = patterns.sumOf { p -> p.findAll(normalized).take(5).count() }
            if (hits > bestHits) {
                bestHits = hits
                bestType = type
            }
        }
        val confidence = when {
            bestType == DocType.GENERAL -> 0.35f
            bestHits == 1 -> 0.62f
            bestHits == 2 -> 0.76f
            bestHits == 3 -> 0.84f
            else -> 0.90f
        }
        return bestType to confidence
    }

    /**
     * Optional refinement using raw JSON returned by AraDegDocRuntime.
     * Falls back cleanly to the deterministic extraction when JSON is blank or malformed.
     */
    fun refineWithJson(base: StructuredDoc, json: String?): StructuredDoc {
        if (json.isNullOrBlank()) return base
        fun str(vararg keys: String): String? {
            for (key in keys) {
                val m = Regex(""""$key"\s*:\s*"([^"]+)"""").find(json)
                    ?.groupValues?.get(1)?.trim()
                if (!m.isNullOrEmpty()) return m
            }
            return null
        }
        fun num(vararg keys: String): Double? {
            for (key in keys) {
                val m = Regex(""""$key"\s*:\s*"?([0-9]+(?:\.[0-9]+)?)"?""").find(json)
                    ?.groupValues?.get(1)?.toDoubleOrNull()
                if (m != null) return m
            }
            return null
        }
        val refinedType = str("documentType", "type", "document_type")?.let { raw ->
            DocType.entries.firstOrNull { it.name.equals(raw.replace('-', '_').replace(' ', '_'), ignoreCase = true) }
        } ?: base.documentType
        val refinedConfidence = num("confidence")?.toFloat()?.coerceIn(0f, 1f) ?: base.confidence
        return base.copy(
            documentType = refinedType,
            confidence = refinedConfidence,
            documentNumber = str("documentNumber", "document_number", "number", "invoiceNumber") ?: base.documentNumber,
            issuerOrParties = str("issuerOrParties", "issuer", "parties", "merchant", "vendor") ?: base.issuerOrParties,
            issueDate = str("issueDate", "issue_date", "date") ?: base.issueDate,
            expiryDate = str("expiryDate", "expiry_date", "dueDate", "due_date") ?: base.expiryDate,
            currency = str("currency") ?: base.currency,
            subtotal = num("subtotal", "subTotal") ?: base.subtotal,
            tax = num("tax", "vat") ?: base.tax,
            total = num("total", "grandTotal", "amountDue") ?: base.total,
        )
    }

    fun toJson(doc: StructuredDoc): String = buildString {
        appendLine("{")
        appendLine("""  "title": ${jsonStr(doc.title)},""")
        appendLine("""  "documentType": ${jsonStr(doc.documentType.name)},""")
        appendLine("""  "confidence": ${String.format(Locale.US, "%.2f", doc.confidence.coerceIn(0f, 1f))},""")
        appendLine("""  "documentNumber": ${jsonStrOrNull(doc.documentNumber)},""")
        appendLine("""  "issuerOrParties": ${jsonStrOrNull(doc.issuerOrParties)},""")
        appendLine("""  "issueDate": ${jsonStrOrNull(doc.issueDate)},""")
        appendLine("""  "expiryDate": ${jsonStrOrNull(doc.expiryDate)},""")
        appendLine("""  "currency": ${jsonStrOrNull(doc.currency)},""")
        appendLine("""  "subtotal": ${jsonNumOrNull(doc.subtotal)},""")
        appendLine("""  "tax": ${jsonNumOrNull(doc.tax)},""")
        appendLine("""  "total": ${jsonNumOrNull(doc.total)}""")
        append("}")
    }

    fun toCsv(docs: List<StructuredDoc>): String = buildString {
        // UTF-8 BOM ensures Arabic text opens cleanly in Microsoft Excel & Google Sheets.
        append('\uFEFF')
        appendLine("Title,DocumentType,Confidence,DocumentNumber,IssuerOrParties,IssueDate,ExpiryDate,Currency,Subtotal,Tax,Total")
        for (doc in docs) {
            append(csvCell(doc.title)).append(',')
            append(csvCell(doc.documentType.name)).append(',')
            append(String.format(Locale.US, "%.2f", doc.confidence.coerceIn(0f, 1f))).append(',')
            append(csvCell(doc.documentNumber.orEmpty())).append(',')
            append(csvCell(doc.issuerOrParties.orEmpty())).append(',')
            append(csvCell(doc.issueDate.orEmpty())).append(',')
            append(csvCell(doc.expiryDate.orEmpty())).append(',')
            append(csvCell(doc.currency.orEmpty())).append(',')
            append(formatNum(doc.subtotal)).append(',')
            append(formatNum(doc.tax)).append(',')
            appendLine(formatNum(doc.total))
        }
    }

    private fun jsonStr(value: String): String = buildString(value.length + 2) {
        append('"')
        for (c in value) when (c) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> append(c)
        }
        append('"')
    }

    private fun jsonStrOrNull(value: String?): String =
        if (value == null) "null" else jsonStr(value)

    private fun jsonNumOrNull(value: Double?): String =
        if (value == null) "null" else String.format(Locale.US, "%.2f", value)

    private fun formatNum(value: Double?): String =
        if (value == null) "" else String.format(Locale.US, "%.2f", value)

    private fun csvCell(value: String): String {
        val escaped = value.replace("\"", "\"\"")
        return if (escaped.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"$escaped\"" else escaped
    }
}
