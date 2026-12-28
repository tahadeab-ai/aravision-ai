package ai.tahadeab.aravision.core.common

import java.io.File
import java.util.Locale

/**
 * Deterministic AR/EN receipt parser with optional structured JSON refinement
 * (e.g., from AraDegDocRuntime) and UTF-8 BOM CSV export for Excel / Google Sheets.
 */
object ReceiptLedger {
    data class Entry(
        val sourceTitle: String,
        val merchant: String,
        val date: String?,
        val currency: String?,
        val subtotal: Double?,
        val tax: Double?,
        val total: Double?,
    )

    private val isoDate = Regex("\\b(20\\d{2}[-/.](?:1[0-2]|0?[1-9])[-/.](?:3[01]|[12]\\d|0?[1-9]))\\b")
    private val dmyDate = Regex("\\b((?:3[01]|[12]\\d|0?[1-9])[-/.](?:1[0-2]|0?[1-9])[-/.](?:20\\d{2}|\\d{2}))\\b")
    private val currencyMap = listOf(
        Regex("\\b(SAR|SR|ر\\.س|ريال)\\b", RegexOption.IGNORE_CASE) to "SAR",
        Regex("\\b(AED|د\\.إ|درهم)\\b", RegexOption.IGNORE_CASE) to "AED",
        Regex("\\b(EGP|LE|L\\.E\\.|ج\\.م|جنيه)\\b", RegexOption.IGNORE_CASE) to "EGP",
        Regex("\\b(USD|US\\$|\\$)\\b", RegexOption.IGNORE_CASE) to "USD",
        Regex("\\b(EUR|€)\\b", RegexOption.IGNORE_CASE) to "EUR",
        Regex("\\b(GBP|£)\\b", RegexOption.IGNORE_CASE) to "GBP",
        Regex("\\b(KWD|د\\.ك)\\b", RegexOption.IGNORE_CASE) to "KWD",
        Regex("\\b(JOD|د\\.أ)\\b", RegexOption.IGNORE_CASE) to "JOD",
    )
    private val totalKeywords = Regex("(grand\\s*total|total\\s*due|amount\\s*due|net\\s*total|\\btotal\\b|الإجمالي\\s*الكلي|المجموع\\s*الكلي|الإجمالي|المجموع|المبلغ\\s*المطلوب|الصافي)", RegexOption.IGNORE_CASE)
    private val taxKeywords = Regex("(\\bvat\\b|\\btax\\b|\\bgst\\b|الضريبة|ضريبة\\s*القيمة\\s*المضافة|قيمة\\s*الضريبة)", RegexOption.IGNORE_CASE)
    private val subtotalKeywords = Regex("(sub\\s*-?\\s*total|المجموع\\s*الفرعي)", RegexOption.IGNORE_CASE)
    private val amountRegex = Regex("(\\d{1,3}(?:[.,]\\d{3})*(?:[.,]\\d{1,2})?|\\d+(?:[.,]\\d{1,2})?)")

    fun normalizeDigits(input: String): String = buildString(input.length) {
        for (c in input) {
            append(
                when (c) {
                    in '٠'..'٩' -> ('0' + (c - '٠'))
                    in '۰'..'۹' -> ('0' + (c - '۰'))
                    else -> c
                }
            )
        }
    }

    private fun parseAmount(line: String): Double? {
        val candidates = amountRegex.findAll(normalizeDigits(line))
            .map { it.value.replace(" ", "") }
            .filter { it.isNotEmpty() && !it.matches(Regex("20\\d{2}")) }
            .toList()
        val raw = candidates.lastOrNull() ?: return null
        val cleaned = when {
            raw.contains(',') && raw.contains('.') -> raw.replace(",", "")
            raw.contains(',') && raw.substringAfterLast(',').length <= 2 -> raw.replace(',', '.')
            else -> raw.replace(",", "")
        }
        return cleaned.toDoubleOrNull()?.takeIf { it >= 0.0 }
    }

