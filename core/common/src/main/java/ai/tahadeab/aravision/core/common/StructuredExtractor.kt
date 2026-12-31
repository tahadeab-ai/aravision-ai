package ai.tahadeab.aravision.core.common

import java.util.Locale

/**
 * Deterministic Arabic/English structured document extractor with uncalibrated rule scores,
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

    enum class Method { RULES, LOCAL_MODEL, USER_EDIT }

    data class Origin(val method: Method, val page: Int? = null)

    enum class Status { FOUND, NOT_FOUND, AMBIGUOUS, LOW_CONFIDENCE, CONFLICT, INVALID, REQUIRES_REVIEW }

    data class Region(val left: Int, val top: Int, val right: Int, val bottom: Int)

    data class Evidence(
        val status: Status = Status.NOT_FOUND,
        val original: String? = null,
        val normalized: String? = null,
        val page: Int? = null,
        val support: String? = null,
        val method: Method = Method.RULES,
        val region: Region? = null,
        val modelConfirmed: Boolean = false,
    ) {
        val requiresReview: Boolean get() = status != Status.FOUND
        val confidenceType: String get() = if (method == Method.USER_EDIT) "USER_EDIT" else "UNCALIBRATED_RULE_SCORE"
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
        val origins: Map<String, Origin> = emptyMap(),
        val discount: Double? = null,
        val paid: Double? = null,
        val balance: Double? = null,
        val evidence: Map<String, Evidence> = emptyMap(),
    )

    private val anyDate = Regex("((?:20\\d{2}[-/.](?:1[0-2]|0?[1-9])[-/.](?:3[01]|[12]\\d|0?[1-9]))|(?:(?:3[01]|[12]\\d|0?[1-9])[-/.](?:1[0-2]|0?[1-9])[-/.](?:20\\d{2})))")

    private val docNumberCue = Regex(
        "(?:invoice\\s*(?:no\\.?|number|#)|receipt\\s*(?:no\\.?|number|#)|passport\\s*(?:no\\.?|number)|" +
            "id\\s*(?:no\\.?|number)|contract\\s*(?:no\\.?|number)|ref(?:erence)?\\s*(?:no\\.?|number|#)|" +
            "رقم\\s*الفاتورة|رقم\\s*الإيصال|رقم\\s*الجواز|رقم\\s*الهوية|الرقم\\s*القومي|رقم\\s*العقد|المرجع)" +
            "[:\\s#\\-]*([A-Za-z0-9\\-/]{3,32})(?![A-Za-z0-9\\-/])",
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
        "(?:organization|organisation|company|اسم\\s*المنشأة|الشركة|المؤسسة|issuer|vendor|merchant|seller|party\\s*a|parties|between|from|patient|student|" +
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

    fun normalizeAmount(input: String): String? = FieldValidation.amount(input)

    private val fieldNames = listOf(
        "documentType", "documentNumber", "issuerOrParties", "issueDate", "expiryDate", "currency",
    ) + FieldValidation.labels.keys

    fun extract(text: String, title: String = "Document"): StructuredDoc {
        val fields = fieldNames.associateWith { Evidence() }.toMutableMap()
        fun record(key: String, candidate: Evidence) {
            val previous = fields.getValue(key)
            fields[key] = when {
                previous.status == Status.NOT_FOUND -> candidate
                previous.status == Status.CONFLICT || previous.status == Status.AMBIGUOUS -> previous
                previous.normalized == candidate.normalized -> previous
                previous.normalized == null || candidate.normalized == null ->
                    previous.copy(status = Status.AMBIGUOUS, normalized = null)
                else -> previous.copy(status = Status.CONFLICT, normalized = null)
            }
        }
        // Never claim uniqueness after silently dropping a tail of the source.
        val lines = if (text.length <= 256_000) text.lineSequence().map(String::trim)
            .filter(String::isNotEmpty).take(4097).toList() else null
        if (lines == null || lines.size > 4096 || lines.any { it.length > 1024 }) {
            return StructuredDoc(title, DocType.GENERAL, 0f,
                evidence = fields.mapValues { Evidence(Status.REQUIRES_REVIEW) })
        }
        val (docType, score) = classify(lines.joinToString("\n"))
        for (line in lines) {
            val normalized = ReceiptLedger.normalizeDigits(line)
            if (fields.getValue("documentType").status == Status.NOT_FOUND) {
                val cue = typeSignals.firstOrNull { it.first == docType }?.second
                    ?.firstNotNullOfOrNull { it.find(line)?.value }
                if (cue != null) record("documentType", Evidence(Status.FOUND, cue, docType.name, support = line))
            }
            fun capture(key: String, pattern: Regex, validate: (String) -> Boolean) {
                for (match in pattern.findAll(normalized)) {
                    if (match.range.first != 0 && normalized[match.range.first - 1].isLetterOrDigit()) continue
                    val group = requireNotNull(match.groups[1])
                    val raw = line.substring(group.range)
                    val valid = validate(group.value)
                    record(key, Evidence(if (valid) Status.FOUND else Status.INVALID,
                        raw, group.value.takeIf { valid }, support = line))
                }
            }
            capture("documentNumber", docNumberCue) { it.any(Char::isDigit) && it.last().isLetterOrDigit() }
            capture("issueDate", issueDateCue, FieldValidation::validDate)
            capture("expiryDate", expiryDateCue, FieldValidation::validDate)
            capture("issuerOrParties", partyCue) { it.any(Char::isLetter) }
            FieldValidation.collect(line, ::record)
        }
        if (fields.getValue("currency").status == Status.CONFLICT) {
            for (key in FieldValidation.labels.keys) {
                val item = fields.getValue(key)
                if (item.status == Status.FOUND) fields[key] = item.copy(status = Status.CONFLICT, normalized = null)
            }
        }
        FieldValidation.checkAmounts(fields)
        return StructuredDoc(
            title.trim().ifBlank { "Document" }, docType,
            (score + fields.values.count { it.status == Status.FOUND } * 0.03f).coerceAtMost(1f),
        ).withEvidence(fields)
    }

    private fun StructuredDoc.withEvidence(fields: Map<String, Evidence>): StructuredDoc {
        fun value(key: String) = fields[key]?.normalized
        return copy(
            evidence = fields,
            origins = fields.filterValues { it.status == Status.FOUND }.mapValues { Origin(it.value.method, it.value.page) },
            documentType = value("documentType")?.let { DocType.valueOf(it) } ?: DocType.GENERAL,
            documentNumber = value("documentNumber"), issuerOrParties = value("issuerOrParties"),
            issueDate = value("issueDate"), expiryDate = value("expiryDate"), currency = value("currency"),
            subtotal = value("subtotal")?.toDouble(), tax = value("tax")?.toDouble(),
            discount = value("discount")?.toDouble(), paid = value("paid")?.toDouble(),
            balance = value("balance")?.toDouble(), total = value("total")?.toDouble(),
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
        if (json.isNullOrBlank() || json.length > 65536) return base
        // Only a flat field object is supported. Reject nested payloads before recursive JSON parsing.
        val trimmed = json.trim()
        if (!trimmed.startsWith('{') || !trimmed.endsWith('}') ||
            trimmed.drop(1).dropLast(1).any { it in "{}[]" }
        ) return base
        val fields = try {
            val parser = org.json.JSONTokener(json)
            val value = parser.nextValue() as? org.json.JSONObject ?: return base
            if (parser.nextClean().code != 0) return base
            value
        } catch (_: org.json.JSONException) { return base }
        val aliases = mapOf(
            "documentType" to listOf("type", "document_type"),
            "documentNumber" to listOf("document_number", "number", "invoiceNumber", "invoice_number"),
            "issuerOrParties" to listOf("issuer", "parties", "merchant", "vendor"),
            "issueDate" to listOf("issue_date", "date"),
            "expiryDate" to listOf("expiry_date", "dueDate", "due_date"),
            "subtotal" to listOf("subTotal"), "tax" to listOf("vat"),
            "total" to listOf("grandTotal", "total_amount"),
            "paid" to listOf("amount_paid"), "balance" to listOf("amountDue", "remaining_balance"),
        )
        // The model sees page one only. It may corroborate an OCR value but
        // cannot fill a missing field, override an edit or resolve a conflict.
        val checked = base.evidence.mapValues { (key, evidence) ->
            if (evidence.status != Status.FOUND || evidence.method != Method.RULES ||
                (evidence.page != null && evidence.page != 1)
            ) return@mapValues evidence
            val proposals = (listOf(key) + aliases[key].orEmpty()).mapNotNull { alias ->
                fields.opt(alias)?.takeIf { it is String || it is Number }?.toString()?.trim()
            }
            if (proposals.isEmpty()) return@mapValues evidence
            val agrees = proposals.all { proposal ->
                proposal.length in 1..256 && if (key in FieldValidation.labels) {
                    normalizeAmount(proposal) == evidence.normalized
                } else ReceiptLedger.normalizeDigits(proposal).equals(evidence.normalized, ignoreCase = true)
            }
            if (agrees) evidence.copy(modelConfirmed = true)
            else evidence.copy(status = Status.CONFLICT, normalized = null, modelConfirmed = false)
        }
        return if (checked == base.evidence) base else base.withEvidence(checked)
    }

    private fun StructuredDoc.valuesByField() = linkedMapOf<String, Any?>(
        "documentType" to documentType, "documentNumber" to documentNumber,
        "issuerOrParties" to issuerOrParties, "issueDate" to issueDate, "expiryDate" to expiryDate,
        "currency" to currency, "subtotal" to subtotal, "tax" to tax, "total" to total,
        "discount" to discount, "paid" to paid, "balance" to balance,
    )

    fun edited(base: StructuredDoc?, current: StructuredDoc): StructuredDoc {
        val old = base?.valuesByField().orEmpty()
        val fields = current.valuesByField().mapValues { (key, value) ->
            if (old[key] == value) return@mapValues base?.evidence?.get(key) ?: Evidence()
            val raw = value?.toString()
            val normalized = if (value is Double) {
                if (value.isFinite()) normalizeAmount(java.math.BigDecimal.valueOf(value).toPlainString()) else null
            } else raw
            val status = when {
                value == null -> Status.NOT_FOUND
                normalized == null -> Status.INVALID
                else -> Status.FOUND
            }
            Evidence(status, raw, normalized, method = Method.USER_EDIT)
        }
        return current.withEvidence(fields)
    }

    fun locate(doc: StructuredDoc, pages: List<Pair<Int, String>>): StructuredDoc {
        if (pages.size > 4096 || pages.sumOf { it.second.length.toLong() } > 256_000L) return doc
        val evidence = doc.evidence.mapValues { (_, item) ->
            val support = item.support ?: return@mapValues item
            val matches = pages.asSequence().filter { (_, text) ->
                text.lineSequence().any { it.trim() == support }
            }.take(2).toList()
            item.copy(page = matches.singleOrNull()?.first)
        }
        return doc.copy(evidence = evidence, origins = doc.origins.mapValues { (key, origin) ->
            origin.copy(page = evidence[key]?.page)
        })
    }

    fun toJson(doc: StructuredDoc): String = buildString {
        appendLine("{")
        appendLine("""  "title": ${jsonStr(doc.title)},""")
        appendLine("""  "documentType": ${jsonStr(doc.documentType.name)},""")
        appendLine("""  "confidenceType": "UNCALIBRATED_RULE_SCORE",""")
        appendLine("""  "reviewRequired": true,""")
        val provenance = doc.valuesByField().keys.joinToString(",") { key ->
            val item = doc.evidence[key] ?: Evidence(Status.REQUIRES_REVIEW)
            val region = item.region?.let { "[${it.left},${it.top},${it.right},${it.bottom}]" }
            val support = item.support?.let { "[${jsonStr(it)}]" } ?: "[]"
            """"$key":{"method":"${item.method}","sourcePage":${item.page},"sourceRegion":$region,""" +
                """"status":"${item.status}","requires_review":${item.requiresReview},""" +
                """"original":${jsonStrOrNull(item.original)},"normalized":${jsonStrOrNull(item.normalized)},""" +
                """"confidenceType":"${item.confidenceType}","modelConfirmed":${item.modelConfirmed},"evidence":$support}"""
        }
        appendLine("""  "provenance": {$provenance},""")
        appendLine("""  "ruleScore": ${String.format(Locale.US, "%.2f", doc.confidence.coerceIn(0f, 1f))},""")
        appendLine("""  "documentNumber": ${jsonStrOrNull(doc.documentNumber)},""")
        appendLine("""  "issuerOrParties": ${jsonStrOrNull(doc.issuerOrParties)},""")
        appendLine("""  "issueDate": ${jsonStrOrNull(doc.issueDate)},""")
        appendLine("""  "expiryDate": ${jsonStrOrNull(doc.expiryDate)},""")
        appendLine("""  "currency": ${jsonStrOrNull(doc.currency)},""")
        appendLine("""  "subtotal": ${jsonNumOrNull(doc.subtotal)},""")
        appendLine("""  "tax": ${jsonNumOrNull(doc.tax)},""")
        appendLine("""  "discount": ${jsonNumOrNull(doc.discount)},""")
        appendLine("""  "paid": ${jsonNumOrNull(doc.paid)},""")
        appendLine("""  "balance": ${jsonNumOrNull(doc.balance)},""")
        appendLine("""  "total": ${jsonNumOrNull(doc.total)}""")
        append("}")
    }

    fun toCsv(docs: List<StructuredDoc>): String = buildString {
        // UTF-8 BOM ensures Arabic text opens cleanly in Microsoft Excel & Google Sheets.
        append('\uFEFF')
        appendLine("Title,DocumentType,UncalibratedRuleScore,DocumentNumber,IssuerOrParties,IssueDate,ExpiryDate,Currency,Subtotal,Tax,Total,Discount,Paid,Balance,TotalStatus")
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
            append(formatNum(doc.total)).append(',')
            append(formatNum(doc.discount)).append(',')
            append(formatNum(doc.paid)).append(',')
            append(formatNum(doc.balance)).append(',')
            appendLine(doc.evidence["total"]?.status?.name ?: Status.REQUIRES_REVIEW.name)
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
            else -> if (c.code < 32) append("\\u" + c.code.toString(16).padStart(4, '0')) else append(c)
        }
        append('"')
    }

    private fun jsonStrOrNull(value: String?): String =
        if (value == null) "null" else jsonStr(value)

    private fun jsonNumOrNull(value: Double?): String =
        if (value == null || !value.isFinite()) "null" else String.format(Locale.US, "%.2f", value)

    private fun formatNum(value: Double?): String =
        if (value == null || !value.isFinite()) "" else String.format(Locale.US, "%.2f", value)

    private fun csvCell(value: String): String {
        val safe = if (value.trimStart().firstOrNull() in listOf('=', '+', '-', '@')) "'" + value else value
        val escaped = safe.replace("\"", "\"\"")
        return if (escaped.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"$escaped\"" else escaped
    }
}
