package ai.tahadeab.aravision.core.common

import ai.tahadeab.aravision.core.common.StructuredExtractor.Status
import org.junit.Assert.*
import org.junit.Test

class StructuredExtractorTest {
    @Test fun taxInvoiceHeadingDoesNotCompeteWithTaxAmount() {
        for (heading in listOf("Tax Invoice", "VAT INVOICE No 721", "GST invoice")) {
            val doc = StructuredExtractor.extract("$heading\nVAT 15%: 15.00")
            assertEquals(heading, "15.00", doc.evidence.getValue("tax").normalized)
            assertNull(doc.total)
        }
    }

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
        assertEquals(base, refined)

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

    @Test fun taxOnlyNeverConfirmsAnInventedTotal() {
        val doc = StructuredExtractor.extract("Invoice\nVAT: 8.00 USD")
        val result = StructuredExtractor.refineWithJson(doc, """{"total_amount":8.00,"tax":"8.00"}""")
        assertNull(result.total)
        assertEquals(8.0, result.tax!!, 0.0)
        assertTrue(result.evidence.getValue("tax").modelConfirmed)
        val json = org.json.JSONObject(StructuredExtractor.toJson(result))
        assertTrue(json.isNull("total"))
        val evidence = json.getJSONObject("provenance").getJSONObject("total")
        assertEquals("NOT_FOUND", evidence.getString("status"))
        assertTrue(evidence.getBoolean("requires_review"))
        assertEquals(0, evidence.getJSONArray("evidence").length())
    }

    @Test fun numbersWithoutTotalLabelsAreNotTotals() {
        for (source in listOf(
            "", "landscape 2026", "التاريخ: ٢٠٢٦-١١-٢٥\nضريبة: ٨٫٠٠", "Item 138.00",
            "Receipt\nSubtotal: 56.70", "Amount due: 7.90", "Paid: 7.90", "Total tax: 7.90",
            "T0ta1 4.00", "Total:", "Total: 4.OO", "Total: 1.2.3", "Total: 20 40",
            "Total: -8.00", "Total: 10%", "Total: 98 USD 76", "Total: 2026-01-01",
        )) {
            val doc = StructuredExtractor.extract(source)
            assertNull(source, doc.total)
            assertTrue(source, doc.evidence.getValue("total").requiresReview)
        }
    }

    @Test fun localizedAmountsAndSourceLinesArePreserved() {
        val pages = listOf(1 to "ضريبة: ٥٦٫٧٠ ر.ي", 2 to "الإجمالي: ٥٦٫٧٠ ريال يمني")
        val result = StructuredExtractor.locate(
            StructuredExtractor.extract(pages.joinToString("\n") { it.second }), pages,
        )
        assertEquals("YER", result.currency)
        assertEquals(56.7, result.total!!, 0.0)
        val evidence = result.evidence.getValue("total")
        assertEquals(2, evidence.page)
        assertEquals("٥٦٫٧٠", evidence.original)
        assertEquals("56.70", evidence.normalized)
        assertEquals(pages.last().second, evidence.support)
        assertEquals(result, StructuredExtractor.refineWithJson(result, """{"total":8}"""))
        for (raw in listOf("1,234.56", "١٬٢٣٤٫٥٦", "۱.۲۳۴,۵۶", "1 234,56")) {
            assertEquals("1234.56", StructuredExtractor.normalizeAmount(raw))
        }
    }

