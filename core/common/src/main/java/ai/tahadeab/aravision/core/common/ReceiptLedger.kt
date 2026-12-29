package ai.tahadeab.aravision.core.common

import java.io.File
import java.util.Locale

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
    private val totalKeywords = Regex("(grand\\s*total|total\\s*due|amount\\s*due|net\\s*total|\\btotal\\b|الإجمالي\\s*الكلي|المجموع\\s*الكلي|الإجمالي|المجموع|المبلغ\\s*المطلوب|الصافي)", RegexOption.IGNORE_CASE)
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

        val fields = StructuredExtractor.extract(text, sourceTitle)
        return Entry(sourceTitle, merchant, date, fields.currency, fields.subtotal, fields.tax, fields.total)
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
