package ai.tahadeab.aravision.core.common

import java.util.Calendar
import java.util.TimeZone

/**
 * Local AR/EN document classification (auto-tagging) and expiry/due-date extraction.
 */
object DocumentIntelligence {
    data class Analysis(
        val tags: Set<String>,
        val expiryEpochMs: Long?,
        val expiryLabel: String?,
    )

    private data class Rule(val tag: String, val pattern: Regex)

    private val tagRules = listOf(
        Rule(
            "receipt",
            Regex("(\\breceipt\\b|\\bcashier\\b|\\bpos\\b|\\bsubtotal\\b|إيصال|فاتورة\\s*شراء|كاشير|نقطة\\s*بيع)", RegexOption.IGNORE_CASE),
        ),
        Rule(
            "id-passport",
            Regex("(\\bpassport\\b|national\\s*id|identity\\s*card|id\\s*number|driving\\s*licen[cs]e|جواز\\s*سفر|بطاقة\\s*هوية|هوية\\s*وطنية|رخصة\\s*قيادة|الرقم\\s*القومي)", RegexOption.IGNORE_CASE),
        ),
        Rule(
            "contract",
            Regex("(\\bagreement\\b|\\bcontract\\b|terms\\s*and\\s*conditions|party\\s*a|عقد|اتفاقية|بنود\\s*العقد|الطرف\\s*الأول)", RegexOption.IGNORE_CASE),
        ),
        Rule(
            "invoice",
            Regex("(\\binvoice\\b|\\bvat\\b|tax\\s*invoice|bill\\s*to|due\\s*date|فاتورة|فاتورة\\s*ضريبية|تاريخ\\s*الاستحقاق|الرقم\\s*الضريبي)", RegexOption.IGNORE_CASE),
        ),
        Rule(
            "academic",
            Regex("(\\buniversity\\b|\\btranscript\\b|\\bcertificate\\b|\\bdegree\\b|\\bexam\\b|\\bcourse\\b|جامعة|شهادة|اختبار|امتحان|تقرير\\s*دراسي|كلية)", RegexOption.IGNORE_CASE),
        ),
        Rule(
            "medical",
            Regex("(\\bhospital\\b|\\bclinic\\b|\\bprescription\\b|\\blab\\s*result\\b|\\bpatient\\b|\\bdiagnosis\\b|مستشفى|عيادة|وصفة\\s*طبية|تحليل|مريض|تشخيص)", RegexOption.IGNORE_CASE),
        ),
    )

    private val expiryCue = Regex(
        "(?:exp(?:iry|ires|iration)?\\s*(?:date)?|valid\\s*(?:until|thru|through)|due\\s*date|تاريخ\\s*الانتهاء|ينتهي\\s*في|صالح\\s*حتى|تاريخ\\s*الاستحقاق|انتهاء\\s*الصلاحية)[:\\s\\-]*((?:20\\d{2}[-/.](?:0?[1-9]|1[0-2])[-/.](?:0?[1-9]|[12]\\d|3[01]))|(?:(?:0?[1-9]|[12]\\d|3[01])[-/.](?:0?[1-9]|1[0-2])[-/.](?:20\\d{2})))",
        RegexOption.IGNORE_CASE,
    )

    fun analyze(text: String): Analysis {
        val normalized = ReceiptLedger.normalizeDigits(text)
        val tags = tagRules.filter { it.pattern.containsMatchIn(normalized) }.map { it.tag }.toSet()
        val match = expiryCue.find(normalized)
        val rawDate = match?.groupValues?.get(1)
        val epochMs = rawDate?.let(::parseDateToEpochMs)
        return Analysis(tags = tags, expiryEpochMs = epochMs, expiryLabel = rawDate)
    }

    fun parseDateToEpochMs(date: String): Long? {
        val parts = date.trim().split('-', '/', '.')
        if (parts.size != 3) return null
        val (year, month, day) = if (parts[0].length == 4) {
            Triple(parts[0].toIntOrNull(), parts[1].toIntOrNull(), parts[2].toIntOrNull())
        } else {
            Triple(parts[2].toIntOrNull(), parts[1].toIntOrNull(), parts[0].toIntOrNull())
        }
        if (year == null || month == null || day == null) return null
        if (year !in 2000..2100 || month !in 1..12 || day !in 1..31) return null
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            isLenient = false
            clear()
            set(year, month - 1, day, 12, 0, 0)
        }
        return runCatching { cal.timeInMillis }.getOrNull()
    }

    fun daysUntil(expiryEpochMs: Long, nowMs: Long = System.currentTimeMillis()): Long {
        val diff = expiryEpochMs - nowMs
        return diff / 86_400_000L
    }

    fun isExpiringWithin(expiryEpochMs: Long?, days: Long = 60L, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (expiryEpochMs == null) return false
        return daysUntil(expiryEpochMs, nowMs) <= days
    }
}
