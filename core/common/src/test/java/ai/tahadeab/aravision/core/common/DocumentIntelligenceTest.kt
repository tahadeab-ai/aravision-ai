package ai.tahadeab.aravision.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentIntelligenceTest {
    @Test
    fun autoTagsAndExtractsExpiryDateInArAndEn() {
        val passport = DocumentIntelligence.analyze("Passport Document\nValid until: 2027-01-15")
        assertTrue("id-passport" in passport.tags)
        assertNotNull(passport.expiryEpochMs)
        assertEquals("2027-01-15", passport.expiryLabel)

        val invoice = DocumentIntelligence.analyze("فاتورة ضريبية\nتاريخ الانتهاء: ١٠/٠٢/٢٠٢٧")
        assertTrue("invoice" in invoice.tags)
        assertNotNull(invoice.expiryEpochMs)
        assertEquals("10/02/2027", invoice.expiryLabel)

        val medical = DocumentIntelligence.analyze("City Hospital Prescription for patient")
        assertTrue("medical" in medical.tags)

        val contract = DocumentIntelligence.analyze("Rental Agreement Contract Terms and Conditions")
        assertTrue("contract" in contract.tags)

        val now = DocumentIntelligence.parseDateToEpochMs("2027-01-01")!!
        assertTrue(DocumentIntelligence.isExpiringWithin(passport.expiryEpochMs, 60L, now))
        assertEquals(14L, DocumentIntelligence.daysUntil(passport.expiryEpochMs!!, now))
    }
}