    @Test fun conflictingInputsAbstainButDuplicateTotalsCanBeConfirmed() {
        val duplicate = StructuredExtractor.extract("Total: USD 138.00\nالإجمالي: ١٣٨ دولار أمريكي")
        val confirmed = StructuredExtractor.refineWithJson(duplicate, """{"total":"138.00"}""")
        assertTrue(confirmed.evidence.getValue("total").modelConfirmed)
        assertEquals(138.0, confirmed.total!!, 0.0)
        val conflict = StructuredExtractor.refineWithJson(duplicate, """{"total":"8.00"}""")
        assertNull(conflict.total)
        assertEquals(Status.CONFLICT, conflict.evidence.getValue("total").status)
        for (input in listOf("Total 11\nTotal 12", "Total 11 USD\nTax: 2 SAR")) {
            val doc = StructuredExtractor.extract(input)
            assertNull(doc.total)
            assertEquals(Status.CONFLICT, doc.evidence.getValue("total").status)
        }
        val invalid = StructuredExtractor.extract("Total: 50\nTotal: ???")
        assertEquals(Status.AMBIGUOUS, invalid.evidence.getValue("total").status)
    }

    @Test fun labeledCalendarDatesAndDocumentNumbersMustBeValidAndUnique() {
        val first = StructuredExtractor.extract("Invoice No: INV-100\nInvoice No: INV-101\nExpiry Date: 2028-02-29")
        assertNull(first.documentNumber)
        assertNull(first.issueDate)
        assertEquals("2028-02-29", first.expiryDate)
        assertEquals(Status.CONFLICT, first.evidence.getValue("documentNumber").status)
        val second = StructuredExtractor.extract("Issue Date: 2026-02-29\nOrganization: Acme Trading")
        assertNull(second.issueDate)
        assertEquals(Status.INVALID, second.evidence.getValue("issueDate").status)
        assertEquals("Acme Trading", second.issuerOrParties)
    }

    @Test fun decimalRelationshipsAreCheckedOnlyWhenAllComponentsAreExplicit() {
        val source = "Subtotal: 0.10\nVAT: 0.20\nخصم: ٠٫٠١\nTotal: 0.29 SAR\nPaid: 0.10\nBalance: 0.19"
        val doc = StructuredExtractor.extract(source)
        assertEquals(0.29, doc.total!!, 0.0)
        assertEquals(0.01, doc.discount!!, 0.0)
        assertEquals(0.10, doc.paid!!, 0.0)
        assertEquals(0.19, doc.balance!!, 0.0)
        assertNull(StructuredExtractor.extract(source.replace("0.19", "0.20")).total)
        assertNull(StructuredExtractor.extract(source.replace("0.10\nVAT", "0.13\nVAT")).total)
        assertEquals(10.0, StructuredExtractor.extract("Subtotal: 10\nTax: 2\nTotal: 10").total!!, 0.0)
    }

    @Test fun boundedInputsAndExplicitCorrectionsDoNotInventProvenance() {
        val doc = StructuredExtractor.extract("Total: 8\n" + "x".repeat(256001))
        assertNull(doc.total)
        assertEquals(Status.REQUIRES_REVIEW, doc.evidence.getValue("total").status)
        val edited = StructuredExtractor.edited(doc, doc.copy(total = 9.25))
        assertEquals(StructuredExtractor.Method.USER_EDIT, edited.evidence.getValue("total").method)
        assertNull(edited.evidence.getValue("total").page)
        assertEquals(edited, StructuredExtractor.refineWithJson(edited, """{"total":8}"""))
        val cleared = StructuredExtractor.edited(edited, edited.copy(total = null))
        assertNull(cleared.total)
        assertEquals(Status.NOT_FOUND, cleared.evidence.getValue("total").status)
        assertEquals(doc, StructuredExtractor.refineWithJson(doc, "{".repeat(30000) + "}".repeat(30000)))
    }

    @Test fun bilingualLabelsCanFollowTheAmount() {
        val line = "١٣٦٣.٦١ :Total / \u200fالإجمالي\u200e"
        val proof = StructuredExtractor.extract(line).evidence.getValue("total")
        assertEquals("1363.61", proof.normalized)
        assertEquals("١٣٦٣.٦١", proof.original)
        assertEquals(line, proof.support)
        assertNull(StructuredExtractor.extract("8.00 :Tax / الضريبة").total)
        assertNull(StructuredExtractor.extract("8.00 :Subtotal").total)
    }
}
