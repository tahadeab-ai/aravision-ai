package ai.tahadeab.aravision.core.common

object VlmManifest {
    const val MODEL_Q4_FILENAME = "aradegdoc-vlm-2b-Q4_K_M.gguf"
    const val MMPROJ_FILENAME = "mmproj-aradegdoc-vlm-2b-f16.gguf"
    const val LORA_FILENAME = "aradegdoc-vlm-2b-lora-f16.gguf"
    const val MODEL_Q4_BYTES = 1285213152L
    const val MMPROJ_BYTES = 668226592L
    const val LORA_BYTES = 21837184L
    data class Pin(val name: String, val size: Long, val hash: String)
    val pins = listOf(
        Pin(MODEL_Q4_FILENAME, MODEL_Q4_BYTES, "8ff02f88297a98277fcdd1e24de189a2dc4374ab64f7a30d8d6e8e8523de0839"),
        Pin(MMPROJ_FILENAME, MMPROJ_BYTES, "b556f18de1239d806dd91fea86df385d17951a682e6455e5b1e75554c7eb1bf2"),
        Pin(LORA_FILENAME, LORA_BYTES, "61f3a0abcfd73453395ae7f91afa4645cdab778f361d21833ebd74c166f32426"),
    )
    val expectedMarker: String = pins.joinToString("\n") { "${it.name}:${it.size}:${it.hash}" }

}
