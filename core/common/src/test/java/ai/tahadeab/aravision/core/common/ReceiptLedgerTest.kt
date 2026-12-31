package ai.tahadeab.aravision.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiptLedgerTest {
    @Test fun formulaLikeLabelsRemainTextAndRefundsStayNumeric() {
        val row = ReceiptLedger.Entry(" =1+1", "@shop", null, "SAR", null, null, -12.5)
        val csv = ReceiptLedger.toCsv(listOf(row))
        assertTrue(csv.contains("' =1+1,'@shop,,SAR,,,-12.50"))
    }

    @Test
    fun parsesArabicAndEnglishReceiptsAndExportsBomCsv() {
        val ar = ReceiptLedger.parse(
            """
            سوبرماركت النور
            التاريخ: ٢٠٢٦-٠٥-١٤
            المجموع الفرعي: 100.00
            الضريبة VAT: 15.00
            الإجمالي: 115.00 SAR
            """.trimIndent(),
            sourceTitle = "Noor",
        )
        assertEquals("سوبرماركت النور", ar.merchant)
        assertEquals("2026-05-14", ar.date)
        assertEquals("SAR", ar.currency)
        assertEquals(15.0, ar.tax ?: 0.0, 0.01)
        assertEquals(115.0, ar.total ?: 0.0, 0.01)

        val csv = ReceiptLedger.toCsv(listOf(ar))
        assertTrue("CSV must start with UTF-8 BOM", csv.startsWith('\uFEFF'))
        assertTrue(csv.contains("سوبرماركت النور"))
        assertTrue(csv.contains("115.00"))
    }

    @Test fun refusesTaxAndUnlabelledAmounts() {
        assertNull(ReceiptLedger.parse("Subtotal 80.00\nTax 8.00").total)
        assertNull(ReceiptLedger.parse("Invoice 721\n8.00").total)
        assertNull(ReceiptLedger.parse("Total 8.00\nTotal 88.00").total)
    }
}
