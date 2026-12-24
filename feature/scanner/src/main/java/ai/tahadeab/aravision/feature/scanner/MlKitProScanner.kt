package ai.tahadeab.aravision.feature.scanner

import android.app.Activity
import android.content.IntentSender
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning

enum class ScannerEngine {
    MLKIT_PRO,
    STANDALONE_YOLO_OPENCV,
}

/**
 * Helper for launching Google ML Kit Document Scanner (on-device auto-capture,
 * perspective dewarp, de-shadow, and multi-page scanning when Play Services is available).
 */
object MlKitProScanner {
    fun buildIntentSender(
        activity: Activity,
        pageLimit: Int = 20,
        galleryImportAllowed: Boolean = true,
        onReady: (IntentSender) -> Unit,
        onError: (Exception) -> Unit,
    ) {
        val options = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(galleryImportAllowed)
            .setPageLimit(pageLimit)
            .setResultFormats(
                GmsDocumentScannerOptions.RESULT_FORMAT_JPEG,
                GmsDocumentScannerOptions.RESULT_FORMAT_PDF,
            )
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
        GmsDocumentScanning.getClient(options)
            .getStartScanIntent(activity)
            .addOnSuccessListener(onReady)
            .addOnFailureListener(onError)
    }
}
