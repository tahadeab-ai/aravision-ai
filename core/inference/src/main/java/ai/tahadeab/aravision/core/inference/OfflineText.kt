package ai.tahadeab.aravision.core.inference

import android.graphics.Bitmap
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.tasks.await
import java.io.File

object OfflineText {
    data class Line(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int)
    data class Recognition(val text: String, val lines: List<Line>)

    fun read(root: File, image: Bitmap): String = withSession(root) { it.read(image, false).text }

    fun readWithLines(root: File, image: Bitmap): Recognition = withSession(root) { it.read(image) }

    /** A single native engine per bounded batch. No suspension or cross-thread access while borrowed. */
    @Synchronized fun <T> withSession(root: File, block: (Session) -> T): T {
        val engine = TessBaseAPI()
        val session = Session(engine)
        return try {
            check(engine.init(root.absolutePath + File.separator, "ara+eng"))
            block(session)
        } finally {
            session.close()
            engine.recycle()
        }
    }

    class Session internal constructor(private val engine: TessBaseAPI) {
        private val owner = Thread.currentThread()
        private var open = true
        internal fun close() { open = false }

        fun read(image: Bitmap, locate: Boolean = true): Recognition =
            recognize(image, locate, TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE)

        internal fun words(image: Bitmap): Recognition =
            recognize(image, true, TessBaseAPI.PageIteratorLevel.RIL_WORD)

        private fun recognize(image: Bitmap, locate: Boolean, level: Int): Recognition {
            check(open && Thread.currentThread() === owner)
            engine.setImage(image)
            val text = engine.getUTF8Text().orEmpty().trim()
            val plain = Recognition(text, emptyList())
            if (!locate || text.isBlank()) return plain
            val iterator = engine.getResultIterator() ?: return plain
            try {
                val lines = mutableListOf<Line>()
                iterator.begin()
                do {
                    if (!iterator.isAtBeginningOf(level)) continue
                    val line = iterator.getUTF8Text(level).orEmpty().trim()
                    if (line.isBlank()) continue
                    val box = iterator.getBoundingBox(level) ?: return plain
                    if (box.size != 4 || box[0] < 0 || box[1] < 0 ||
                        box[2] > image.width || box[3] > image.height ||
                        box[0] >= box[2] || box[1] >= box[3] || '\n' in line || '\r' in line) return plain
                    lines.add(Line(line, box[0], box[1], box[2], box[3]))
                } while (iterator.next(level))
                // A partial iterator result must never erase text recognized on the whole page.
                val located = lines.joinToString("") { it.text }.filterNot(Char::isWhitespace)
                return if (located == text.filterNot(Char::isWhitespace)) Recognition(text, lines) else plain
            } finally {
                iterator.delete()
            }
        }
    }
}

/**
 * Supported offline on-device ML Kit translation languages.
 */
object TranslationSupport {
    val supportedCodes: List<String> = listOf("ar", "en", "fr", "de", "es", "tr")

    fun detectSourceLang(text: String): String {
        var arabicCount = 0
        var latinCount = 0
        for (ch in text) {
            when {
                ch.code in 0x0600..0x06FF || ch.code in 0x0750..0x077F || ch.code in 0x08A0..0x08FF -> arabicCount++
                ch in 'A'..'Z' || ch in 'a'..'z' -> latinCount++
            }
        }
        return if (arabicCount > 0 && arabicCount >= latinCount / 2) "ar" else "en"
    }

    fun swapLangs(source: String, target: String): Pair<String, String> = target to source

    fun isSupported(code: String): Boolean = code in supportedCodes

    fun formatBilingual(original: String, translated: String): String {
        val origParts = original.split(Regex("\\n\\s*\\n")).map { it.trim() }.filter { it.isNotEmpty() }
        val transParts = translated.split(Regex("\\n\\s*\\n")).map { it.trim() }.filter { it.isNotEmpty() }
        if (origParts.isEmpty() && transParts.isEmpty()) return ""
        val count = maxOf(origParts.size, transParts.size)
        return buildString {
            for (i in 0 until count) {
                if (i > 0) append("\n\n---\n\n")
                origParts.getOrNull(i)?.let { append(it) }
                if (origParts.getOrNull(i) != null && transParts.getOrNull(i) != null) append("\n\n")
                transParts.getOrNull(i)?.let { append(it) }
            }
        }
    }
}

suspend fun translateLocal(text: String, fromArabic: Boolean): String =
    translateLocal(text, sourceLang = if (fromArabic) "ar" else "en", targetLang = if (fromArabic) "en" else "ar")

suspend fun translateLocal(text: String, sourceLang: String, targetLang: String): String {
    require(text.isNotBlank())
    require(TranslationSupport.isSupported(sourceLang)) { "Unsupported source language: $sourceLang" }
    require(TranslationSupport.isSupported(targetLang)) { "Unsupported target language: $targetLang" }
    if (sourceLang == targetLang) return text
    val options = TranslatorOptions.Builder()
        .setSourceLanguage(sourceLang)
        .setTargetLanguage(targetLang)
        .build()
    val engine = Translation.getClient(options)
    try {
        engine.downloadModelIfNeeded().await()
        return text.chunked(3000).map { engine.translate(it).await() }.joinToString(" ")
    } finally {
        engine.close()
    }
}

// Extractive summary preserves original wording in either language.
fun summarizeLocal(text: String): String {
    val lines = text.split(Regex("[.!?؟\\n]+")).map { it.trim() }.filter { it.isNotEmpty() }
    fun tokens(line: String) = line.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 3 }
    val weights = lines.flatMap(::tokens).groupingBy { it }.eachCount()
    return lines.indices.sortedByDescending { i ->
        val words = tokens(lines[i])
        words.distinct().sumOf { weights.getValue(it) }.toDouble() / kotlin.math.sqrt(words.size + 1.0)
    }.take(3).sorted().joinToString("\n") { lines[it] }
}
