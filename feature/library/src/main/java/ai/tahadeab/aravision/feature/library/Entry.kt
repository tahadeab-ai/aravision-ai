package ai.tahadeab.aravision.feature.library

import androidx.compose.runtime.Composable
import androidx.compose.material3.Text

@Composable
fun LibraryEntry(message: String, titles: List<String>) {
    Text(message)
    titles.forEach { Text(it) }
}
