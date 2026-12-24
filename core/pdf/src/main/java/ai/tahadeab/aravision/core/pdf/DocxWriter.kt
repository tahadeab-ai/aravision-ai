package ai.tahadeab.aravision.core.pdf

import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Lightweight pure-Kotlin OpenXML (.docx) writer with zero extra dependencies.
 * Automatically sets right-to-left paragraph direction (<w:bidi/>) for Arabic text.
 */
object DocxWriter {
    private val arabicRegex = Regex("[\\u0600-\\u06FF\\u0750-\\u077F\\u08A0-\\u08FF]")

    fun write(target: File, title: String, body: String): File {
        target.parentFile?.mkdirs()
        val paragraphs = buildList {
            if (title.isNotBlank()) add(title.trim() to true)
            body.split(Regex("\\r?\\n")).forEach { line ->
                val trimmed = line.trim()
                if (trimmed.isNotEmpty()) add(trimmed to false)
            }
            if (isEmpty()) add("" to false)
        }
        ZipOutputStream(FileOutputStream(target)).use { zip ->
            zip.addText("[Content_Types].xml", contentTypesXml)
            zip.addText("_rels/.rels", rootRelsXml)
            zip.addText("word/document.xml", buildDocumentXml(paragraphs))
        }
        return target
    }

    private fun ZipOutputStream.addText(name: String, content: String) {
        putNextEntry(ZipEntry(name))
        write(content.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun escapeXml(text: String): String = buildString(text.length) {
        for (c in text) when (c) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&apos;")
            else -> append(c)
        }
    }

    private fun buildDocumentXml(paragraphs: List<Pair<String, Boolean>>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>""")
        for ((text, isTitle) in paragraphs) {
            val isRtl = arabicRegex.containsMatchIn(text)
            append("<w:p><w:pPr>")
            if (isRtl) append("<w:bidi/>")
            append("</w:pPr><w:r><w:rPr>")
            if (isTitle) append("<w:b/><w:sz w:val=\"32\"/>")
            if (isRtl) append("<w:rtl/>")
            append("</w:rPr><w:t xml:space=\"preserve\">")
            append(escapeXml(text))
            append("</w:t></w:r></w:p>")
        }
        append("""<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/></w:sectPr>""")
        append("</w:body></w:document>")
    }

    private const val contentTypesXml =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
        """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""" +
        """<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""" +
        """<Default Extension="xml" ContentType="application/xml"/>""" +
        """<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>""" +
        """</Types>"""

    private const val rootRelsXml =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
        """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
        """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>""" +
        """</Relationships>"""
}
