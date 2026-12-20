package ai.tahadeab.aravision.core.inference

enum class DocumentTask { OCR, RESTORE, TRANSLATE, TABLE }

// The UI only offers installed capabilities. No model or network service ships here.
fun interface AraDocKit {
    fun supports(task:DocumentTask):Boolean
    companion object { val unavailable=AraDocKit { false } }
}
