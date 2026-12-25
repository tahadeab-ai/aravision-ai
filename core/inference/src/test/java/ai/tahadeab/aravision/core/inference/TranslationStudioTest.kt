package ai.tahadeab.aravision.core.inference

import org.junit.Assert.*
import org.junit.Test

class TranslationStudioTest {
    @Test
    fun supportsAllSixOfflineLanguagesAndSwap() {
        val expected = listOf("ar", "en", "fr", "de", "es", "tr")
        assertEquals(expected, TranslationSupport.supportedCodes)
        expected.forEach { assertTrue("Expected $it supported", TranslationSupport.isSupported(it)) }
        assertFalse(TranslationSupport.isSupported("xx"))

        assertEquals("fr" to "ar", TranslationSupport.swapLangs("ar", "fr"))
        assertEquals("tr" to "de", TranslationSupport.swapLangs("de", "tr"))
    }

    @Test
    fun detectsArabicVsLatinSourceLanguage() {
        assertEquals("ar", TranslationSupport.detectSourceLang("مرحبا بالعالم هذا مستند عربي"))
        assertEquals("ar", TranslationSupport.detectSourceLang("فاتورة رقم 1234"))
        assertEquals("en", TranslationSupport.detectSourceLang("Quarterly financial report 2026"))
        assertEquals("en", TranslationSupport.detectSourceLang("Bonjour le monde"))
    }

    @Test
    fun formatsBilingualParagraphsCleanly() {
        val original = "Paragraph one.\n\nParagraph two."
        val translated = "الفقرة الأولى.\n\nالفقرة الثانية."
        val combined = TranslationSupport.formatBilingual(original, translated)
        assertTrue(combined.contains("Paragraph one."))
        assertTrue(combined.contains("الفقرة الأولى."))
        assertTrue(combined.contains("---"))
        assertTrue(combined.contains("Paragraph two."))
        assertTrue(combined.contains("الفقرة الثانية."))
    }
}
