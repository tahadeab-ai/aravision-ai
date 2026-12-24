package ai.tahadeab.aravision.core.inference

enum class DocumentTask { OCR, RESTORE, ASK, SUMMARIZE, TRANSLATE, TABLE }

fun interface AraDocKit {
    fun supports(task: DocumentTask): Boolean
    companion object {
        val unavailable = AraDocKit { false }
        fun fromRuntime(runtime: AraDegDocRuntime): AraDocKit = AraDocKit { runtime.canRunVlm() }
    }
}
