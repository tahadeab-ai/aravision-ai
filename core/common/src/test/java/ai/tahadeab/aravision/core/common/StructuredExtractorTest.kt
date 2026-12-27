package ai.tahadeab.aravision.core.common

import org.junit.Assert.*
import org.junit.Test

class StructuredExtractorTest {
    @Test fun extractsEnglishInvoice() {
        val text = """
            Acme Trading LLC
            Tax Invoice
            Invoice No: INV-2026-441
            Issue Date: 2026-03-10
            Due Date: 2026-04-10
            Subtotal: 100.00
            VAT 15%: 15.00
            Total: 115.00 USD
        """.trimIndent()
        val doc = StructuredExtractor.extract(text, "Invoice March")
        assertEquals(StructuredExtractor.DocType.INVOICE, doc.documentType)
        assertTrue(doc.confidence in 0f..1f)
        assertEquals("INV-2026-441", doc.documentNumber)
        assertEquals("2026-03-10", doc.issueDate)
        assertEquals("2026-04-10", doc.expiryDate)
        assertEquals("USD", doc.currency)
        assertEquals(100.0, doc.subtotal!!, 0.01)
        assertEquals(15.0, doc.tax!!, 0.01)
        assertEquals(115.0, doc.total!!, 0.01)
    }

    @Test fun extractsArabicReceiptAndSerializes() {
        val text = """
            متجر النور
            إيصال شراء
            رقم الإيصال: ٧٧٨٨
            التاريخ: ٢٠٢٦-٠٥-٢٠
            المجموع الفرعي: ٥٠.٠٠ ر.س
            الضريبة: ٧.٥٠ ر.س
            الإجمالي: ٥٧.٥٠ ر.س
        """.trimIndent()
        val doc = StructuredExtractor.extract(text, "إيصال النور")
        assertEquals(StructuredExtractor.DocType.RECEIPT, doc.documentType)
        assertTrue(doc.confidence in 0f..1f)
        assertEquals("7788", doc.documentNumber)
        assertEquals("SAR", doc.currency)
        assertEquals(57.5, doc.total!!, 0.01)

        val json = StructuredExtractor.toJson(doc)
        assertTrue(json.contains("\"documentType\": \"RECEIPT\""))
        assertTrue(json.contains("\"currency\": \"SAR\""))

        val csv = StructuredExtractor.toCsv(listOf(doc))
        assertTrue(csv.startsWith("\uFEFF"))
        assertTrue(csv.contains("Title,DocumentType,UncalibratedRuleScore"))
        assertTrue(csv.contains("RECEIPT"))
        assertTrue(csv.contains("57.50"))
    }

    @Test fun extractsPassportId() {
        val text = """
            Republic Passport
            Passport Number: A12345678
            Date of Birth: 1995-01-01
            Expiry Date: 2030-12-31
        """.trimIndent()
        val doc = StructuredExtractor.extract(text, "Passport")
        assertEquals(StructuredExtractor.DocType.ID_PASSPORT, doc.documentType)
        assertEquals("A12345678", doc.documentNumber)
        assertEquals("2030-12-31", doc.expiryDate)
        assertTrue(doc.confidence in 0f..1f)
    }

    @Test fun refineWithJsonPreservesUncalibratedRuleScore() {
        val base = StructuredExtractor.extract("general memo", "Memo")
        val refined = StructuredExtractor.refineWithJson(
            base,
            """{"documentType":"CONTRACT","confidence":1.8,"documentNumber":"CTR-99","issuer":"Global Corp","total":"4500.50"}""",
        )
        assertEquals(StructuredExtractor.DocType.CONTRACT, refined.documentType)
        assertEquals(base.confidence, refined.confidence, 0.001f)
        assertEquals("CTR-99", refined.documentNumber)
        assertEquals("Global Corp", refined.issuerOrParties)
        assertEquals(4500.50, refined.total!!, 0.01)

        // Malformed / blank JSON keeps base unchanged
        assertEquals(base, StructuredExtractor.refineWithJson(base, "   "))
    }

    @Test fun malformedOutputIsRejectedAndEditsAreTraceable() {
        val base = StructuredExtractor.extract("Invoice total 50 USD", "=1+1")
        assertEquals(base, StructuredExtractor.refineWithJson(base, """{"total":1} trailing"""))
        val edited = StructuredExtractor.edited(base, base.copy(documentNumber = "123"))
        assertEquals(StructuredExtractor.Method.USER_EDIT, edited.origins["documentNumber"]?.method)
        assertTrue(StructuredExtractor.toJson(edited).contains("UNCALIBRATED_RULE_SCORE"))
        assertTrue(StructuredExtractor.toCsv(listOf(edited)).contains("'=1+1"))
    }
}
