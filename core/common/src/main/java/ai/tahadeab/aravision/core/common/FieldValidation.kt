package ai.tahadeab.aravision.core.common

import ai.tahadeab.aravision.core.common.StructuredExtractor.Evidence
import ai.tahadeab.aravision.core.common.StructuredExtractor.Status
import java.time.LocalDate

/** Parse only a labelled value on the same OCR line. Never rank bare amounts by size. */
internal object FieldValidation {
    val labels = linkedMapOf(
        "subtotal" to """sub\s*-?\s*total|(?:المجموع|الإجمالي|الاجمالي)\s+الفرعي""",
        "tax" to """(?:total\s+)?(?:vat|tax|gst)(?:\s+amount)?|(?:إجمالي\s+|قيمة\s+)?(?:ال)?ضريبة(?:\s+القيمة\s+المضافة)?(?:\s+VAT)?""",
        "discount" to """(?:total\s+)?discount|(?:ال)?خصم""",
        "paid" to """paid\s+amount|(?:amount\s+|total\s+)?paid|(?:المبلغ\s+)?المدفوع|المسدد""",
        "balance" to """(?:remaining\s+)?balance(?:\s+due)?|amount\s+due|(?:المبلغ\s+)?المتبقي|الرصيد\s+المتبقي""",
        "total" to """(?:grand\s+|net\s+|invoice\s+)?total(?:\s+amount)?|المبلغ\s+الإجمالي|(?:الإجمالي|الاجمالي|المجموع)(?:\s+الكلي|\s+النهائي)?|الصافي""",
    ).mapValues { (_, label) -> Regex("""^(?:$label)(?![\p{L}\d])""", RegexOption.IGNORE_CASE) }

    private val currencies = mapOf(
        "YER" to """YER|Yemeni\s+rials?|ريال\s+يمني|ر\.?\s?ي\.?""",
        "SAR" to """SAR|SR|Saudi\s+riyals?|ريال\s+سعودي|ر\.?\s?س\.?""",
        "USD" to """USD|(?:US\s*)?[$]|(?:US\s+|American\s+)?dollars?|دولار(?:\s+أمريكي|\s+امريكي)?""",
        "AED" to """AED|د\.إ|درهم""", "EGP" to """EGP|LE|L\.E\.|ج\.م|جنيه""",
        "EUR" to "EUR|€", "GBP" to "GBP|£", "KWD" to """KWD|د\.ك""", "JOD" to """JOD|د\.أ""",
    ).mapValues { (_, unit) -> Regex("""(?<![\p{L}])(?:$unit)(?![\p{L}])""", RegexOption.IGNORE_CASE) }
    private val direction = Regex("""[\u061C\u200E\u200F\u202A-\u202E\u2066-\u2069]""")
    private const val TOTAL_LABEL = """(?:total|الإجمالي|الاجمالي)(?:\s*/\s*(?:total|الإجمالي|الاجمالي))?"""
    private val beforeLabel = Regex("""^(.+?)\s*[:：]\s*$TOTAL_LABEL$""", RegexOption.IGNORE_CASE)
    private val afterLabel = Regex("""^$TOTAL_LABEL\s*[:：]\s*(.+)$""", RegexOption.IGNORE_CASE)
    private val invoiceHeading = Regex("""^(?:tax|vat|gst)\s+invoice\b""", RegexOption.IGNORE_CASE)
    private val taxRate = Regex("""^\d{1,3}(?:[.,٫]\d{1,2})?\s*[%٪]\s*[:：]?\s*""")
    private val grouped = Regex("""\d{1,3}([.,٬ ])\d{3}(?:\1\d{3})*""")
    private val digits = Regex("""\d+""")
    private val fractional = Regex("""[.,٫]\d{1,2}$""")

    fun amount(input: String): String? {
        if (input.length !in 1..32) return null
        val text = ReceiptLedger.normalizeDigits(input.trim()).replace('\u00a0', ' ').replace('\u202f', ' ')
        val fraction = fractional.find(text)?.value.orEmpty()
        val whole = text.removeSuffix(fraction)
        if (!digits.matches(whole) && !grouped.matches(whole)) return null
        if (fraction.isNotEmpty() && fraction.first() in whole) return null
        val integer = whole.filter(Char::isDigit)
        // Keep compatibility with the existing Double form without losing cents.
        if (integer.length > 12) return null
        return (integer + "." + fraction.drop(1).padEnd(2, '0')).toBigDecimal().toPlainString()
    }

    fun validDate(text: String): Boolean {
        val (a, b, c) = text.split('-', '/', '.').map(String::toInt)
        return try {
            if (a >= 1000) LocalDate.of(a, b, c) else LocalDate.of(c, b, a)
            true
        } catch (_: java.time.DateTimeException) { false }
    }

    fun collect(line: String, record: (String, Evidence) -> Unit) {
        val clean = direction.replace(line, "").trim()
        val reversed = beforeLabel.matchEntire(clean) ?: afterLabel.matchEntire(clean)
        val source = if (reversed != null) "Total: " + reversed.groupValues[1].trim() else clean
        val text = ReceiptLedger.normalizeDigits(source)
        // A heading such as "Tax Invoice No 721" describes the document, never a tax value.
        if (invoiceHeading.containsMatchIn(text)) return
        val label = labels.firstNotNullOfOrNull { (key, regex) ->
            regex.find(text)?.let { key to it.value }
        }
        var value = text.removePrefix(label?.second.orEmpty()).trimStart(' ', '\t', ':', '：', '=')
        if (label?.first == "tax") value = value.replaceFirst(taxRate, "")
        for ((code, regex) in currencies) {
            val unit = regex.find(value) ?: continue
            record("currency", Evidence(Status.FOUND, unit.value, code, support = line))
            // Removing a unit in the middle of two numbers could turn them into one.
            if (unit.range.first == 0 || unit.range.last == value.lastIndex) {
                value = value.removeRange(unit.range).trim()
            }
        }
        val key = label?.first ?: return
        val normalized = amount(value)
        val raw = if (value.isEmpty()) null else {
            val offset = text.lastIndexOf(value)
            source.substring(offset, offset + value.length)
        }
        val state = when {
            normalized != null -> Status.FOUND
            value.isBlank() -> Status.REQUIRES_REVIEW
            value.any(Char::isLetter) || '?' in value -> Status.LOW_CONFIDENCE
            else -> Status.INVALID
        }
        record(key, Evidence(state, raw, normalized, support = line))
    }

    fun checkAmounts(fields: MutableMap<String, Evidence>) {
        fun amountOf(key: String) = fields[key]?.normalized?.toBigDecimalOrNull()
        val total = amountOf("total") ?: return
        val subtotal = amountOf("subtotal")
        val tax = amountOf("tax")
        val discount = amountOf("discount")
        val paid = amountOf("paid")
        val balance = amountOf("balance")
        // No missing component is assumed to be zero. Additional fees or inclusive
        // taxes can explain differences, so preserve the evidence for human review.
        if ((subtotal != null && tax != null && discount != null && subtotal + tax - discount != total) ||
            (paid != null && balance != null && paid + balance != total)
        ) {
            fields["total"] = fields.getValue("total").copy(status = Status.REQUIRES_REVIEW, normalized = null)
        }
    }
}