    fun parse(text: String, sourceTitle: String = "Receipt"): Entry {
        val normalized = normalizeDigits(text)
        val lines = normalized.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val merchant = lines.firstOrNull { line ->
            line.length in 2..80 &&
                !isoDate.containsMatchIn(line) &&
                !totalKeywords.containsMatchIn(line) &&
                line.any { it.isLetter() }
        } ?: sourceTitle

        val date = isoDate.find(normalized)?.groupValues?.get(1)
            ?: dmyDate.find(normalized)?.groupValues?.get(1)

        val currency = currencyMap.firstOrNull { (regex, _) -> regex.containsMatchIn(normalized) }?.second
            ?: when {
                normalized.contains("€") -> "EUR"
                normalized.contains("$") -> "USD"
                normalized.contains("£") -> "GBP"
                else -> null
            }

        var total: Double? = null
        var tax: Double? = null
        var subtotal: Double? = null
        for (line in lines) {
            when {
                subtotalKeywords.containsMatchIn(line) -> subtotal = parseAmount(line) ?: subtotal
                taxKeywords.containsMatchIn(line) -> tax = parseAmount(line) ?: tax
                totalKeywords.containsMatchIn(line) -> {
                    val value = parseAmount(line)
                    if (value != null && (total == null || value >= total)) total = value
                }
            }
        }
        if (total == null) {
            total = lines.mapNotNull { line ->
                if (line.contains('.') || line.contains(',')) parseAmount(line) else null
            }.maxOrNull()
        }
        return Entry(sourceTitle, merchant, date, currency, subtotal, tax, total)
    }

    /**
     * Optional refinement using raw JSON returned by AraDegDocRuntime.extractTableJson().
     * Falls back cleanly to the deterministic entry if parsing fails.
     */
    fun refineWithJson(base: Entry, json: String?): Entry {
        if (json.isNullOrBlank()) return base
        fun str(key: String): String? =
            Regex(""""$key"\s*:\s*"([^"]+)"""").find(json)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
        fun num(key: String): Double? =
            Regex(""""$key"\s*:\s*([0-9]+(?:\.[0-9]+)?)""").find(json)?.groupValues?.get(1)?.toDoubleOrNull()
        return base.copy(
            merchant = str("merchant") ?: str("vendor") ?: base.merchant,
            date = str("date") ?: base.date,
            currency = str("currency") ?: base.currency,
            subtotal = num("subtotal") ?: base.subtotal,
            tax = num("tax") ?: num("vat") ?: base.tax,
            total = num("total") ?: base.total,
        )
    }

    fun toCsv(entries: List<Entry>): String = buildString {
        // UTF-8 BOM ensures Arabic text opens cleanly in Microsoft Excel & Google Sheets.
        append('\uFEFF')
        appendLine("Document,Merchant,Date,Currency,Subtotal,Tax,Total")
        for (e in entries) {
            append(csvCell(e.sourceTitle)).append(',')
            append(csvCell(e.merchant)).append(',')
            append(csvCell(e.date.orEmpty())).append(',')
            append(csvCell(e.currency.orEmpty())).append(',')
            append(formatNum(e.subtotal)).append(',')
            append(formatNum(e.tax)).append(',')
            appendLine(formatNum(e.total))
        }
    }

    fun writeCsv(target: File, entries: List<Entry>): File {
        target.parentFile?.mkdirs()
        target.writeText(toCsv(entries), Charsets.UTF_8)
        return target
    }

    private fun formatNum(value: Double?): String =
        if (value == null) "" else String.format(Locale.US, "%.2f", value)

    private fun csvCell(value: String): String {
        val safe = if (value.trimStart().firstOrNull() in listOf('=', '+', '-', '@')) "'" + value else value
        val escaped = safe.replace("\"", "\"\"")
        return if (escaped.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"$escaped\"" else escaped
    }
}
