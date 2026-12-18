package ai.tahadeab.aravision

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

@Composable
fun AraShowcase(arabic: Boolean, dark: Boolean, expanded: Boolean) {
    val direction = if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr
    fun copy(en: String, ar: String) = if (arabic) ar else en
    val names = if (arabic) listOf("الرئيسية", "المكتبة", "الأدوات", "الإعدادات")
        else listOf("Home", "Library", "Tools", "Settings")
    val label: (AraDestination) -> String = { names[it.ordinal] }
    var current by remember { mutableStateOf(AraDestination.Home) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    val scan = copy("Scan", "مسح")
    val capture = { scanning = true }
    val select: (AraDestination) -> Unit = { current = it }
    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        AraTheme(dark) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Row {
                    if (expanded) AraNavigationRail(current, label, scan, capture, select)
                    Column(Modifier.weight(1f).safeDrawingPadding()) {
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(Ara.margin),
                            verticalArrangement = Arrangement.spacedBy(Ara.gap)) {
                            Text(label(current), style = MaterialTheme.typography.headlineSmall)
                            AraSearchField(query, copy("Search documents", "بحث في المستندات")) { query = it }
                            Row(horizontalArrangement = Arrangement.spacedBy(Ara.gap)) {
                                AraActionCard(scan, Icons.Default.Add, Modifier.weight(1f),
                                    copy("Documents", "مستندات"), selected = true, onClick = capture)
                                AraActionCard(copy("Edit", "تعديل"), Icons.Default.Edit, Modifier.weight(1f),
                                    copy("PDF tools", "أدوات PDF")) { select(AraDestination.Tools) }
                            }
                            AraSectionHeader(copy("Recent", "الأخيرة")) {
                                AraFilterChip("PDF", filter) { filter = !filter }
                            }
                            val file = "تقرير Q4 2026.pdf"
                            if (file.contains(query, ignoreCase = true)) {
                                AraDocumentCard(file, copy("2 pages", "صفحتان"), {
                                    Text("PDF", style = MaterialTheme.typography.labelMedium)
                                }) { select(AraDestination.Library) }
                            }
                            Row(Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(Ara.sm)) {
                                AraPrimaryButton(copy("Open", "فتح")) { select(AraDestination.Library) }
                                AraSecondaryButton(copy("Clear", "مسح البحث")) { query = "" }
                            }
                            AraEmptyState(copy("No results", "لا نتائج"), copy("Try another name", "جرّب اسمًا آخر"))
                            AraLoadingState(copy("Loading", "جارٍ التحميل"))
                            AraErrorState(copy("Unable to open", "تعذّر الفتح"), copy("Retry", "إعادة المحاولة")) { query = "" }
                        }
                        if (!expanded) AraFloatingNavigation(current, label, scan, capture, select)
                    }
                }
                if (scanning) AraBottomSheet({ scanning = false }) {
                    AraSectionHeader(scan)
                    AraPrimaryButton(copy("Close", "إغلاق")) { scanning = false }
                }
            }
        }
    }
}
