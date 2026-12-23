package ai.tahadeab.aravision.core.inference

import android.graphics.Bitmap
import kotlinx.coroutines.tasks.await
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File

object OfflineText {
    @Synchronized fun read(root:File,image:Bitmap):String {
        val engine=TessBaseAPI()
        try {
            check(engine.init(root.absolutePath+File.separator,"ara+eng"))
            engine.setImage(image)
            return engine.getUTF8Text().orEmpty().trim()
        } finally { engine.recycle() }
    }
}

suspend fun translateLocal(text:String,fromArabic:Boolean):String {
    require(text.isNotBlank())
    val options=TranslatorOptions.Builder()
        .setSourceLanguage(if(fromArabic) "ar" else "en")
        .setTargetLanguage(if(fromArabic) "en" else "ar").build()
    val engine=Translation.getClient(options)
    try {
        engine.downloadModelIfNeeded().await()
        return text.chunked(3000).map { engine.translate(it).await() }.joinToString(" ")
    } finally { engine.close() }
}

// Extractive summary preserves original wording in either language.
fun summarizeLocal(text:String):String {
    val lines=text.split(Regex("[.!?؟\\n]+")).map { it.trim() }.filter { it.isNotEmpty() }
    fun tokens(line:String)=line.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length>3 }
    val weights=lines.flatMap(::tokens).groupingBy { it }.eachCount()
    return lines.indices.sortedByDescending { i ->
        val words=tokens(lines[i])
        words.distinct().sumOf { weights.getValue(it) }.toDouble()/kotlin.math.sqrt(words.size+1.0)
    }.take(3).sorted().joinToString("\n") { lines[it] }
}
