package ai.tahadeab.aravision.core.pdf

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile

class DocxWriterTest {
    @Test
    fun writesValidDocxWithArabicRtlBidi() {
        val out = File.createTempFile("aravision-test-", ".docx")
        try {
            DocxWriter.write(out, "تقرير المسح", "سطر عربي تجريبي\nEnglish line")
            assertTrue(out.exists() && out.length() > 100L)
            ZipFile(out).use { zip ->
                val xml = zip.getInputStream(zip.getEntry("word/document.xml"))
                    .bufferedReader(Charsets.UTF_8).use { it.readText() }
                assertTrue(xml.contains("<w:bidi/>"))
                assertTrue(xml.contains("<w:rtl/>"))
                assertTrue(xml.contains("تقرير المسح"))
                assertTrue(xml.contains("English line"))
            }
        } finally {
            out.delete()
        }
    }
}
