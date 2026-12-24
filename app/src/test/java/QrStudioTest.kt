package ai.tahadeab.aravision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QrStudioTest {
    @Test
    fun formatsPayloadsAndEncodesQrMatrix() {
        assertEquals("https://example.com", QrStudio.formatPayload(QrStudio.Kind.URL, "example.com"))
        assertEquals("WIFI:T:WPA;S:Home;P:secret;;", QrStudio.formatPayload(QrStudio.Kind.WIFI, "Home", "secret"))
        val vcard = QrStudio.formatPayload(QrStudio.Kind.VCARD, "Taha Deab", "+201000000000", "taha@example.com")
        assertTrue(vcard.contains("BEGIN:VCARD"))
        assertTrue(vcard.contains("FN:Taha Deab"))
        assertTrue(vcard.contains("TEL:+201000000000"))

        val matrix = QrStudio.encodeMatrix("AraVision AI", size = 128)
        assertEquals(128, matrix.size)
        assertEquals(128, matrix[0].size)
        assertTrue(matrix.any { row -> row.any { it } })
    }
}
