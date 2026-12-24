package ai.tahadeab.aravision.core.common

data class BusinessCardContact(
    val name: String,
    val phone: String?,
    val email: String?,
)

object BusinessCardParser {
    private val emailRegex = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val phoneRegex = Regex("(?:\\+?\\d[\\d\\s\\-()]{6,}\\d)")

    fun parse(rawText: String): BusinessCardContact {
        val lines = rawText.split(Regex("\\r?\\n")).map { it.trim() }.filter { it.isNotEmpty() }
        val email = emailRegex.find(rawText)?.value
        val phone = phoneRegex.find(rawText)?.value?.replace(Regex("\\s+"), " ")?.trim()
        val name = lines.firstOrNull { line ->
            (email == null || !line.contains(email)) &&
                (phone == null || !line.contains(phone)) &&
                line.length in 2..64
        }.orEmpty()
        return BusinessCardContact(name = name, phone = phone, email = email)
    }
}
